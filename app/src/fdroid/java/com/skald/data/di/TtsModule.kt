/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.di

import com.skald.data.tts.AndroidSystemTtsEngine
import com.skald.domain.tts.TtsEngine
import com.skald.domain.tts.TtsEngineId
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * fdroid flavor: the neural engines need the prebuilt sherpa-onnx runtime, so
 * only the system TextToSpeech engine is registered.
 */
@Module
@InstallIn(SingletonComponent::class)
object TtsModule {

    @Provides
    @Singleton
    fun provideTtsEngines(
        system: AndroidSystemTtsEngine
    ): Map<TtsEngineId, TtsEngine> = mapOf(TtsEngineId.SYSTEM to system)
}
