/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.repository

import com.skald.core.CoverImage
import com.skald.domain.model.file.File
import com.skald.domain.model.library.Book

interface FileSystemRepository {
    suspend fun searchFiles(
        query: String = ""
    ): Result<List<File>>

    suspend fun getBookFromFile(
        file: File
    ): Result<Pair<Book, CoverImage?>>
}