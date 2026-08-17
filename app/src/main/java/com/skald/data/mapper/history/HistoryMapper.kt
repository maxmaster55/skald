/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.mapper.history

import com.skald.data.local.dto.HistoryEntity
import com.skald.data.local.dto.HistoryWithBook
import com.skald.domain.model.history.History

interface HistoryMapper {
    suspend fun toHistoryEntity(history: History): HistoryEntity
    suspend fun toHistory(historyWithBook: HistoryWithBook): History
}