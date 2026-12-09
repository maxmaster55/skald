/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.audiobook

import com.skald.data.local.dto.AudiobookChapterEntity
import com.skald.data.local.dto.AudiobookEntity
import com.skald.data.local.room.BookDatabase
import com.skald.data.tts.TtsEngineProvider
import com.skald.data.tts.TtsModelNotInstalled
import com.skald.data.tts.TtsPreferences
import com.skald.data.tts.playback.NarrationSession
import kotlinx.coroutines.delay
import com.skald.data.tts.playback.VoiceGenderPools
import com.skald.domain.audiobook.AudiobookMath
import com.skald.domain.audiobook.AudiobookProgress
import com.skald.domain.audiobook.AudiobookStatus
import com.skald.domain.audiobook.ChapterFailure
import com.skald.domain.audiobook.ChapterRender
import com.skald.domain.audiobook.ChapterRenderEvent
import com.skald.domain.audiobook.ChapterRenderMachine
import com.skald.domain.audiobook.ChapterPlan
import com.skald.domain.audiobook.ChapterPlanner
import com.skald.domain.model.library.Book
import com.skald.domain.repository.BookRepository
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsRequest
import com.skald.domain.tts.TtsVoice
import com.skald.domain.tts.narration.CharacterVoiceRegistry
import com.skald.domain.tts.narration.GenderInferrer
import com.skald.domain.tts.narration.Speaker
import com.skald.domain.tts.narration.Utterance
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Renders a whole book to per-chapter audio files, using the same narration
 * pipeline as live playback.
 *
 * [ChapterPlanner] produces the utterance list and [CharacterVoiceRegistry]
 * assigns the voices — the identical segmentation and casting the reader uses
 * when it reads a book aloud — and this class's only job is to steer synthesis
 * through the engine and land the output as WAV files, one chapter at a time.
 *
 * Resumability is the design centre of everything here:
 *
 *  - **Chapter-at-a-time files.** A chapter is written to a `.tmp` file and only
 *    renamed to its final name once the whole chapter is on disk. The rename is
 *    the commit point, so a process killed mid-chapter can never leave a
 *    playable half-file.
 *  - **Per-chapter state in Room.** Each chapter row flips to COMPLETE only
 *    after its file is published. A restart asks "which chapters are not
 *    COMPLETE" and starts from the first one, skipping everything already done.
 *  - **Honest failure.** No model downloaded, disk full, engine error and
 *    user cancellation each leave a distinct, consistent state instead of a
 *    silent half-done book.
 *
 * Cooperative with coroutine cancellation: the service cancels the job this
 * runs on to stop generation, and every suspension point here abandons the
 * current chapter cleanly, leaving earlier chapters intact.
 */
@Singleton
class AudiobookGenerator @Inject constructor(
    private val database: BookDatabase,
    private val bookRepository: BookRepository,
    private val engines: TtsEngineProvider,
    private val preferences: TtsPreferences,
    private val storage: AudiobookStorage,
    private val narration: NarrationSession,
    private val player: AudiobookPlayer,
    private val analysisRepository: com.skald.domain.repository.AnalysisRepository
) {

    private val planner = ChapterPlanner()
    private val genderInferrer = GenderInferrer()

    private val _progress = MutableStateFlow<AudiobookProgress?>(null)
    val progress: StateFlow<AudiobookProgress?> = _progress.asStateFlow()

    /** Drop the in-memory progress snapshot, e.g. when the service shuts down. */
    fun clear() {
        _progress.value = null
    }

    /**
     * @param engineId Pins this run to one voice/engine, as chosen in the
     * generation picker. Null uses the user's globally active engine — the
     * behaviour before per-book selection existed, still used for resume/retry.
     * @param startChapterIndex Chapter to start rendering from; only honoured
     * the first time this book is generated — a resume or retry ignores it and
     * keeps whatever the run already started at, the same way [engineId]'s
     * pin survives a resume regardless of what is passed here.
     * @param bufferChapters How many chapters generation is allowed to stay
     * ahead of playback before pausing to wait; 0 means no cap. Also only
     * applied on first creation — change it afterwards through
     * [com.skald.data.local.room.AudiobookDao.setBufferChapters], which this
     * loop re-reads on its own between chapters.
     */
    suspend fun generate(
        bookId: Int,
        engineId: TtsEngineId? = null,
        startChapterIndex: Int = 0,
        bufferChapters: Int = 0
    ) {
        val book = bookRepository.getBook(bookId).getOrThrow()
        val readerText = bookRepository.getText(bookId).getOrThrow()
        // Prefer the novel-analysis pipeline's own chapter list — see
        // ChapterPlanner.plan's doc for why the reader's raw markers alone
        // under-count an online-shelved (plain-text) book's real chapters.
        val analysisChapters = analysisRepository.observeChapters(bookId).first()
        val plans = planner.plan(readerText, analysisChapters)
        if (plans.isEmpty()) {
            markFailed(bookId, NO_TEXT_ERROR)
            return
        }

        val audiobookId = ensureRows(bookId, plans, startChapterIndex, bufferChapters)
        val totalChars = plans.sumOf { it.charCount }

        // Load the engine up front so a missing model fails before any chapter
        // state is touched, landing in a consistent FAILED row.
        // Falls back the way live narration does. Without this, the stored
        // engine defaulting to a model that ships undownloaded (MATCHA) meant
        // "Generate audiobook" failed outright on a fresh install, where it
        // used to work on the built-in OS voice.
        val requestedEngineId = engineId ?: preferences.engineId.first()
        val lease = engines.acquire(requestedEngineId)
            .recoverCatching { failure ->
                val alternative = engines.bestInstalledAlternative(requestedEngineId)
                    ?: throw failure
                engines.acquire(alternative).getOrElse { throw failure }
            }
            .getOrElse { failure ->
                markFailed(bookId, friendly(failure))
                return
            }
        val engine = lease.engine

        try {
            // Live narration must not synthesize into the same engine instance
            // at the same time (engines are single-caller). Parking it is enough:
            // a paused NarrationPlayer blocks on its audio track and synthesizes
            // nothing. Its own lease keeps the engine loaded for when it resumes.
            narration.pause()

            val voices = engine.voices()
            val narratorVoiceId = preferences.voiceId.first()
                .coerceIn(0, (voices.size - 1).coerceAtLeast(0))
            val characterVoicesOn = preferences.characterVoices.first()

            val registry = CharacterVoiceRegistry(narratorVoiceId, voices)
            if (characterVoicesOn) primeCast(plans, registry, voices, narratorVoiceId)

            // Generation always renders at natural pace; playback speed is a
            // playback-time feature, so resampling a rendered file is free.
            val speed = 1f
            val sampleRate = engine.sampleRate
            val estimatedDurationMs = plans.sumOf { AudiobookMath.estimateDurationMs(it.charCount, speed) }
            val estimatedBytes = AudiobookMath.estimateBytes(estimatedDurationMs, sampleRate)

            // The engine's per-sentence callback is not a coroutine; a scope that
            // shares our job lets it still see a cancellation as it streams audio.
            val generationScope = CoroutineScope(currentCoroutineContext())

            // Re-seed progress from chapters a previous run already finished.
            // A SKIPPED chapter — before the chosen start point — counts here
            // too: it is settled, never going to render, and leaving it out of
            // completedChars would strand the progress bar short of 100% even
            // once every chapter this run will ever touch is actually done.
            val chapters = database.audiobookDao.getChapters(audiobookId)
            var completedChars = chapters
                .filter { it.status == CHAPTER_COMPLETE || it.status == CHAPTER_SKIPPED }
                .sumOf { plans.getOrNull(it.chapterIndex)?.charCount ?: 0L }
            var durationMs = chapters.filter { it.status == CHAPTER_COMPLETE }.sumOf { it.durationMs }
            var completedChapters = chapters.count {
                it.status == CHAPTER_COMPLETE || it.status == CHAPTER_SKIPPED
            }

            for (plan in plans) {
                currentCoroutineContext().ensureActive()
                // A chapter already COMPLETE or deliberately SKIPPED needs no
                // work; anything else — PENDING, GENERATING, FAILED — is
                // (re-)rendered on this run.
                val chapterStatus = chapters.firstOrNull { it.chapterIndex == plan.index }?.status
                val done = chapterStatus == CHAPTER_COMPLETE || chapterStatus == CHAPTER_SKIPPED
                if (done) {
                    publish(
                        book = book,
                        plans = plans,
                        sampleRate = sampleRate,
                        completedChars = completedChars,
                        totalChars = totalChars,
                        completedChapters = completedChapters,
                        currentChapter = -1,
                        durationMs = durationMs,
                        estimatedBytes = estimatedBytes,
                        status = AudiobookStatus.GENERATING,
                        estimatedDurationMs = estimatedDurationMs
                    )
                    continue
                }

                // Pacing: a positive bufferChapters caps how far ahead of
                // playback this run is allowed to get, re-read live so a
                // change from the player/settings takes effect on the very
                // next chapter rather than needing a restart.
                awaitBufferRoom(bookId, audiobookId, plan.index)
                currentCoroutineContext().ensureActive()

                markChapterGenerating(audiobookId, plan.index)
                val tmp = storage.tmpFile(bookId, plan.index)
                tmp.delete()
                val writer = WavWriter(tmp, sampleRate)
                var chapterCharsDone = 0L
                var render: ChapterRender = ChapterRender.Rendering()
                try {
                    for (utterance in plan.utterances) {
                        currentCoroutineContext().ensureActive()
                        val request = TtsRequest(
                            text = utterance.text,
                            // Named per request rather than by setting a voice on
                            // the engine: live narration shares this engine, and a
                            // speaker id left behind here is one it would pick up.
                            voiceId = if (characterVoicesOn) {
                                registry.voiceFor(utterance.speaker)
                            } else narratorVoiceId,
                            speed = speed
                        )
                        var samples = 0L
                        // Returning false from the audio callback is the engine's
                        // contract for "abandon the rest of this sentence".
                        val result = engine.synthesize(request) { chunk ->
                            writer.write(chunk)
                            samples += chunk.size
                            generationScope.isActive
                        }
                        currentCoroutineContext().ensureActive()
                        render = ChapterRenderMachine.reduce(
                            render,
                            if (result.isSuccess) ChapterRenderEvent.SentenceRendered(samples)
                            else ChapterRenderEvent.SentenceFailed(engineReady = engine.isReady)
                        )
                        if (render is ChapterRender.Failed) break
                        chapterCharsDone += utterance.text.length
                        publish(
                            book = book,
                            plans = plans,
                            sampleRate = sampleRate,
                            completedChars = completedChars + chapterCharsDone,
                            totalChars = totalChars,
                            completedChapters = completedChapters,
                            currentChapter = plan.index,
                            durationMs = durationMs,
                            estimatedBytes = estimatedBytes,
                            status = AudiobookStatus.GENERATING,
                            estimatedDurationMs = estimatedDurationMs
                        )
                    }
                    render = ChapterRenderMachine.reduce(render, ChapterRenderEvent.Finished)
                    val failed = render
                    if (failed is ChapterRender.Failed) {
                        // Never publish near-empty audio as a finished chapter;
                        // the row stays FAILED and a retry re-renders it.
                        writer.abort()
                        markChapterFailed(audiobookId, plan.index, failed.reason)
                        markFailed(bookId, ENGINE_ERROR)
                        return
                    }

                    val chapterDurationMs = writer.finalize()
                    currentCoroutineContext().ensureActive()
                    val finalFile = storage.chapterFile(bookId, plan.index)
                    finalFile.delete()
                    if (!tmp.renameTo(finalFile)) {
                        throw IOException("Could not publish ${finalFile.name}")
                    }

                    markChapterComplete(audiobookId, plan.index, chapterDurationMs, finalFile.absolutePath)
                    completedChars += plan.charCount
                    durationMs += chapterDurationMs
                    completedChapters++
                    publish(
                        book = book,
                        plans = plans,
                        sampleRate = sampleRate,
                        completedChars = completedChars,
                        totalChars = totalChars,
                        completedChapters = completedChapters,
                        currentChapter = -1,
                        durationMs = durationMs,
                        estimatedBytes = estimatedBytes,
                        status = AudiobookStatus.GENERATING,
                        estimatedDurationMs = estimatedDurationMs
                    )
                } catch (e: CancellationException) {
                    writer.abort()
                    // NonCancellable is load-bearing. Room's suspend queries
                    // check the job before they run, so writing PAUSED from an
                    // already-cancelled coroutine throws instead of writing —
                    // leaving the row GENERATING for ever, which is why Stop
                    // appeared to do nothing and the button never went back to
                    // Start.
                    withContext(NonCancellable) { markPaused(audiobookId) }
                    throw e
                } catch (t: Throwable) {
                    writer.abort()
                    markFailed(bookId, friendly(t))
                    return
                }
            }

            database.audiobookDao.upsert(
                AudiobookEntity(
                    id = audiobookId,
                    bookId = bookId,
                    status = COMPLETE,
                    progress = 1f,
                    outputUri = storage.bookDir(bookId).absolutePath,
                    durationMs = durationMs,
                    error = null,
                    createdAt = existingRow(audiobookId)?.createdAt ?: now(),
                    updatedAt = now()
                )
            )
            _progress.value = AudiobookProgress(
                bookId = bookId,
                status = AudiobookStatus.COMPLETE,
                completedChapters = plans.size,
                chapterCount = plans.size,
                currentChapter = -1,
                fraction = 1f,
                durationMs = durationMs,
                estimatedDurationMs = estimatedDurationMs,
                writtenBytes = storage.sizeBytes(bookId),
                estimatedBytes = estimatedBytes,
                updatedAt = now()
            )
        } finally {
            // Frees the weights only if nobody else (paused narration) holds them.
            lease.close(freeIfIdle = true)
        }
    }

    /**
     * Create the audiobook row (if absent) and reconcile chapter rows with the
     * freshly-planned chapter list. Chapters already COMPLETE or SKIPPED are
     * kept; anything else is reset to PENDING so a resume re-renders it rather
     * than trusting a stale mid-flight marker.
     *
     * [startChapterIndex] and [bufferChapters] only take effect the moment the
     * row is created — an existing row keeps whatever it already started with,
     * the same reasoning [generate]'s own doc gives for [TtsEngineId] pinning.
     */
    private suspend fun ensureRows(
        bookId: Int,
        plans: List<ChapterPlan>,
        startChapterIndex: Int,
        bufferChapters: Int
    ): Long {
        val existing = database.audiobookDao.getForBook(bookId)
        val audiobookId = existing?.id ?: database.audiobookDao.upsert(
            AudiobookEntity(
                bookId = bookId,
                status = GENERATING,
                progress = 0f,
                outputUri = null,
                durationMs = 0,
                error = null,
                createdAt = now(),
                updatedAt = now(),
                startChapterIndex = startChapterIndex,
                bufferChapters = bufferChapters
            )
        )
        val current = database.audiobookDao.getChapters(audiobookId)
        val byIndex = current.associateBy { it.chapterIndex }
        val timestamp = now()
        // Only meaningful for a row just created above; an existing row's own
        // stored value is what every chapter below actually gets checked against.
        val effectiveStart = existing?.startChapterIndex ?: startChapterIndex
        plans.forEach { plan ->
            // Rows from before titles were stored pick theirs up on the next resume.
            val row = byIndex[plan.index]?.let { stored ->
                if (stored.title != null) stored
                else stored.copy(title = plan.title).also { database.audiobookDao.upsertChapter(it) }
            }
            val skip = plan.index < effectiveStart
            when {
                row == null -> database.audiobookDao.upsertChapter(
                    AudiobookChapterEntity(
                        audiobookId = audiobookId,
                        // The analysis pipeline's ChapterEntity id; the audiobook
                        // has no separate chapter rows of its own to point at, so
                        // the plan position stands in as a stable identity. The
                        // resume key is the (audiobookId, chapterIndex) unique pair.
                        chapterId = plan.index.toLong(),
                        chapterIndex = plan.index,
                        outputUri = null,
                        durationMs = 0,
                        status = if (skip) CHAPTER_SKIPPED else CHAPTER_PENDING,
                        error = null,
                        updatedAt = timestamp,
                        title = plan.title
                    )
                )
                // Already settled — a chosen start chapter, once picked, is not
                // re-litigated by a later resume with a different (ignored) one.
                row.status == CHAPTER_SKIPPED -> Unit
                row.status != CHAPTER_COMPLETE -> {
                    if (storage.chapterFile(bookId, plan.index).exists()) {
                        database.audiobookDao.upsertChapter(
                            row.copy(
                                status = CHAPTER_COMPLETE,
                                outputUri = storage.chapterFile(bookId, plan.index).absolutePath,
                                durationMs = 0,
                                error = null,
                                updatedAt = now()
                            )
                        )
                    } else {
                        database.audiobookDao.upsertChapter(
                            row.copy(
                                status = CHAPTER_PENDING,
                                outputUri = null,
                                durationMs = 0,
                                error = null,
                                updatedAt = timestamp
                            )
                        )
                    }
                }
            }
        }
        return audiobookId
    }

    /** Seed each character's voice before rendering, as the live session does. */
    private fun primeCast(
        plans: List<ChapterPlan>,
        registry: CharacterVoiceRegistry,
        voices: List<TtsVoice>,
        narratorVoiceId: Int
    ) {
        val genderPools = VoiceGenderPools(voices, narratorVoiceId)
        val seen = LinkedHashSet<String>()
        plans.forEach { plan ->
            plan.utterances.forEach { utterance ->
                val speaker = utterance.speaker
                if (speaker is Speaker.Character && seen.add(speaker.name)) {
                    val gender = genderInferrer.infer(speaker.name, utterance.text)
                    registry.assign(speaker.name, genderPools.nextVoice(gender))
                }
            }
        }
    }

    /** The live progress snapshot the notification and in-app card refine on. */
    private fun publish(
        book: Book,
        plans: List<ChapterPlan>,
        sampleRate: Int,
        completedChars: Long,
        totalChars: Long,
        completedChapters: Int,
        currentChapter: Int,
        durationMs: Long,
        estimatedBytes: Long,
        status: AudiobookStatus,
        estimatedDurationMs: Long
    ) {
        _progress.value = AudiobookProgress(
            bookId = book.id,
            status = status,
            completedChapters = completedChapters,
            chapterCount = plans.size,
            currentChapter = currentChapter,
            fraction = AudiobookMath.fraction(completedChars, totalChars),
            durationMs = durationMs,
            estimatedDurationMs = estimatedDurationMs,
            writtenBytes = AudiobookMath.estimateBytes(
                AudiobookMath.estimateDurationMs(completedChars),
                sampleRate
            ),
            estimatedBytes = estimatedBytes,
            updatedAt = now()
        )
    }

    /**
     * Blocks until [chapterIndex] is within [AudiobookEntity.bufferChapters]
     * of wherever playback actually is (or of the start chapter, before
     * playback has begun at all) — a simple poll rather than a proper
     * suspend-until-condition primitive, since this is pacing a background
     * render, not anything latency-sensitive.
     */
    private suspend fun awaitBufferRoom(bookId: Int, audiobookId: Long, chapterIndex: Int) {
        while (currentCoroutineContext().isActive) {
            val row = database.audiobookDao.getForBookById(audiobookId) ?: return
            val buffer = row.bufferChapters
            if (buffer <= 0) return
            val playbackChapter = playbackChapterFor(bookId, row.startChapterIndex)
            if (chapterIndex <= playbackChapter + buffer) return
            delay(BUFFER_POLL_MS)
        }
    }

    /** Where the listener actually is, or the chosen start before they have pressed play. */
    private fun playbackChapterFor(bookId: Int, startChapterIndex: Int): Int {
        val current = player.state.value
        return if (current.bookId == bookId) current.chapterIndex else startChapterIndex
    }

    private suspend fun markChapterGenerating(audiobookId: Long, chapterIndex: Int) {
        val row = database.audiobookDao.getChapter(audiobookId, chapterIndex) ?: return
        database.audiobookDao.upsertChapter(
            row.copy(status = CHAPTER_GENERATING, error = null, updatedAt = now())
        )
    }

    private suspend fun markChapterComplete(
        audiobookId: Long,
        chapterIndex: Int,
        durationMs: Long,
        outputUri: String
    ) {
        val row = database.audiobookDao.getChapter(audiobookId, chapterIndex) ?: return
        database.audiobookDao.upsertChapter(
            row.copy(
                status = CHAPTER_COMPLETE,
                durationMs = durationMs,
                outputUri = outputUri,
                error = null,
                updatedAt = now()
            )
        )
    }

    private suspend fun markChapterFailed(audiobookId: Long, chapterIndex: Int, reason: ChapterFailure) {
        val row = database.audiobookDao.getChapter(audiobookId, chapterIndex) ?: return
        database.audiobookDao.upsertChapter(
            row.copy(status = CHAPTER_FAILED, outputUri = null, error = reason.name, updatedAt = now())
        )
    }

    /** A run stopped by the user: PENDING the in-flight chapter, mark the row PAUSED. */
    private suspend fun markPaused(audiobookId: Long) {
        val row = existingRow(audiobookId) ?: return
        database.audiobookDao.getChapters(audiobookId)
            .filter { it.status == CHAPTER_GENERATING }
            .forEach { database.audiobookDao.upsertChapter(it.copy(status = CHAPTER_PENDING, updatedAt = now())) }
        database.audiobookDao.upsert(
            row.copy(status = PAUSED, error = null, updatedAt = now())
        )
        _progress.value = null
    }

    /** A fatal error: PENDING the in-flight chapter, mark the row FAILED with a reason. */
    private suspend fun markFailed(bookId: Int, message: String) {
        val row = database.audiobookDao.getForBook(bookId)
        if (row != null) {
            database.audiobookDao.getChapters(row.id)
                .filter { it.status == CHAPTER_GENERATING }
                .forEach { database.audiobookDao.upsertChapter(it.copy(status = CHAPTER_PENDING, updatedAt = now())) }
            database.audiobookDao.upsert(
                row.copy(status = FAILED, error = message, updatedAt = now())
            )
        }
        _progress.value = AudiobookProgress(
            bookId = bookId,
            status = AudiobookStatus.FAILED,
            completedChapters = row?.let { runCatching { database.audiobookDao.countComplete(it.id) }.getOrDefault(0) } ?: 0,
            chapterCount = row?.let { runCatching { database.audiobookDao.getChapters(it.id).size }.getOrDefault(0) } ?: 0,
            currentChapter = -1,
            error = message,
            updatedAt = now()
        )
    }

    private suspend fun existingRow(audiobookId: Long): AudiobookEntity? =
        database.audiobookDao.getForBookById(audiobookId)

    private fun friendly(t: Throwable): String = when (t) {
        is TtsModelNotInstalled -> NO_MODEL_ERROR
        is IOException -> if (t.message?.contains("No space", ignoreCase = true) == true) DISK_FULL_ERROR else GENERIC_ERROR
        else -> GENERIC_ERROR
    }

    private fun now(): Long = System.currentTimeMillis()

    companion object {
        private const val GENERATING = "GENERATING"
        private const val PAUSED = "PAUSED"
        private const val COMPLETE = "COMPLETE"
        private const val FAILED = "FAILED"
        private const val CHAPTER_PENDING = "PENDING"
        private const val CHAPTER_GENERATING = "GENERATING"
        private const val CHAPTER_COMPLETE = "COMPLETE"
        private const val CHAPTER_FAILED = "FAILED"
        /** Before the chosen start chapter — never going to be rendered by this run. */
        private const val CHAPTER_SKIPPED = "SKIPPED"

        /** How often [awaitBufferRoom] rechecks playback position and the buffer size. */
        private const val BUFFER_POLL_MS = 2_000L

        const val NO_MODEL_ERROR = "No voice model installed. Download one in Voice settings first."
        const val DISK_FULL_ERROR = "Not enough storage space to finish this audiobook."
        const val NO_TEXT_ERROR = "This book has no text to read aloud."
        const val GENERIC_ERROR = "Audiobook generation failed."
        const val ENGINE_ERROR = "The voice engine stopped producing audio. Retry to continue from this chapter."
    }
}