/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import com.skald.domain.tts.TtsEngine
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsModel
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The single place that knows which engines exist.
 *
 * Settings shows [available] and stores a [TtsEngineId]; the player asks for
 * [engine] and never learns which backend it got. Adding Piper or Matcha later
 * means writing one [TtsEngine] subclass and adding one line to the map in
 * `TtsModule` — nothing else in the app changes.
 */
@Singleton
class TtsEngineProvider @Inject constructor(
    private val engines: Map<TtsEngineId, @JvmSuppressWildcards TtsEngine>,
    private val installer: TtsModelInstaller
) {

    /** Every engine Skald ships, for the settings picker. */
    val available: List<TtsModel>
        get() = TtsEngineId.entries.mapNotNull { id -> engines[id]?.model }

    fun engine(id: TtsEngineId): TtsEngine =
        engines[id] ?: error("No TTS engine registered for $id")

    fun isInstalled(id: TtsEngineId): Boolean {
        val model = engine(id).model
        return model.isBuiltIn || installer.isInstalled(model)
    }

    /**
     * Returns a loaded, ready-to-use engine, or a failure if its model has not
     * been downloaded yet — the caller is expected to send the user to the
     * download prompt rather than silently pulling 150 MB over mobile data.
     */
    suspend fun loaded(id: TtsEngineId): Result<TtsEngine> {
        val engine = engine(id)
        if (engine.model.isBuiltIn) {
            // No files to point at; the engine sources everything from the OS.
            return engine.load(installer.modelDir(engine.model)).map { engine }
        }
        if (!installer.isInstalled(engine.model)) {
            return Result.failure(TtsModelNotInstalled(engine.model))
        }
        return engine.load(installer.modelDir(engine.model)).map { engine }
    }
}

class TtsModelNotInstalled(val model: TtsModel) :
    IllegalStateException("Voice model '${model.displayName}' is not installed")
