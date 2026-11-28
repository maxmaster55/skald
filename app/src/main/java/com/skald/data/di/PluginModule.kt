/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.di

import com.skald.data.plugin.RealPluginRepository
import com.skald.domain.plugin.PluginRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class PluginModule {

    /** The wasm runtime behind the UI (provided in [PluginHostModule]). */
    @Binds
    @Singleton
    abstract fun bindPluginRepository(real: RealPluginRepository): PluginRepository
}
