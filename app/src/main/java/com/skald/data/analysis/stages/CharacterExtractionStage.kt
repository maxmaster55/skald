/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.stages

import androidx.room.withTransaction
import com.skald.core.log.logD
import com.skald.data.analysis.AnalysisContext
import com.skald.data.local.dto.EntityMentionEntity
import com.skald.data.local.dto.NovelEntityEntity
import com.skald.data.tts.CharacterAnalyzerProvider
import com.skald.data.tts.TtsPreferences
import com.skald.domain.analysis.AnalysisStageRunner
import com.skald.domain.analysis.StageProgress
import com.skald.domain.model.analysis.AnalysisStage
import com.skald.domain.model.analysis.CharacterImportance
import com.skald.domain.model.analysis.EntityType
import com.skald.domain.tts.narration.NarrationBlock
import com.skald.domain.tts.narration.NarrationSegmenter
import com.skald.domain.tts.narration.Gender
import com.skald.domain.tts.narration.Speaker
import com.skald.domain.tts.narration.analysis.CharacterCandidate
import com.skald.domain.tts.narration.analysis.CharacterProfile
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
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

        /** First line each name speaks, as evidence for the verification prompt. */
        val firstLineBySpeaker = HashMap<String, String>()
        utterances.forEach { utterance ->
            val name = (utterance.speaker as? Speaker.Character)?.name ?: return@forEach
            firstLineBySpeaker.putIfAbsent(name, utterance.text)
        }

        val deepScanWanted = runCatching { preferences.deepCharacterScan.first() }.getOrDefault(false)
        logD("CharacterExtraction", "deepScanWanted=$deepScanWanted")
        if (deepScanWanted) {
            analyzers.deepScanAnalyzer()?.let { deep ->
                // The model judges the heuristic's shortlist; it does not re-read
                // the book. Finding candidates across a million sentences is
                // pattern matching and already done — only "is this a person"
                // needs a model, and that is a few prompts rather than thousands.
                val shortlist = profiles
                    .filter { (linesSpoken[it.name] ?: 0) >= MIN_SPOKEN_LINES }
                    .sortedByDescending { linesSpoken[it.name] ?: 0 }
                    .take(MAX_VERIFIED_CANDIDATES)
                    .map { profile ->
                        CharacterCandidate(
                            name = profile.name,
                            linesSpoken = linesSpoken[profile.name] ?: 0,
                            sample = firstLineBySpeaker[profile.name].orEmpty()
                        )
                    }

                logD("CharacterExtraction", "verifying ${shortlist.size} candidates")
                try {
                    runCatching {
                        deep.verify(shortlist) { fraction ->
                            report(
                                StageProgress(
                                    (fraction * 100).toInt().coerceIn(0, 99),
                                    100,
                                    "Verifying characters"
                                )
                            )
                        }
                    }.onSuccess { verified ->
                        // Empty means the model answered nothing usable — a
                        // failed load, a garbled response, an unparseable format.
                        // Treating that as "none of them are real" would wipe the
                        // entire cast on one bad generation, so an empty result
                        // means verification did not happen, not that everyone
                        // was rejected.
                        profiles = applyVerification(
                            profiles = profiles,
                            judged = shortlist.mapTo(mutableSetOf()) { it.name },
                            verified = verified.orEmpty()
                        )
                    }.onFailure {
                        logD("CharacterExtraction", "verify failed, keeping heuristic: ${it.message}")
                    }
                } finally {
                    deep.close()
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
                widenChapterRange(firstChapter, lastChapter, nameIndex, chunk.chapterIndex)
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

        // The old cast is dropped here rather than at the top of the stage.
        // Everything above this point is cancellable and can take minutes on the
        // deep scan, so deleting first meant a Stop left the book with no
        // characters at all until someone re-ran the whole analysis.
        // NonCancellable because a cancellation between the delete and the
        // inserts would do exactly the same damage.
        // One transaction too: observers of the entity table must never see the
        // half-written cast (rows without mentions or importance).
        val storedCount = withContext(NonCancellable) { context.database.withTransaction {
        entityDao.deleteMentions(context.bookId)
        entityDao.deleteEntities(context.bookId)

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

        // Importance decides who is worth an image search later, and it is pure
        // arithmetic over data already in the table — no model call, because
        // "how central is this character" is answered well enough by how often
        // they appear and how much of the book they appear across.
        val totalChapters = context.database.analysisDao.countChapters(context.bookId)
        val topMentions = stored.values.maxOfOrNull { it.mentionCount } ?: 0
        stored.values.forEach { entity ->
            entityDao.setImportance(
                entity.id,
                importanceOf(entity.mentionCount, topMentions, entity.spanIn(totalChapters)).name
            )
        }
        stored.size
        } }

        report(StageProgress(chunks.size, chunks.size, "$storedCount characters"))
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

/**
 * How many names the model is asked to judge. Beyond the busiest few dozen
 * speakers the tail is walk-on parts, and each batch of 15 costs a prompt.
 */
private const val MAX_VERIFIED_CANDIDATES = 60

/**
 * Merge a verification result back into the heuristic cast.
 *
 * Three rules, and the first is the one that matters most:
 *
 *  - An empty [verified] means verification did not happen — a failed model
 *    load, a garbled response, an unparseable format. Treating that as "nobody
 *    is real" would wipe the whole cast on one bad generation, so the heuristic
 *    result stands.
 *  - A name that was judged and not confirmed is dropped; that is the entire
 *    point of asking.
 *  - A name outside the shortlist keeps its heuristic result rather than being
 *    punished for not making the cut.
 *
 * Gender falls back to the heuristic's answer, because the model is far better
 * at "is this a person" than at guessing gender, and UNKNOWN from the model is
 * an absence of opinion rather than a correction.
 */
internal fun applyVerification(
    profiles: List<CharacterProfile>,
    judged: Set<String>,
    verified: List<CharacterProfile>
): List<CharacterProfile> {
    if (verified.isEmpty()) return profiles

    val confirmed = verified.associateBy { it.name }
    return profiles.mapNotNull { profile ->
        if (profile.name !in judged) return@mapNotNull profile
        val model = confirmed[profile.name] ?: return@mapNotNull null
        if (model.gender == Gender.UNKNOWN) model.copy(gender = profile.gender) else model
    }
}

/** How much of the book a character appears across, 0..1. */
private fun NovelEntityEntity.spanIn(totalChapters: Int): Float {
    if (totalChapters <= 0 || firstChapterIndex < 0 || lastChapterIndex < 0) return 0f
    return ((lastChapterIndex - firstChapterIndex + 1).toFloat() / totalChapters).coerceIn(0f, 1f)
}

/**
 * Records that name [nameIndex] appears in [chapterIndex]. Min/max rather than
 * first-seen/last-seen, so the range is right whatever order the chunks arrive
 * in (an interleaved order once produced first > last and a zero span).
 */
internal fun widenChapterRange(first: IntArray, last: IntArray, nameIndex: Int, chapterIndex: Int) {
    first[nameIndex] = if (first[nameIndex] < 0) chapterIndex else minOf(first[nameIndex], chapterIndex)
    last[nameIndex] = if (last[nameIndex] < 0) chapterIndex else maxOf(last[nameIndex], chapterIndex)
}

/**
 * Rank a character against the book's most-mentioned one.
 *
 * Relative rather than absolute: a novella's lead may be mentioned forty times
 * and an epic's four thousand, so a fixed threshold would call every character
 * in a short book minor. Presence across the book separates a lead from someone
 * who dominates one chapter and then leaves.
 */
internal fun importanceOf(
    mentions: Int,
    topMentions: Int,
    span: Float
): CharacterImportance = when {
    mentions <= 0 || topMentions <= 0 -> CharacterImportance.UNKNOWN
    mentions >= topMentions * MAIN_SHARE && span >= MAIN_SPAN -> CharacterImportance.MAIN
    mentions >= topMentions * IMPORTANT_SHARE -> CharacterImportance.IMPORTANT
    else -> CharacterImportance.MINOR
}

/** Share of the lead's mentions needed to count as a main character. */
private const val MAIN_SHARE = 0.35f

/** ...and how much of the book they must span, so a one-arc figure is not a lead. */
private const val MAIN_SPAN = 0.25f

private const val IMPORTANT_SHARE = 0.08f
