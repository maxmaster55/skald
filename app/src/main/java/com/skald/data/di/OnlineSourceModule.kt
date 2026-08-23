/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.di

import com.skald.data.repository.OnlineSourceRepositoryImpl
import com.skald.data.source.OnlineSource
import com.skald.data.source.SourceCatalog
import com.skald.domain.repository.OnlineSourceRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class OnlineSourceModule {

    @Binds
    @Singleton
    abstract fun bindOnlineSourceRepository(
        onlineSourceRepositoryImpl: OnlineSourceRepositoryImpl
    ): OnlineSourceRepository

    companion object {
        /**
         * The catalog owns the source list. Multibindings would need one
         * @Binds method per site, which is untenable at a few hundred of them.
         */
        @Provides
        @Singleton
        fun provideSources(): Map<String, @JvmSuppressWildcards OnlineSource> =
            SourceCatalog.byId
    }
}
