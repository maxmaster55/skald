/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.parser.text

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.yield
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import com.skald.core.log.logE
import com.skald.core.log.logI
import com.skald.data.model.file.CachedFile
import com.skald.data.parser.document.DocumentParser
import com.skald.domain.model.reader.ReaderText
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

private const val TAG = "XmlTextParser"

class XmlTextParser @Inject constructor(
    private val documentParser: DocumentParser
) : TextParser {

    override suspend fun parse(cachedFile: CachedFile): List<ReaderText> {
        logI(TAG, "Started XML parsing: ${cachedFile.name}.")

        return try {
            val readerText = cachedFile.openInputStream()?.use { stream ->
                documentParser.parseDocument(Jsoup.parse(stream, null, "", Parser.xmlParser()))
            }

            yield()

            if (
                readerText.isNullOrEmpty() ||
                readerText.filterIsInstance<ReaderText.Text>().isEmpty() ||
                readerText.filterIsInstance<ReaderText.Chapter>().isEmpty()
            ) {
                logE(TAG, "Could not extract text from XML.")
                return emptyList()
            }

            logI(TAG, "Successfully finished XML parsing.")
            readerText
        } catch (e: Exception) {
            logE(TAG, "Could not parse text with message: ${e.message}.")
            emptyList()
        }
    }

    /**
     * FB2 novels can be whole-library big; same strategy as HTML — DOM once,
     * then batch the expensive per-line work out to the reader as it happens.
     */
    override fun parseStream(cachedFile: CachedFile): Flow<List<ReaderText>> = flow {
        logI(TAG, "Started streaming XML parsing: ${cachedFile.name}.")

        try {
            val document = cachedFile.openInputStream()?.use { stream ->
                Jsoup.parse(stream, null, "", Parser.xmlParser())
            }

            if (document == null) {
                logE(TAG, "Could not open XML stream.")
                return@flow
            }

            documentParser.parseDocumentStream(document).collect { emit(it) }
            logI(TAG, "Successfully finished streaming XML parsing.")
        } catch (cancelled: CancellationException) {
            // Navigating away cancels the reader's scope; that must reach the
            // collector as cancellation, not as a quietly-completed parse.
            throw cancelled
        } catch (e: Exception) {
            logE(TAG, "Could not stream-parse text with message: ${e.message}.")
        }
    }
}