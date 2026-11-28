/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.parser.text

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.yield
import com.skald.core.helpers.clearAllMarkdown
import com.skald.core.log.logE
import com.skald.core.log.logI
import com.skald.data.model.file.CachedFile
import com.skald.data.parser.document.MarkdownParser
import com.skald.domain.model.reader.ReaderText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

private const val TAG = "PdfTextParser"

/** Pages extracted per emission; small enough for a quick first paint. */
private const val STREAM_BATCH_PAGES = 8

/** The very first emission uses fewer pages so the reader paints almost immediately. */
private const val STREAM_FIRST_BATCH_PAGES = 2

class PdfTextParser @Inject constructor(
    private val markdownParser: MarkdownParser,
    private val application: Application
) : TextParser {

    override suspend fun parse(cachedFile: CachedFile): List<ReaderText> {
        logI(TAG, "Started PDF parsing: ${cachedFile.name}.")

        return try {
            yield()

            PDFBoxResourceLoader.init(application)

            yield()

            val oldText: String

            val pdfStripper = PDFTextStripper()
            pdfStripper.paragraphStart = "</br>"

            PDDocument.load(cachedFile.openInputStream()).use {
                oldText = pdfStripper.getText(it)
                    .replace("\r", "")
            }

            yield()

            val readerText = mutableListOf<ReaderText>()
            val text = oldText.filterIndexed { index, c ->
                yield()

                if (c == ' ') {
                    oldText[index - 1] != ' '
                } else {
                    true
                }
            }

            yield()

            val unformattedLines = text.split("${pdfStripper.paragraphStart}|\\n".toRegex())
                .filter { it.isNotBlank() }

            yield()

            val lines = mutableListOf<String>()
            unformattedLines.forEachIndexed { index, string ->
                try {
                    yield()

                    val line = string.trim()

                    if (index == 0) {
                        lines.add(line)
                        return@forEachIndexed
                    }

                    if (line.all { it.isDigit() }) {
                        return@forEachIndexed
                    }

                    if (line.first().isLowerCase()) {
                        val currentLine = lines[lines.lastIndex]

                        if (currentLine.last() == '-') {
                            if (currentLine[currentLine.lastIndex - 1].isLowerCase()) {
                                lines[lines.lastIndex] = currentLine.dropLast(1) + line
                                return@forEachIndexed
                            }
                        }

                        lines[lines.lastIndex] += " $line"
                        return@forEachIndexed
                    }

                    if (line.first().isUpperCase() || line.first().isDigit()) {
                        lines.add(line)
                        return@forEachIndexed
                    }

                    if (line.first().isLetter()) {
                        lines[lines.lastIndex] += " $line"
                        return@forEachIndexed
                    }

                    // Starts with a quote, dash, parenthesis etc. Dropping it
                    // lost whole lines of dialogue, so it opens a new paragraph.
                    lines.add(line)
                } catch (e: Exception) {
                    e.printStackTrace()
                    return@forEachIndexed
                }
            }

            yield()

            var chapterAdded = false
            lines.forEach { line ->
                yield()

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

            yield()

            if (
                readerText.filterIsInstance<ReaderText.Text>().isEmpty() ||
                readerText.filterIsInstance<ReaderText.Chapter>().isEmpty()
            ) {
                logE(TAG, "Could not extract text from PDF.")
                return emptyList()
            }

            logI(TAG, "Successfully finished PDF parsing.")
            readerText
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            logE(TAG, "Could not parse text with message: ${e.message}.")
            emptyList()
        }
    }

    /**
     * Streams the PDF page-batch by page-batch instead of extracting the whole
     * document before the first frame. The default interface implementation
     * would run [parse] to completion and only then emit — for a large novel
     * that left the reader on its loading screen for minutes.
     *
     * The paragraph-assembly heuristics are the same as in [parse] (page
     * numbers dropped, hyphenated and lowercase continuation lines joined),
     * but the line list survives across batches so a paragraph split by a
     * page boundary still stitches together. The final line of a batch is
     * withheld until the next one confirms it is finished.
     */
    override fun parseStream(cachedFile: CachedFile): Flow<List<ReaderText>> = flow {
        logI(TAG, "Started streamed PDF parsing: ${cachedFile.name}.")

        try {
            PDFBoxResourceLoader.init(application)
            currentCoroutineContext().ensureActive()

            val stripper = PDFTextStripper()
            stripper.paragraphStart = "</br>"

            // Paragraphs confirmed complete; the last entry may still grow.
            val lines = mutableListOf<String>()
            val readerText = mutableListOf<ReaderText>()
            var chapterAdded = false
            var emitted = 0

            fun collapseSpaces(raw: String): String = raw.replace(Regex(" {2,}"), " ")

            /** Apply [parse]'s per-line rules to the next chunk of raw text. */
            fun assemble(raw: String) {
                collapseSpaces(raw).split("${stripper.paragraphStart}|\\n".toRegex())
                    .filter { it.isNotBlank() }
                    .forEachIndexed { _, string ->
                        val line = string.trim()
                        when {
                            line.all { it.isDigit() } -> Unit
                            lines.isEmpty() -> lines.add(line)
                            line.first().isLowerCase() -> {
                                val currentLine = lines[lines.lastIndex]
                                if (currentLine.last() == '-' &&
                                    currentLine[currentLine.lastIndex - 1].isLowerCase()
                                ) {
                                    lines[lines.lastIndex] = currentLine.dropLast(1) + line
                                } else {
                                    lines[lines.lastIndex] += " $line"
                                }
                            }
                            line.first().isUpperCase() || line.first().isDigit() ->
                                lines.add(line)
                            line.first().isLetter() ->
                                lines[lines.lastIndex] += " $line"
                            // Starts with a quote, dash, parenthesis etc.: a new
                            // paragraph, not a line to drop (same as in parse).
                            else -> lines.add(line)
                        }
                    }
            }

            /** Turn sealed paragraphs into ReaderText entries. */
            fun drain(sealedCount: Int) {
                for (i in readerText.size..sealedCount - 1) {
                    val line = lines[i]
                    when {
                        !chapterAdded && line.clearAllMarkdown().isNotBlank() -> {
                            readerText.add(
                                0, ReaderText.Chapter(
                                    title = line.clearAllMarkdown(),
                                    nested = false
                                )
                            )
                            chapterAdded = true
                        }
                        else -> readerText.add(
                            ReaderText.Text(line = markdownParser.parse(line))
                        )
                    }
                }
            }

            PDDocument.load(cachedFile.openInputStream()).use { document ->
                val totalPages = document.numberOfPages
                var page = 1
                var batchPages = STREAM_FIRST_BATCH_PAGES
                while (page <= totalPages) {
                    currentCoroutineContext().ensureActive()

                    stripper.setStartPage(page)
                    stripper.setEndPage(minOf(page + batchPages - 1, totalPages))
                    assemble(stripper.getText(document).replace("\r", ""))
                    page += batchPages
                    // After the fast first paint, larger batches amortise the
                    // per-emission list copy and UI diff.
                    batchPages = STREAM_BATCH_PAGES

                    // Everything except the possibly-still-growing last line
                    // is sealed once the next batch has had its say.
                    if (lines.isNotEmpty()) {
                        val sealed = lines.size - 1
                        if (sealed > 0) {
                            drain(sealed)
                        }
                    }
                    if (readerText.size > emitted) {
                        emitted = readerText.size
                        emit(readerText.toList())
                    }
                }
            }

            // Final batch: seal the trailing paragraph too.
            if (lines.isNotEmpty()) drain(lines.size)

            if (
                readerText.filterIsInstance<ReaderText.Text>().isEmpty() ||
                readerText.filterIsInstance<ReaderText.Chapter>().isEmpty()
            ) {
                logE(TAG, "Could not extract text from PDF (stream).")
                return@flow
            }

            if (readerText.size > emitted) {
                emit(readerText.toList())
            }
            logI(TAG, "Successfully finished streamed PDF parsing.")
        } catch (cancelled: CancellationException) {
            // Navigating away cancels the reader's scope; that must reach the
            // collector as cancellation, not as a quietly-completed parse.
            throw cancelled
        } catch (e: Exception) {
            logE(TAG, "Could not stream-parse text with message: ${e.message}.")
        }
    }
}