/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.use_case.file_system

import com.skald.core.CoverImage
import com.skald.core.log.logE
import com.skald.core.log.logI
import com.skald.domain.model.file.File
import com.skald.domain.model.library.Book
import com.skald.domain.repository.FileSystemRepository
import javax.inject.Inject

private const val TAG = "GetBookFromFile"

class GetBookFromFileUseCase @Inject constructor(
    private val fileSystemRepository: FileSystemRepository
) {

    suspend operator fun invoke(file: File): Pair<Book, CoverImage?>? {
        logI(TAG, "Getting book from [${file.name}] file.")

        return fileSystemRepository.getBookFromFile(file).fold(
            onSuccess = {
                logI(TAG, "Successfully got [${it.first.title}] book from file.")
                it
            },
            onFailure = {
                logE(TAG, "Could not get book from file with error: ${it.message}")
                null
            }
        )
    }
}