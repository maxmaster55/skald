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
import com.skald.domain.analysis.ChapterDetector
import com.skald.data.model.file.CachedFile
import com.skald.data.parser.document.MarkdownParser
import com.skald.domain.model.reader.ReaderText
import javax.inject.Inject

private const val TAG = "TxtTextParser"

/** TXT files still stream by line count, while explicit chapter labels remain navigable. */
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
        var previousHeading: String? = null
        var linesSinceEmit = 0

        try {
            cachedFile.openInputStream()?.bufferedReader()?.use { reader ->
                for (line in reader.lineSequence()) {
                    if (line.isNotBlank()) {
                        when (line) {
                            "***", "---" -> readerText.add(ReaderText.Separator)

                            else -> {
                                val title = line.clearAllMarkdown().trim()
                                when {
                                    ChapterDetector.isExplicitChapterHeading(title) -> {
                                        // Several sites repeat the page title as the first line of
                                        // the body. It is one chapter label, not an empty chapter.
                                        if (!title.equals(previousHeading, ignoreCase = true)) {
                                            readerText.add(
                                                ReaderText.Chapter(title = title, nested = false)
                                            )
                                        }
                                        chapterAdded = true
                                        previousHeading = title
                                    }

                                    !chapterAdded && title.isNotBlank() -> {
                                        readerText.add(
                                            0, ReaderText.Chapter(
                                                title = title,
                                                nested = false
                                            )
                                        )
                                        chapterAdded = true
                                        previousHeading = null
                                    }

                                    else -> {
                                        readerText.add(
                                            ReaderText.Text(
                                                line = markdownParser.parse(line)
                                            )
                                        )
                                        previousHeading = null
                                    }
                                }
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
            logE(TAG, "Could not stream-parse text with message: ${e.message}.")
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun parse(cachedFile: CachedFile): List<ReaderText> {
        logI(TAG, "Started TXT parsing: ${cachedFile.name}.")

        return try {
            val readerText = mutableListOf<ReaderText>()
            var chapterAdded = false
            var previousHeading: String? = null

            withContext(Dispatchers.IO) {
                cachedFile.openInputStream()?.bufferedReader()?.use { reader ->
                    reader.forEachLine { line ->
                        if (line.isNotBlank()) {
                            when (line) {
                                "***", "---" -> readerText.add(
                                    ReaderText.Separator
                                )

                                else -> {
                                    val title = line.clearAllMarkdown().trim()
                                    when {
                                        ChapterDetector.isExplicitChapterHeading(title) -> {
                                            if (!title.equals(previousHeading, ignoreCase = true)) {
                                                readerText.add(
                                                    ReaderText.Chapter(title = title, nested = false)
                                                )
                                            }
                                            chapterAdded = true
                                            previousHeading = title
                                        }

                                        !chapterAdded && title.isNotBlank() -> {
                                            readerText.add(
                                                0, ReaderText.Chapter(
                                                    title = title,
                                                    nested = false
                                                )
                                            )
                                            chapterAdded = true
                                            previousHeading = null
                                        }

                                        else -> {
                                            readerText.add(
                                                ReaderText.Text(
                                                    line = markdownParser.parse(line)
                                                )
                                            )
                                            previousHeading = null
                                        }
                                    }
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
