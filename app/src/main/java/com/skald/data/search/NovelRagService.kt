/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.search

import com.skald.core.log.logD
import com.skald.data.llm.OnDeviceLlm
import com.skald.data.local.room.BookDatabase
import com.skald.domain.model.analysis.RagAnswer
import com.skald.domain.model.analysis.SearchResult
import com.skald.domain.model.analysis.SearchResultType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Answers questions about a novel from the novel itself.
 *
 * The retrieval is [NovelSearchEngine]'s, unchanged — the passages behind an
 * answer are exactly the passages the user would have got by searching, which is
 * what makes the "Sources" list worth showing and worth tapping.
 *
 * The model never sees the book. It sees a handful of retrieved passages, the
 * relevant character records and the chapter they came from, and is told in the
 * prompt to say when the answer is not there. That constraint is the entire
 * point: an 0.5B model asked about a novel it has not read will confabulate a
 * plausible plot, and a reader cannot tell the difference. Grounding it in
 * retrieved text and giving it a way to decline is what keeps the feature from
 * being actively misleading.
 */
@Singleton
class NovelRagService @Inject constructor(
    private val database: BookDatabase,
    private val searchEngine: NovelSearchEngine,
    private val llm: OnDeviceLlm
) {

    fun isAvailable(): Boolean = llm.isAvailable()

    suspend fun ask(
        bookId: Int,
        bookTitle: String,
        question: String
    ): RagAnswer = withContext(Dispatchers.Default) {
        val startedAt = System.currentTimeMillis()
        // The chapter titles depend on the book, not on which passages come
        // back, so there is no reason to wait for retrieval before asking for
        // them — the two ran back to back purely because they were written in
        // that order.
        val chaptersAsync = async { database.analysisDao.getChapters(bookId).associateBy { it.index } }

        val passages = searchEngine.rankedChunks(bookId, question, MAX_PASSAGES)
        val retrievedAt = System.currentTimeMillis()
        // Logged before the early return, because "no answer" looks identical
        // whether retrieval found nothing or the model failed, and those have
        // completely different fixes.
        logD(TAG, "rag: asked book=$bookId passages=${passages.size} llm=${llm.isAvailable()}")

        if (passages.isEmpty()) {
            chaptersAsync.cancel()
            return@withContext RagAnswer(
                question = question,
                answer = NOT_FOUND,
                answered = false
            )
        }

        val chapters = chaptersAsync.await()
        val sources = passages.map { scored ->
            SearchResult(
                type = SearchResultType.PASSAGE,
                title = chapters[scored.chunk.chapterIndex]?.title?.ifBlank { null }
                    ?: "Chapter ${scored.chunk.chapterIndex + 1}",
                snippet = scored.chunk.text,
                chapterIndex = scored.chunk.chapterIndex,
                chapterTitle = chapters[scored.chunk.chapterIndex]?.title.orEmpty(),
                readerIndex = scored.chunk.readerIndex,
                startOffset = scored.chunk.startOffset,
                endOffset = scored.chunk.endOffset,
                score = scored.score,
                semantic = scored.semantic,
                chunkId = scored.chunk.id
            )
        }

        if (!llm.isAvailable()) {
            // Without the model the honest thing is to hand back the passages and
            // say so, rather than pretend a summary is unavailable entirely.
            return@withContext RagAnswer(
                question = question,
                answer = NO_MODEL,
                sources = sources,
                answered = false
            )
        }

        val mentionedCharacters = charactersIn(bookId, passages.map { it.chunk.id })
        val prompt = llm.chatPrompt(
            system = SYSTEM_PROMPT,
            user = example() + buildContext(bookTitle, question, sources, mentionedCharacters)
        )

        val promptedAt = System.currentTimeMillis()
        val response = llm.generate(prompt).getOrNull()?.trim()
        val doneAt = System.currentTimeMillis()
        // Split by stage: "the AI is slow" is three different problems with
        // three different fixes, and the totals alone never said which one.
        logD(
            TAG,
            "rag: passages=${sources.size} promptChars=${prompt.length} " +
                "responseChars=${response?.length ?: -1} " +
                "retrieveMs=${retrievedAt - startedAt} " +
                "buildMs=${promptedAt - retrievedAt} " +
                "generateMs=${doneAt - promptedAt} " +
                "totalMs=${doneAt - startedAt}"
        )

        // An empty generation is a runtime failure, not an answer. Saying "I
        // could not find anything" would blame the novel for what is actually a
        // prompt that did not fit, or a model that failed to load — and the
        // retrieved passages are still worth showing either way.
        val answer = response?.takeIf { it.isNotBlank() } ?: GENERATION_FAILED

        RagAnswer(
            question = question,
            answer = answer,
            sources = sources,
            answered = !answer.contains(NOT_IN_TEXT_MARKER, ignoreCase = true)
        )
    }

    private suspend fun charactersIn(bookId: Int, chunkIds: List<Long>): List<String> {
        if (chunkIds.isEmpty()) return emptyList()
        val mentions = database.novelEntityDao.getMentionsForChunks(bookId, chunkIds)
        if (mentions.isEmpty()) return emptyList()
        val entities = database.novelEntityDao.getEntities(bookId).associateBy { it.id }
        return mentions
            .mapNotNull { entities[it.entityId] }
            .distinctBy { it.id }
            .sortedByDescending { it.mentionCount }
            .take(MAX_CHARACTERS)
            .map { entity ->
                val gender = entity.gender?.lowercase()?.takeIf { it != "unknown" }
                if (gender != null) "${entity.name} ($gender)" else entity.name
            }
    }

    /**
     * Passages are numbered so the model can cite them, and truncated so the
     * whole context stays inside a small model's window — an over-long prompt is
     * silently cut at the end, which would drop the very passage ranked first.
     */
    private fun buildContext(
        bookTitle: String,
        question: String,
        sources: List<SearchResult>,
        characters: List<String>
    ): String = buildString {
        append("Novel: ").append(bookTitle).append("\n\n")

        if (characters.isNotEmpty()) {
            append("Characters appearing in these passages: ")
            append(characters.joinToString(", "))
            append("\n\n")
        }

        append("Passages from the novel:\n")
        sources.forEachIndexed { index, source ->
            append("[").append(index + 1).append("] ")
            append(source.chapterTitle.ifBlank { "Chapter ${source.chapterIndex + 1}" })
            append(": ")
            append(source.snippet.take(MAX_PASSAGE_CHARS).replace('\n', ' '))
            append("\n\n")
        }

        append("Question: ").append(question).append('\n')
        append("Answer:")
    }

    /**
     * A worked example, prepended to every question.
     *
     * A 0.5B model given an instruction and an escape hatch takes the escape
     * hatch — the previous prompt ended with `if they do not contain the answer,
     * reply exactly "..."`, and the model replied exactly that to almost
     * everything. Showing it one short passage and one short answer pins the
     * behaviour far more reliably than telling it what to do, which is the same
     * lesson the character-extraction prompt already learned.
     */
    private fun example(): String = buildString {
        append("Example\n")
        append("Passages from the novel:\n")
        append("[1] Chapter 2: \"You promised me it would be finished by winter,\" ")
        append("Mira said. Elias did not look up from the gears.\n\n")
        append("Question: What did Elias promise Mira?\n")
        append("Answer: He promised her it would be finished by winter.\n\n")
        append("Now the real one.\n\n")
    }

    private companion object {
        const val TAG = "NovelRag"

        /**
         * Four short passages, not five long ones.
         *
         * A 0.5B model tracking 3,500 characters of prose loses the question by
         * the time it reaches the end; the retrieval is better than the model's
         * ability to read all of it, so the cheaper win is handing it less.
         */
        const val MAX_PASSAGES = 4
        const val MAX_PASSAGE_CHARS = 450
        const val MAX_CHARACTERS = 8

        const val NOT_IN_TEXT_MARKER = "Not in the retrieved text"

        val SYSTEM_PROMPT =
            "You answer questions about a novel using the passages you are given. " +
                "Answer in one or two sentences, using only what the passages say. " +
                "Never invent events, names or details that are not there."

        const val NOT_FOUND =
            "I could not find anything in this novel that answers that."
        const val GENERATION_FAILED =
            "The model could not produce an answer. The most relevant passages are below."
        const val NO_MODEL =
            "The on-device AI model is not installed, so I cannot summarise. " +
                "The most relevant passages are below."
    }
}
