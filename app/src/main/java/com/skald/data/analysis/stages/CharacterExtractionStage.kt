/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.stages

import com.skald.data.analysis.AnalysisContext
import com.skald.data.local.dto.EntityMentionEntity
import com.skald.data.local.dto.NovelEntityEntity
import com.skald.data.tts.CharacterAnalyzerProvider
import com.skald.data.tts.TtsPreferences
import com.skald.domain.analysis.AnalysisStageRunner
import com.skald.domain.analysis.StageProgress
import com.skald.domain.model.analysis.AnalysisStage
import com.skald.domain.model.analysis.EntityType
import com.skald.domain.tts.narration.NarrationBlock
import com.skald.domain.tts.narration.NarrationSegmenter
import com.skald.domain.tts.narration.Speaker
import com.skald.domain.tts.narration.analysis.CharacterProfile
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlin.coroutines.coroutineContext

/**
 * Works out the cast, then finds where each of them appears.
 *
 * The cast comes from the narration analysers this app already has — the same
 * dialogue attribution that decides which voice speaks a line during playback.
 * Reusing it means character search and character voices can never disagree
 * about who is in the book, and it costs nothing extra: the heuristic pass is
 * pattern matching over sentences that have already been segmented.
 *
 * The optional deep scan runs only when the user has turned it on *and* its
 * model is already downloaded. Analysis is a background job on a phone battery,
 * so a several-hundred-megabyte language model is never pulled in on its own
 * initiative — the heuristic result is written first either way, and the model
 * pass upgrades it in place.
 */
class CharacterExtractionStage(
    private val analyzers: CharacterAnalyzerProvider,
    private val preferences: TtsPreferences
) : AnalysisStageRunner<AnalysisContext> {

    override val stage = AnalysisStage.CHARACTER_EXTRACTION

    override suspend fun run(context: AnalysisContext, report: suspend (StageProgress) -> Unit) {
        val paragraphs = context.paragraphs()
        val entityDao = context.database.novelEntityDao

        entityDao.deleteMentions(context.bookId)
        entityDao.deleteEntities(context.bookId)

        report(StageProgress(0, 0, "Reading dialogue"))

        val utterances = NarrationSegmenter().segment(
            paragraphs.map { NarrationBlock(index = it.readerIndex, text = it.text) }
        )
        coroutineContext.ensureActive()

        report(StageProgress(0, 0, "Identifying characters"))

        var profiles: List<CharacterProfile> = analyzers.heuristic.analyze(utterances)

        // How many sentences each name is credited with speaking. A real
        // character speaks repeatedly; a name that surfaces once is far more
        // likely to be an attribution the segmenter misread, and storing it
        // gives the reader a character page for someone who does not exist.
        val linesSpoken = utterances
            .mapNotNull { (it.speaker as? Speaker.Character)?.name }
            .groupingBy { it }
            .eachCount()

        val deepScanWanted = runCatching { preferences.deepCharacterScan.first() }.getOrDefault(false)
        if (deepScanWanted) {
            analyzers.deepScanAnalyzer()?.let { deep ->
                runCatching { deep.analyze(utterances) }
                    .onSuccess { modelProfiles ->
                        // The model's view wins on gender, but a character it
                        // missed is not evidence of absence — keep both casts.
                        val merged = LinkedHashMap<String, CharacterProfile>()
                        profiles.forEach { merged[it.name] = it }
                        modelProfiles.forEach { merged[it.name] = it }
                        profiles = merged.values.toList()
                    }
            }
        }

        coroutineContext.ensureActive()

        val chunks = context.database.chunkDao.getChunks(context.bookId)
        val names = profiles.filter { profile ->
            profile.name.isNotBlank() && (linesSpoken[profile.name] ?: 0) >= MIN_SPOKEN_LINES
        }
        report(StageProgress(0, chunks.size, "Locating appearances"))

        // One pass over the chunks, not one pass per character.
        //
        // The previous version walked every chunk three times for each name —
        // once to count, once to find the chapter range, once to record the
        // offsets — with a case-insensitive `contains` re-lowercasing the same
        // passage every time. On a novel with a hundred named characters that is
        // hundreds of millions of character comparisons in a loop with nothing
        // to cancel at, which is what made "Stop" appear to do nothing.
        //
        // Lowercasing each chunk once and scanning the names against it collapses
        // that to a single pass, and the check below gives cancellation somewhere
        // to land.
        val lowerNames = names.map { it.name.lowercase() }
        val counts = IntArray(names.size)
        val firstChapter = IntArray(names.size) { -1 }
        val lastChapter = IntArray(names.size) { -1 }
        val appearances = ArrayList<Appearance>()

        chunks.forEachIndexed { position, chunk ->
            if (position % CANCELLATION_INTERVAL == 0) {
                coroutineContext.ensureActive()
                report(StageProgress(position, chunks.size, "Locating appearances"))
            }

            val haystack = chunk.text.lowercase()
            lowerNames.forEachIndexed { nameIndex, name ->
                val at = haystack.indexOfWord(name)
                if (at < 0) return@forEachIndexed

                counts[nameIndex]++
                if (firstChapter[nameIndex] == -1) firstChapter[nameIndex] = chunk.chapterIndex
                lastChapter[nameIndex] = chunk.chapterIndex
                appearances.add(
                    Appearance(
                        nameIndex = nameIndex,
                        chapterId = chunk.chapterId,
                        chapterIndex = chunk.chapterIndex,
                        chunkId = chunk.id,
                        startOffset = chunk.startOffset + at,
                        endOffset = chunk.startOffset + at + name.length
                    )
                )
            }
        }

        coroutineContext.ensureActive()

        // A name that appears in no passage at all came from an attribution the
        // chunker never kept — drop it rather than store a character the reader
        // can never navigate to.
        val kept = names.indices.filter { counts[it] > 0 }
        entityDao.insertEntities(
            kept.map { index ->
                val profile = names[index]
                NovelEntityEntity(
                    bookId = context.bookId,
                    type = EntityType.CHARACTER.name,
                    name = profile.name,
                    aliases = "",
                    description = null,
                    gender = profile.gender.name,
                    mentionCount = counts[index],
                    firstChapterIndex = firstChapter[index],
                    lastChapterIndex = lastChapter[index],
                    source = profile.source.name
                )
            }
        )

        // Read back for the generated ids, then attach the appearances already
        // collected above so the reader can jump to "where does she first show up".
        val stored = entityDao.getEntitiesOfType(context.bookId, EntityType.CHARACTER.name)
            .associateBy { it.name }
        entityDao.insertMentions(
            appearances.mapNotNull { appearance ->
                val entity = stored[names[appearance.nameIndex].name] ?: return@mapNotNull null
                EntityMentionEntity(
                    bookId = context.bookId,
                    entityId = entity.id,
                    chapterId = appearance.chapterId,
                    chapterIndex = appearance.chapterIndex,
                    chunkId = appearance.chunkId,
                    startOffset = appearance.startOffset,
                    endOffset = appearance.endOffset
                )
            }
        )

        report(StageProgress(chunks.size, chunks.size, "${stored.size} characters"))
    }
}

/** One name found in one chunk, held until the entity ids exist. */
private data class Appearance(
    val nameIndex: Int,
    val chapterId: Long,
    val chapterIndex: Int,
    val chunkId: Long,
    val startOffset: Int,
    val endOffset: Int
)

/**
 * How often the scan checks for cancellation. Small enough that "Stop" feels
 * immediate, large enough that the check itself is not the cost.
 */
private const val CANCELLATION_INTERVAL = 32

/**
 * Index of [word] in this string at word boundaries, or -1.
 *
 * A plain `indexOf` counts "Fang" inside "Fanged" and — before the segmenter was
 * fixed — matched the character "To" in almost every chunk of the book, because
 * "to" is a substring of "into", "stone" and "together". Mention counts and the
 * first/last chapter a character appears in are only meaningful with boundaries.
 */
private fun String.indexOfWord(word: String): Int {
    if (word.isEmpty()) return -1
    var from = 0
    while (true) {
        val at = indexOf(word, from)
        if (at < 0) return -1
        val beforeOk = at == 0 || !this[at - 1].isLetterOrDigit()
        val afterIndex = at + word.length
        val afterOk = afterIndex >= length || !this[afterIndex].isLetterOrDigit()
        if (beforeOk && afterOk) return at
        from = at + 1
    }
}

/** Sentences a name must speak before it is stored as a character. */
private const val MIN_SPOKEN_LINES = 2
