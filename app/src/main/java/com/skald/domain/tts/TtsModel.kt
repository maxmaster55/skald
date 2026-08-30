/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts

/**
 * Identifies a synthesis backend. One entry per [TtsEngine] implementation,
 * ordered best-sounding first.
 *
 * Persisted by [name], so entries must not be renamed once shipped.
 */
enum class TtsEngineId {
    SYSTEM,
    VENDOR,
    KOKORO,
    MATCHA,
    PIPER,
    KITTEN,
    POCKET
}

/** A single file fetched alongside the main archive. */
data class RemoteFile(
    val url: String,
    /** Filename to save it as, inside the model directory. */
    val fileName: String,
    val sizeBytes: Long
)

/**
 * Everything needed to describe a downloadable voice model to the user and to
 * fetch it, without loading the engine.
 *
 * Models are far too large to ship inside the APK, so every engine is installed
 * on demand into app-private storage.
 */
data class TtsModel(
    val engineId: TtsEngineId,
    val displayName: String,
    /** One line for the settings list, explaining the trade-off this tier makes. */
    val summary: String,
    /** Directory name under `filesDir/tts`. */
    val installDirName: String,
    val downloadUrl: String,
    /** Compressed download size, for the "this will use X MB of data" prompt. */
    val downloadBytes: Long,
    /** Size once extracted, for the storage prompt. */
    val installedBytes: Long,
    val license: String,
    /**
     * Seconds of compute per second of audio, measured on a Kirin 990 (2019
     * flagship). Below 1.0 means generation outruns playback, which is what
     * makes listening while a book is still converting possible.
     */
    val realTimeFactor: Float,
    /** Extra files fetched after the archive, such as a separate vocoder. */
    val extraFiles: List<RemoteFile> = emptyList()
) {
    /** Whether this model can feed live playback rather than a background convert. */
    val keepsUpWithPlayback: Boolean get() = realTimeFactor < REALTIME_HEADROOM

    /**
     * A built-in engine (the device's own TTS) ships no downloadable weights:
     * it is always available and cannot be deleted.
     */
    val isBuiltIn: Boolean get() = downloadUrl.isEmpty()

    val totalDownloadBytes: Long get() = downloadBytes + extraFiles.sumOf { it.sizeBytes }

    private companion object {
        /**
         * Some margin under 1.0: a model that only just keeps up will fall
         * behind whenever the device is busy or thermally throttled.
         */
        const val REALTIME_HEADROOM = 0.8f
    }
}
