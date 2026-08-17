/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.service

import com.skald.data.model.file.CachedFile
import com.skald.domain.model.library.Book

interface FileProvider {
    fun getFileFromBook(book: Book): Result<CachedFile>
    fun getStorageFiles(): Result<List<CachedFile>>
}