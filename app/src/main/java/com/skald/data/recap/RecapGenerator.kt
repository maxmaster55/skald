/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.recap

import android.app.Application
import com.skald.core.log.logD
import com.skald.core.log.logE
import com.skald.data.llm.OnDeviceLlm
import com.skald.data.local.room.BookDatabase
import com.skald.domain.model.reader.ReaderText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** A "Previously on…" recap of the text before the reader's position. */
data class Recap(
    /** The model's summary of the recent passages; empty when there is none. */
    val text: String,
    /**
     * The closing lines the reader last saw, verbatim. Shown under the summary
     * so a small model's paraphrase can be checked against the book, and on
     * its own when no model is installed.
     */
    val leftOff: String,
    /** The chapter the reader is in, for the sheet's subtitle. */
    val chapterTitle: String?,
    /** Main characters met so far, from the analysis, if the book has one. */
    val characters: List<String>,
    /** False when no model could write a summary and only [leftOff] is shown. */
    val summarised: Boolean
)

/**
 * Writes "Previously on…" recaps for a book the reader is coming back to.
 *
 * Spoiler-safe by construction: only text *before* the reader's position is
 * ever read, so neither the summary nor its fallback can mention anything the
 * reader has not reached. The book's own analysis is optional — the recap works
 * from the reader text alone and only borrows the character list when one
 * exists.
 *
 * The model is the Questions model, through [OnDeviceLlm], because a recap is
 * the same kind of work as an answer: read passages, write a few sentences.
 * The closing lines the reader last saw always come with it, verbatim; without
 * a model they are the whole recap, which is still what jogs a memory.
 *
 * Results are cached per book and position, and the cache doubles as the
 * record of when each book was last read — the reading history cannot serve,
 * because opening a book writes its history entry asynchronously and the
 * reader then sees its own visit as "last opened just now".
 */
@Singleton
class RecapGenerator @Inject constructor(
    private val application: Application,
    private val database: BookDatabase,
    private val llm: OnDeviceLlm
) {

    private val json = Json { ignoreUnknownKeys = true }
    private val directory: File get() = File(application.filesDir, "recaps")

    /**
     * When [bookId] was last read, or null if never recorded. Read before
     * [markRead] on open to tell how long the reader has been away.
     */
    suspend fun lastReadAt(bookId: Int): Long? = withContext(Dispatchers.IO) {
        load(bookId)?.lastReadAt?.takeIf { it > 0 }
    }

    /** Records that [bookId] is being read now. */
    suspend fun markRead(bookId: Int, now: Long = System.currentTimeMillis()) =
        withContext(Dispatchers.IO) {
            save(bookId, (load(bookId) ?: Entry()).copy(lastReadAt = now))
        }

    suspend fun recap(
        bookId: Int,
        bookTitle: String,
        text: List<ReaderText>,
        position: Int
    ): Recap = withContext(Dispatchers.Default) {
        val passages = recentPassages(text, position, RECENT_CHARS)
        val chapterTitle = chapterAt(text, position)
        val characters = runCatching { charactersBefore(bookId, position) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrDefault(emptyList())

        val leftOff = recentPassages(text, position, LEFT_OFF_CHARS).joinToString("\n\n")

        if (passages.isEmpty()) {
            return@withContext Recap("", leftOff, chapterTitle, characters, summarised = false)
        }

        val cached = withContext(Dispatchers.IO) { load(bookId) }
        if (cached?.summary != null && cached.position == position) {
            return@withContext Recap(cached.summary, leftOff, chapterTitle, characters, summarised = true)
        }

        val summary = if (llm.isAvailable()) {
            val startedAt = System.currentTimeMillis()
            val prompt = llm.chatPrompt(
                system = SYSTEM_PROMPT,
                user = recapPrompt(bookTitle, chapterTitle, characters, passages)
            )
            llm.generate(prompt).getOrNull()
                ?.let(::cleanSummary)
                ?.takeIf { it.length >= MIN_SUMMARY_CHARS }
                .also {
                    logD(TAG, "recap: book=$bookId chars=${it?.length ?: -1} " +
                        "ms=${System.currentTimeMillis() - startedAt}")
                }
        } else {
            null
        }

        if (summary != null) {
            withContext(Dispatchers.IO) {
                save(bookId, (load(bookId) ?: Entry()).copy(position = position, summary = summary))
            }
            Recap(summary, leftOff, chapterTitle, characters, summarised = true)
        } else {
            Recap("", leftOff, chapterTitle, characters, summarised = false)
        }
    }

    /**
     * The most-mentioned characters whose first appearance is in a chapter the
     * reader has already started. Empty when the book has not been analysed.
     */
    private suspend fun charactersBefore(bookId: Int, position: Int): List<String> {
        val chapters = database.analysisDao.getChapters(bookId)
        if (chapters.isEmpty()) return emptyList()
        val current = chapters.lastOrNull { it.readerIndex <= position }?.index ?: return emptyList()
        return database.novelEntityDao.getEntitiesOfType(bookId, CHARACTER)
            .filter { it.firstChapterIndex in 0..current }
            .sortedByDescending { it.mentionCount }
            .take(MAX_CHARACTERS)
            .map { it.name }
    }

    private fun load(bookId: Int): Entry? {
        val file = File(directory, "$bookId.json")
        if (!file.exists()) return null
        return runCatching { json.decodeFromString<Entry>(file.readText()) }
            .onFailure { logE(TAG, "Unreadable recap cache for [$bookId]: ${it.message}") }
            .getOrNull()
    }

    private fun save(bookId: Int, entry: Entry) {
        runCatching {
            directory.mkdirs()
            File(directory, "$bookId.json").writeText(json.encodeToString(Entry.serializer(), entry))
        }.onFailure { logE(TAG, "Could not save recap cache for [$bookId]: ${it.message}") }
    }

    @Serializable
    private data class Entry(
        val lastReadAt: Long = 0,
        /** Reader index [summary] was written for; a moved reader needs a new one. */
        val position: Int = -1,
        val summary: String? = null
    )

    private companion object {
        const val TAG = "Recap"
        const val CHARACTER = "CHARACTER"

        /**
         * About 650 tokens of the latest text: the scene the reader left. More
         * made the 0.5B model copy passages instead of summarising them.
         */
        const val RECENT_CHARS = 2_500
        const val MAX_CHARACTERS = 6
        /** The verbatim "where you left off" excerpt: a paragraph or two. */
        const val LEFT_OFF_CHARS = 500

        /** Shorter than this is a failed generation, not a recap. */
        const val MIN_SUMMARY_CHARS = 40

        const val SYSTEM_PROMPT =
            "Summarize the story passages you are given in 2 to 4 short sentences, in " +
                "the past tense, saying who did what. Describe only events in the " +
                "passages. Do not quote them and do not guess what happens next."
    }
}

/**
 * The paragraphs immediately before [position] (exclusive of anything after
 * it), oldest first, totalling at most [maxChars]. Chapter titles are skipped:
 * they would read as events. A paragraph that alone exceeds the budget is
 * trimmed from the front so the end — the part closest to the reader — stays.
 */
internal fun recentPassages(text: List<ReaderText>, position: Int, maxChars: Int): List<String> {
    if (text.isEmpty() || position < 0) return emptyList()
    val end = position.coerceAtMost(text.lastIndex)
    val picked = ArrayDeque<String>()
    var used = 0
    for (index in end downTo 0) {
        val paragraph = (text[index] as? ReaderText.Text)?.line?.text?.trim() ?: continue
        if (paragraph.isEmpty()) continue
        if (used + paragraph.length > maxChars) {
            if (picked.isEmpty()) picked.addFirst(paragraph.takeLast(maxChars))
            break
        }
        picked.addFirst(paragraph)
        used += paragraph.length
    }
    return picked.toList()
}

/** Title of the chapter containing [position], if the text has chapters. */
internal fun chapterAt(text: List<ReaderText>, position: Int): String? {
    if (text.isEmpty() || position < 0) return null
    for (index in position.coerceAtMost(text.lastIndex) downTo 0) {
        val chapter = text[index] as? ReaderText.Chapter ?: continue
        return chapter.title.trim().takeIf { it.isNotEmpty() }
    }
    return null
}

/**
 * The user turn of the recap prompt: the passages, then a cue to summarise
 * them. The rules live in [SYSTEM_PROMPT].
 *
 * Both obvious alternatives failed on the 0.5B model when measured on real
 * novels. A worked example (what the Ask prompt uses) was copied into the
 * recap verbatim — "Mira reminded Elias…" in a Sherlock Holmes summary — and
 * mentioning "the reader" made it narrate about the reader and paste whole
 * passages back.
 */
internal fun recapPrompt(
    bookTitle: String,
    chapterTitle: String?,
    characters: List<String>,
    passages: List<String>
): String = buildString {
    append("Story: ").append(bookTitle)
    if (chapterTitle != null) append(" (").append(chapterTitle).append(')')
    append('\n')
    if (characters.isNotEmpty()) {
        append("Characters: ").append(characters.joinToString(", ")).append('\n')
    }
    append('\n')
    passages.forEach { append(it).append("\n\n") }
    append("Summary of the passages above:")
}

/**
 * Strips what small models wrap around an answer: a repeated "Recap:" label,
 * surrounding quotes, and a trailing sentence cut off by the token limit.
 */
internal fun cleanSummary(raw: String): String {
    var text = raw.trim()
        .removePrefix("Summary:").removePrefix("Recap:").trim()
        .trim('"', '“', '”').trim()
    val ends = sentenceEnds(text)
    if (ends.isEmpty()) return text
    // Split into whole sentences, dropping one the token limit cut off.
    var start = 0
    val sentences = ends.map { end -> text.substring(start, end + 1).trim().also { start = end + 1 } }
    // Small models loop ("Elizabeth told her aunt… Elizabeth told her aunt…"),
    // and one that keeps going is padding, not recapping: keep the first few
    // distinct sentences.
    return sentences
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase() }
        .take(MAX_SENTENCES)
        .joinToString(" ")
}

/**
 * Index of the last character of each complete sentence. A period after a
 * title or an initial is not one — trimming at "Mr." cut a recap off at
 * "…surprised to learn that Mr."
 */
private fun sentenceEnds(text: String): List<Int> =
    SENTENCE_END.findAll(text)
        .filterNot { match ->
            val word = text.substring(0, match.range.first).takeLastWhile { it.isLetter() }
            text[match.range.first] == '.' &&
                (word.lowercase() in ABBREVIATIONS || (word.length == 1 && word[0].isUpperCase()))
        }
        .map { it.range.last }
        .toList()

private const val MAX_SENTENCES = 4

private val ABBREVIATIONS = setOf(
    "mr", "mrs", "ms", "dr", "st", "jr", "sr", "prof", "rev", "capt", "col", "gen", "lt", "sgt", "mt"
)

/** Terminal punctuation, optionally inside a closing quote, followed by space or the end. */
private val SENTENCE_END = Regex("[.!?][”\"’']?(?=\\s|$)")
