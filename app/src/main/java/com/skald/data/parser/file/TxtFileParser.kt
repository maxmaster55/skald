/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.parser.file

import com.skald.R
import com.skald.core.log.logE
import com.skald.core.ui.UIText
import com.skald.data.model.file.CachedFile
import com.skald.domain.model.library.Book
import javax.inject.Inject

private const val TAG = "TxtFileParser"

class TxtFileParser @Inject constructor() : FileParser {

    override suspend fun parse(cachedFile: CachedFile): Book? {
        return try {
            val title = cachedFile.name.substringBeforeLast(".").trim()

            Book(
                title = title,
                author = UIText.StringResource(R.string.unknown_author),
                description = null,
                scrollIndex = 0,
                scrollOffset = 0,
                progress = 0f,
                filePath = cachedFile.path,
                lastOpened = null,
                categories = emptyList(),
                coverImage = null
            )
        } catch (e: Exception) {
            logE(TAG, "Could not parse file with message: ${e.message}.")
            null
        }
    }
}