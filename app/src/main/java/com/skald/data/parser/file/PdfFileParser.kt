/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.parser.file

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.skald.R
import com.skald.core.log.logE
import com.skald.core.ui.UIText
import com.skald.data.model.file.CachedFile
import com.skald.domain.model.library.Book
import javax.inject.Inject

private const val TAG = "PdfFileParser"

class PdfFileParser @Inject constructor(
    private val application: Application
) : FileParser {

    override suspend fun parse(cachedFile: CachedFile): Book? {
        return try {
            PDFBoxResourceLoader.init(application)
            // use{} closes the document even if reading its metadata throws.
            val (title, author, description) = PDDocument.load(cachedFile.openInputStream()).use { document ->
                val info = document.documentInformation
                Triple(
                    // Some PDFs carry an empty Title; that must not become a blank book title.
                    info.title?.takeIf { it.isNotBlank() }
                        ?: cachedFile.name.substringBeforeLast(".").trim(),
                    info.author.run {
                        if (isNullOrBlank()) UIText.StringResource(R.string.unknown_author)
                        else UIText.StringValue(this)
                    },
                    info.subject
                )
            }

            Book(
                title = title,
                author = author,
                description = description,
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