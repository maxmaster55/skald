/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import com.skald.data.service.CoverImageHandlerImpl
import com.skald.data.service.FileProviderImpl
import com.skald.domain.service.CoverImageHandler
import com.skald.domain.service.FileProvider
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ServiceModule {

    @Binds
    @Singleton
    abstract fun bindFileProvider(
        fileProviderImpl: FileProviderImpl
    ): FileProvider

    @Binds
    @Singleton
    abstract fun bindCoverImageHandler(
        coverImageHandlerImpl: CoverImageHandlerImpl
    ): CoverImageHandler
}