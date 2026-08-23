/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import com.skald.core.CoverImage
import com.skald.core.data.ExtensionsData
import com.skald.data.local.room.BookDatabase
import com.skald.data.mapper.file.FileMapper
import com.skald.data.model.file.CachedFile
import com.skald.data.parser.cover.CoverParser
import com.skald.data.parser.file.FileParser
import com.skald.domain.model.file.File
import com.skald.domain.model.library.Book
import com.skald.domain.repository.FileSystemRepository
import com.skald.domain.service.FileProvider
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FileSystemRepositoryImpl @Inject constructor(
    private val database: BookDatabase,
    private val fileMapper: FileMapper,
    private val fileParser: FileParser,
    private val coverParser: CoverParser,
    private val fileProvider: FileProvider
) : FileSystemRepository {

    override suspend fun searchFiles(query: String): Result<List<File>> {
        return withContext(Dispatchers.IO) {
            fileProvider.getStorageFiles().mapCatching { storages ->
                val existingFiles = database.bookDao.searchBooks("").map { it.filePath }

                storages.map { storage ->
                    currentCoroutineContext().ensureActive()
                    storage.getFilesFromStorage(
                        query = query,
                        existingFiles = existingFiles
                    )
                }.flatten()
            }
        }
    }

    private fun CachedFile.isValid(
        query: String,
        existingFiles: List<String>
    ): Boolean {
        if (
            ExtensionsData.fileExtensions.none {
                name.endsWith(
                    it,
                    ignoreCase = true
                )
            }
        ) return false
        if (query.isNotBlank() && !name.contains(query.trim(), ignoreCase = true)) return false
        if (existingFiles.any { it.equals(path, ignoreCase = true) }) return false
        return true
    }

    private suspend fun CachedFile.getFilesFromStorage(
        query: String,
        existingFiles: List<String>
    ): List<File> {
        val files = mutableListOf<File>()
        val scanContext = currentCoroutineContext()
        walk { cachedFile ->
            // CachedFile.walk is synchronous, so make its traversal cooperative.
            // This prevents rapid refresh/search requests from stacking complete
            // storage scans behind one another.
            scanContext.ensureActive()
            if (cachedFile.isValid(query, existingFiles)) {
                files.add(fileMapper.toFile(cachedFile))
            }
        }
        scanContext.ensureActive()
        return files
    }

    override suspend fun getBookFromFile(file: File): Result<Pair<Book, CoverImage?>> =
        runCatching {
            withContext(Dispatchers.IO) {
                val cachedFile = fileMapper.toCachedFile(file)

                val book = fileParser.parse(
                    cachedFile = cachedFile
                ) ?: throw Exception("Could not parse ${file.name}.")
                val coverImage = coverParser.parse(cachedFile = cachedFile)

                return@withContext book to coverImage
            }
        }
}
