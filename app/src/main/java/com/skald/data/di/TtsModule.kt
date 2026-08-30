/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.di

import com.skald.data.tts.AndroidSystemTtsEngine
import com.skald.data.tts.KittenTtsEngine
import com.skald.data.tts.KokoroTtsEngine
import com.skald.data.tts.MatchaTtsEngine
import com.skald.data.tts.PocketTtsEngine
import com.skald.data.tts.PiperTtsEngine
import com.skald.data.tts.VendorTtsEngine
import com.skald.domain.tts.TtsEngine
import com.skald.domain.tts.TtsEngineId
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Registry of synthesis backends.
 *
 * Kokoro is the only entry for now. A new engine becomes selectable in settings
 * by subclassing [TtsEngine] and adding one line to the map below; nothing
 * downstream of `TtsEngineProvider` needs to change.
 *
 * Constructing an engine is cheap — no weights are touched until it is loaded —
 * so building the whole map eagerly costs nothing.
 */
@Module
@InstallIn(SingletonComponent::class)
object TtsModule {

    @Provides
    @Singleton
    fun provideTtsEngines(
        kokoro: KokoroTtsEngine,
        matcha: MatchaTtsEngine,
        piper: PiperTtsEngine,
        kitten: KittenTtsEngine,
        pocket: PocketTtsEngine,
        system: AndroidSystemTtsEngine,
        vendor: VendorTtsEngine
    ): Map<TtsEngineId, TtsEngine> = mapOf(
        TtsEngineId.SYSTEM to system,
        TtsEngineId.VENDOR to vendor,
        TtsEngineId.KOKORO to kokoro,
        TtsEngineId.MATCHA to matcha,
        TtsEngineId.PIPER to piper,
        TtsEngineId.KITTEN to kitten,
        TtsEngineId.POCKET to pocket
    )
}
