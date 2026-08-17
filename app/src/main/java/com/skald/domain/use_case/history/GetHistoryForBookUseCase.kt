/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.use_case.history

import com.skald.core.log.logE
import com.skald.core.log.logI
import com.skald.domain.model.history.History
import com.skald.domain.repository.HistoryRepository
import javax.inject.Inject

private const val TAG = "GetHistoryForBook"

class GetHistoryForBookUseCase @Inject constructor(
    private val historyRepository: HistoryRepository
) {

    suspend operator fun invoke(bookId: Int): History? {
        logI(TAG, "Getting history for [$bookId].")

        return historyRepository.getHistoryForBook(bookId = bookId).fold(
            onSuccess = {
                logI(TAG, "Successfully got history for [$bookId].")
                it
            },
            onFailure = {
                logE(TAG, "Could not get history for [$bookId] with error: ${it.message}")
                null
            }
        )
    }
}