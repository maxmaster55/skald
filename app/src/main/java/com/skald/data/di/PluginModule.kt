/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.di

import com.skald.data.plugin.FakePluginRepository
import com.skald.domain.plugin.PluginRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class PluginModule {

    // TODO(wasm-host): bind the real wasm plugin host here once it lands.
    @Binds
    @Singleton
    abstract fun bindPluginRepository(fake: FakePluginRepository): PluginRepository
}
