/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.parser.text

import com.skald.data.model.file.CachedFile
import com.skald.domain.model.reader.ReaderText

interface TextParser {
    suspend fun parse(cachedFile: CachedFile): List<ReaderText>
}