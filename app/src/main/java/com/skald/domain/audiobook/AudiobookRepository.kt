/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.audiobook

import com.skald.domain.model.reader.ReaderText
import com.skald.domain.tts.TtsEngineId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * The whole generated-audiobook feature behind one door.
 *
 * View models talk to this and never to the database, the generator, the
 * services or the file system. Generation is backgrounded and resumable;
 * playback is a foreground media session. The caller's job is just to observe
 * [observeProgress] and [playback] and to forward button presses.
 */
interface AudiobookRepository {

    fun observeProgress(bookId: Int): Flow<AudiobookProgress?>

    suspend fun getProgress(bookId: Int): AudiobookProgress?

    /**
     * Queue a book for generation, resuming rather than restarting where possible.
     *
     * [engineId] pins this run to one voice/engine, as chosen in
     * [AudiobookVoiceOption] picker; null falls back to the user's globally
     * active voice (e.g. resuming a paused run keeps whatever it started with).
     * [startChapterIndex], [endChapterIndex], and [bufferChapters] only matter the first time a
     * book is generated — see [com.skald.data.audiobook.AudiobookGenerator.generate].
     */
    fun requestGeneration(
        bookId: Int,
        engineId: TtsEngineId? = null,
        startChapterIndex: Int = 0,
        endChapterIndex: Int = -1,
        bufferChapters: Int = 0,
        force: Boolean = false
    )

    /**
     * Every installed voice/engine with a per-book conversion time estimate for
     * [bookId], fastest first. Powers the voice picker shown before generation
     * starts.
     */
    suspend fun voiceOptions(bookId: Int): List<AudiobookVoiceOption>

    /** Chapter titles in book order, for the "start from" picker. */
    suspend fun chapterTitles(bookId: Int): List<String>

    /**
     * Change how many chapters generation stays ahead of playback, live — the
     * running render picks this up on its own between chapters. 0 = no cap.
     */
    suspend fun setBufferChapters(bookId: Int, count: Int)

    /** The default buffer size offered when starting a new audiobook. */
    val defaultBufferChapters: Flow<Int>

    suspend fun setDefaultBufferChapters(count: Int)

    /** Resume everything left mid-generation by a previous process. Called at startup. */
    fun resumeUnfinished()

    /** Stop one book's generation; it can be resumed later from the next chapter. */
    fun cancelGeneration(bookId: Int)

    /** Remove the audiobook and every audio file. Reading position is untouched. */
    suspend fun delete(bookId: Int)

    /** How much storage a finished audiobook will use, for the up-front prompt. */
    suspend fun estimate(bookId: Int): AudiobookEstimate

    /** True when this book's audio is gone or was never generated. */
    suspend fun isAvailable(bookId: Int): Boolean

    /** Finished chapter WAV files in chapter order, for export/sharing. */
    suspend fun completedChapterFiles(bookId: Int): List<java.io.File>

    /* ---- playback of a generated audiobook ---- */

    val playback: StateFlow<AudiobookPlaybackState>

    /** Start (or resume) the generated audiobook for [bookId]. */
    fun play(bookId: Int)

    fun togglePlayPause()
    fun nextChapter()
    fun previousChapter()
    fun seekToMs(positionMs: Long)
    fun setSpeed(speed: Float)
    fun stopPlayback()
}

/** What the "are you sure?" prompt needs to say before a multi-hour render. */
data class AudiobookEstimate(
    val bookId: Int,
    val chapterCount: Int,
    val durationMs: Long,
    val bytes: Long
)

/**
 * One selectable voice/engine in the "which voice should convert this book?"
 * picker, with a conversion-time estimate for the specific book in hand.
 *
 * [conversionMs] is a compute-time estimate — how long this device is expected
 * to spend synthesising, not the length of the resulting audio — derived from
 * [TtsModel.realTimeFactor] (seconds of compute per second of audio, measured
 * on reference hardware) scaled by this book's character count. It is a
 * baseline, not a live measurement of this specific phone, so treat it as
 * "roughly" rather than exact.
 */
data class AudiobookVoiceOption(
    val engineId: TtsEngineId,
    val displayName: String,
    val summary: String,
    val conversionMs: Long,
    val isFastest: Boolean
)