/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * A neural text-to-speech backend.
 *
 * Skald is built around *streaming* synthesis: a book is never converted up
 * front. The player asks for one sentence at a time and starts playing as soon
 * as the first chunk of audio arrives, staying a small buffer ahead of the
 * playhead. Every engine therefore has to be able to emit audio incrementally
 * and to be cancelled mid-sentence when the user seeks or stops.
 *
 * Implementations are expected to be heavyweight: they hold native memory and a
 * few hundred megabytes of weights. Exactly one instance per engine should be
 * alive, owned by the playback service, and [release]d when it stops.
 *
 * Implementations must be safe to call [synthesize] on from a background
 * dispatcher, but are *not* required to support concurrent synthesis calls —
 * the caller serialises them.
 */
abstract class TtsEngine {

    /** Static description of the model this engine runs. Safe to read before [load]. */
    abstract val model: TtsModel

    /**
     * Guards [load]/[release] so a slow first load can't race a teardown.
     * Subclasses should not need to touch this.
     */
    private val lifecycleMutex = Mutex()

    @Volatile
    private var loaded = false

    /** True once [load] has succeeded and the engine can synthesize. */
    val isReady: Boolean get() = loaded

    /**
     * Output sample rate in Hz, e.g. 24000. Only valid once [isReady].
     * The player uses this to configure its audio track.
     */
    abstract val sampleRate: Int

    /**
     * Speakers this engine offers. Only valid once [isReady], because the voice
     * list generally lives inside the downloaded model files.
     */
    abstract fun voices(): List<TtsVoice>

    /**
     * Bring the engine up from files already present in [modelDir].
     *
     * Downloading and extracting is deliberately *not* the engine's job — see
     * `TtsModelInstaller`. By the time this is called the directory is expected
     * to be complete.
     *
     * Idempotent: calling it on an already-loaded engine succeeds immediately.
     */
    suspend fun load(modelDir: File): Result<Unit> = lifecycleMutex.withLock {
        if (loaded) return@withLock Result.success(Unit)
        onLoad(modelDir).onSuccess { loaded = true }
    }

    /**
     * Synthesize [request] and hand raw audio to [onAudio] as it is produced.
     *
     * [onAudio] receives mono PCM as floats in -1.0..1.0 at [sampleRate], in
     * whatever chunk sizes the model naturally emits. Return `true` to continue
     * or `false` to abandon the rest of the utterance — that is how the player
     * cancels a sentence the user has seeked past. Cancelling this way is not an
     * error and yields [Result.success].
     *
     * [onAudio] is invoked on the calling coroutine's dispatcher and blocks
     * generation, so it must not do anything slow.
     */
    abstract suspend fun synthesize(
        request: TtsRequest,
        onAudio: (samples: FloatArray) -> Boolean
    ): Result<Unit>

    /**
     * Free native resources. The engine may be [load]ed again afterwards.
     * Safe to call when not loaded.
     */
    suspend fun release() = lifecycleMutex.withLock {
        if (!loaded) return@withLock
        loaded = false
        onRelease()
    }

    /** Subclass hook: acquire native resources. Called at most once per load cycle. */
    protected abstract suspend fun onLoad(modelDir: File): Result<Unit>

    /** Subclass hook: release native resources. Called at most once per load cycle. */
    protected abstract suspend fun onRelease()
}
