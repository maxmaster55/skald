/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.parser.text

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import com.skald.core.helpers.clearAllMarkdown
import com.skald.core.log.logE
import com.skald.core.log.logI
import com.skald.data.model.file.CachedFile
import com.skald.data.parser.document.MarkdownParser
import com.skald.domain.model.reader.ReaderText
import javax.inject.Inject

private const val TAG = "TxtTextParser"

/** TXT novels are a single chapter, so we chunk by line count instead. */
private const val CHUNK_LINES = 200

class TxtTextParser @Inject constructor(
    private val markdownParser: MarkdownParser
) : TextParser {

    /**
     * TXT files carry no chapter boundaries in this app's model (the whole
     * file is one chapter), so incremental progress is chunked by line count
     * instead — enough to get the reader on screen without waiting for a
     * huge file to be fully read and markdown-parsed line by line.
     */
    override fun parseStream(cachedFile: CachedFile): Flow<List<ReaderText>> = flow {
        logI(TAG, "Started streaming TXT parsing: ${cachedFile.name}.")

        val readerText = mutableListOf<ReaderText>()
        var chapterAdded = false
        var linesSinceEmit = 0

        try {
            cachedFile.openInputStream()?.bufferedReader()?.use { reader ->
                for (line in reader.lineSequence()) {
                    if (line.isNotBlank()) {
                        when (line) {
                            "***", "---" -> readerText.add(ReaderText.Separator)

                            else -> {
                                if (!chapterAdded && line.clearAllMarkdown().isNotBlank()) {
                                    readerText.add(
                                        0, ReaderText.Chapter(
                                            title = line.clearAllMarkdown(),
                                            nested = false
                                        )
                                    )
                                    chapterAdded = true
                                } else readerText.add(
                                    ReaderText.Text(
                                        line = markdownParser.parse(line)
                                    )
                                )
                            }
                        }

                        if (++linesSinceEmit >= CHUNK_LINES) {
                            linesSinceEmit = 0
                            emit(readerText.toList())
                        }
                    }
                }
            }

            emit(readerText.toList())
            logI(TAG, "Successfully finished streaming TXT parsing.")
        } catch (e: Exception) {
            // Leaving the reader cancels this flow; that is not a parse error.
            if (e is kotlinx.coroutines.CancellationException) throw e
            logE(TAG, "Could not stream-parse text with message: ${e.message}.")
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun parse(cachedFile: CachedFile): List<ReaderText> {
        logI(TAG, "Started TXT parsing: ${cachedFile.name}.")

        return try {
            val readerText = mutableListOf<ReaderText>()
            var chapterAdded = false

            withContext(Dispatchers.IO) {
                cachedFile.openInputStream()?.bufferedReader()?.use { reader ->
                    reader.forEachLine { line ->
                        if (line.isNotBlank()) {
                            when (line) {
                                "***", "---" -> readerText.add(
                                    ReaderText.Separator
                                )

                                else -> {
                                    if (!chapterAdded && line.clearAllMarkdown().isNotBlank()) {
                                        readerText.add(
                                            0, ReaderText.Chapter(
                                                title = line.clearAllMarkdown(),
                                                nested = false
                                            )
                                        )
                                        chapterAdded = true
                                    } else readerText.add(
                                        ReaderText.Text(
                                            line = markdownParser.parse(line)
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            yield()

            if (
                readerText.filterIsInstance<ReaderText.Text>().isEmpty() ||
                readerText.filterIsInstance<ReaderText.Chapter>().isEmpty()
            ) {
                logE(TAG, "Could not extract text from TXT.")
                return emptyList()
            }

            logI(TAG, "Successfully finished TXT parsing.")
            readerText
        } catch (e: Exception) {
            logE(TAG, "Could not parse text with message: ${e.message}.")
            emptyList()
        }
    }
}
