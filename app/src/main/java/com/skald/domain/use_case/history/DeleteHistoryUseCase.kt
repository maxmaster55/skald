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

private const val TAG = "DeleteHistory"

class DeleteHistoryUseCase @Inject constructor(
    private val historyRepository: HistoryRepository
) {

    suspend operator fun invoke(history: History) {
        logI(TAG, "Deleting history [${history.id}].")

        return historyRepository.deleteHistory(history).fold(
            onSuccess = {
                logI(TAG, "Successfully deleted history [${history.id}].")
            },
            onFailure = {
                logE(TAG, "Could not delete history [${history.id}] with error: ${it.message}")
            }
        )
    }
}