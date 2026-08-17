/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.parser.cover

import com.skald.core.CoverImage
import com.skald.data.model.file.CachedFile

interface CoverParser {
    suspend fun parse(cachedFile: CachedFile): CoverImage?
}