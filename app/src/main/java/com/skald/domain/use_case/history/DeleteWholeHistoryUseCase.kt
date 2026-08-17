/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.use_case.history

import com.skald.core.log.logE
import com.skald.core.log.logI
import com.skald.domain.repository.HistoryRepository
import javax.inject.Inject

private const val TAG = "DeleteWholeHistory"

class DeleteWholeHistoryUseCase @Inject constructor(
    private val historyRepository: HistoryRepository
) {

    suspend operator fun invoke() {
        logI(TAG, "Deleting whole history.")

        return historyRepository.deleteWholeHistory().fold(
            onSuccess = {
                logI(TAG, "Successfully deleted whole history.")
            },
            onFailure = {
                logE(TAG, "Could not delete whole history with error: ${it.message}")
            }
        )
    }
}