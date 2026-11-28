/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.use_case.book

import com.skald.core.log.logE
import com.skald.domain.repository.BookRepository
import javax.inject.Inject

private const val TAG = "UpdateBookProgress"

/**
 * Persists only the reading position. Unlike [UpdateBookUseCase] it never
 * rewrites the rest of the row, so a reader holding an old Book snapshot
 * can't undo genres or a cover changed concurrently.
 */
class UpdateBookProgressUseCase @Inject constructor(
    private val bookRepository: BookRepository
) {

    suspend operator fun invoke(
        bookId: Int,
        progress: Float,
        scrollIndex: Int,
        scrollOffset: Int
    ) {
        bookRepository.updateProgress(bookId, progress, scrollIndex, scrollOffset).onFailure {
            logE(TAG, "Could not update progress of [$bookId] with error: ${it.message}")
        }
    }
}
