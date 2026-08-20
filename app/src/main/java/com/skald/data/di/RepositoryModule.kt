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
import com.skald.data.local.data_store.DataStore
import com.skald.data.local.data_store.DataStoreImpl
import com.skald.data.mapper.book.BookMapper
import com.skald.data.mapper.book.BookMapperImpl
import com.skald.data.mapper.category.CategoryMapper
import com.skald.data.mapper.category.CategoryMapperImpl
import com.skald.data.mapper.color_preset.ColorPresetMapper
import com.skald.data.mapper.color_preset.ColorPresetMapperImpl
import com.skald.data.mapper.file.FileMapper
import com.skald.data.mapper.file.FileMapperImpl
import com.skald.data.mapper.history.HistoryMapper
import com.skald.data.mapper.history.HistoryMapperImpl
import com.skald.data.parser.cover.CoverParser
import com.skald.data.parser.cover.CoverParserImpl
import com.skald.data.parser.file.FileParser
import com.skald.data.parser.file.FileParserImpl
import com.skald.data.parser.text.TextParser
import com.skald.data.parser.text.TextParserImpl
import com.skald.data.audiobook.AudiobookRepositoryImpl
import com.skald.data.repository.AnalysisRepositoryImpl
import com.skald.data.repository.BookRepositoryImpl
import com.skald.data.repository.CategoryRepositoryImpl
import com.skald.data.repository.ColorPresetRepositoryImpl
import com.skald.data.repository.FileSystemRepositoryImpl
import com.skald.data.repository.HistoryRepositoryImpl
import com.skald.data.repository.PermissionRepositoryImpl
import com.skald.domain.audiobook.AudiobookRepository
import com.skald.domain.repository.AnalysisRepository
import com.skald.domain.repository.BookRepository
import com.skald.domain.repository.CategoryRepository
import com.skald.domain.repository.ColorPresetRepository
import com.skald.domain.repository.FileSystemRepository
import com.skald.domain.repository.HistoryRepository
import com.skald.domain.repository.PermissionRepository
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    abstract fun bindDataStore(
        dataStoreImpl: DataStoreImpl
    ): DataStore

    @Binds
    @Singleton
    abstract fun bindAnalysisRepository(
        analysisRepositoryImpl: AnalysisRepositoryImpl
    ): AnalysisRepository

    @Binds
    @Singleton
    abstract fun bindBookRepository(
        bookRepositoryImpl: BookRepositoryImpl
    ): BookRepository

    @Binds
    @Singleton
    abstract fun bindAudiobookRepository(
        audiobookRepositoryImpl: AudiobookRepositoryImpl
    ): AudiobookRepository

    @Binds
    @Singleton
    abstract fun bindHistoryRepository(
        historyRepositoryImpl: HistoryRepositoryImpl
    ): HistoryRepository

    @Binds
    @Singleton
    abstract fun bindColorPresetRepository(
        colorPresetRepositoryImpl: ColorPresetRepositoryImpl
    ): ColorPresetRepository

    @Binds
    @Singleton
    abstract fun bindFileSystemRepository(
        fileSystemRepositoryImpl: FileSystemRepositoryImpl
    ): FileSystemRepository

    @Binds
    @Singleton
    abstract fun bindPermissionRepository(
        permissionRepositoryImpl: PermissionRepositoryImpl
    ): PermissionRepository

    @Binds
    @Singleton
    abstract fun bindCategoryRepository(
        categoryRepositoryImpl: CategoryRepositoryImpl
    ): CategoryRepository

    @Binds
    @Singleton
    abstract fun bindBookMapper(
        bookMapperImpl: BookMapperImpl
    ): BookMapper

    @Binds
    @Singleton
    abstract fun bindHistoryMapper(
        historyMapperImpl: HistoryMapperImpl
    ): HistoryMapper

    @Binds
    @Singleton
    abstract fun bindColorPresetMapper(
        colorPresetMapperImpl: ColorPresetMapperImpl
    ): ColorPresetMapper

    @Binds
    @Singleton
    abstract fun bindCategoryMapper(
        categoryMapperImpl: CategoryMapperImpl
    ): CategoryMapper

    @Binds
    @Singleton
    abstract fun bindFileMapper(
        fileMapperImpl: FileMapperImpl
    ): FileMapper

    @Binds
    @Singleton
    abstract fun bindFileParser(
        fileParserImpl: FileParserImpl
    ): FileParser

    @Binds
    @Singleton
    abstract fun bindCoverParser(
        coverParserImpl: CoverParserImpl
    ): CoverParser

    @Binds
    @Singleton
    abstract fun bindTextParser(
        textParserImpl: TextParserImpl
    ): TextParser
}