/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.parser.document

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.yield
import org.jsoup.nodes.Document
import com.skald.core.helpers.clearAllMarkdown
import com.skald.core.helpers.clearMarkdown
import com.skald.core.helpers.containsVisibleText
import com.skald.core.log.logI
import com.skald.domain.model.reader.ReaderText
import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.inject.Inject

private const val TAG = "DocumentParser"

/** Lines of prepared text processed per emission in [DocumentParser.parseDocumentStream]. */
/**
 * Lines in the first streamed batch. Small enough to fill a screen and draw,
 * so time-to-first-text does not scale with chapter length.
 */
private const val FIRST_BATCH_LINES = 48

private const val DEFAULT_BATCH_LINES = 400

class DocumentParser @Inject constructor(
    private val markdownParser: MarkdownParser
) {

    // Compiled once instead of per line/element: the line-level chain below
    // runs for every paragraph of every chapter, so per-call Regex
    // construction dominated parse CPU.
    private val newlineRunRegex = Regex("\\n+")
    private val boldItalicRegex = Regex("""\*\*\*\s*(.*?)\s*\*\*\*""")
    private val boldRegex = Regex("""\*\*\s*(.*?)\s*\*\*""")
    private val italicRegex = Regex("""_\s*(.*?)\s*_""")
    private val imageRegex = Regex("""\[\[(.*?)\|(.*?)]]""")

    /**
     * Parses document to get it's text.
     * Fixes issues such as manual line breaking in <p>.
     * Applies Markdown to the text: Bold(**), Italic(_), Section separator(---), and Links(a > href).
     *
     * @return Parsed text line by line with Markdown(all lines are not blank).
     */
    suspend fun parseDocument(
        document: Document,
        zipFile: ZipFile? = null,
        imageEntries: List<ZipEntry>? = null,
        includeChapter: Boolean = true
    ): List<ReaderText> {
        yield()

        val imagesByName = imagesByName(imageEntries)
        val lines = prepareLines(document, imagesByName)
        val state = ParseState()
        consumeLines(lines, 0, lines.size, state, imagesByName, zipFile, includeChapter)

        yield()

        return finalize(state.readerText, includeChapter)
    }

    /**
     * Streaming variant of [parseDocument]: the DOM is prepared once up front
     * (cheap), then the expensive per-line markdown work runs in batches and
     * every finished batch is emitted as a growing prefix of the final list.
     * Each emission is a valid prefix — entries are only ever appended, and
     * the one special case (the chapter title inserted at index 0) can only
     * happen before any Text exists, i.e. within the first batch.
     */
    fun parseDocumentStream(
        document: Document,
        zipFile: ZipFile? = null,
        imageEntries: List<ZipEntry>? = null,
        includeChapter: Boolean = true,
        batchSize: Int = DEFAULT_BATCH_LINES
    ): Flow<List<ReaderText>> = flow {
        val imagesByName = imagesByName(imageEntries)
        val lines = prepareLines(document, imagesByName)
        val state = ParseState()

        var start = 0
        var emitted = false
        // Ramped batches rather than a flat size: the first screenful of a
        // chapter should appear almost immediately, and waiting for a full
        // 400-line batch before drawing anything is what made opening a
        // chapter feel slow. Later batches grow toward [batchSize] so the
        // rest streams in a few large steps instead of many small reflows.
        var step = FIRST_BATCH_LINES
        while (start < lines.size) {
            currentCoroutineContext().ensureActive()
            val end = minOf(start + minOf(step, batchSize), lines.size)
            step *= 2
            consumeLines(lines, start, end, state, imagesByName, zipFile, includeChapter)
            start = end
            // Nothing goes out until the chapter title has landed. It is
            // inserted at index 0, and a document that opens with images,
            // captions or a rule can fill whole batches before the first prose
            // line arrives — emitting those would shift every index when the
            // title finally lands, breaking the prefix promise above.
            if (state.readerText.isNotEmpty() && (!includeChapter || state.chapterAdded)) {
                emit(state.readerText.toList())
                emitted = true
            }
        }

        // A document with no chapter-worthy line never satisfies the guard
        // above, so its content still has to go out once at the end.
        if (!emitted && state.readerText.isNotEmpty()) {
            emit(state.readerText.toList())
        }

        if (state.readerText.isNotEmpty()) {
            logI(TAG, "Streaming document parse produced ${state.readerText.size} entries.")
        }
    }

    /** Mutable accumulation shared across batches of a streaming parse. */
    private class ParseState {
        val readerText = mutableListOf<ReaderText>()
        var chapterAdded = false
    }

    private fun imagesByName(imageEntries: List<ZipEntry>?) =
        imageEntries?.associateBy { image ->
            image.name.substringAfterLast(File.separator).lowercase()
        }

    /** DOM transforms (line-break fixups, markdown markers, link/image syntax). */
    private suspend fun prepareLines(
        document: Document,
        imagesByName: Map<String, ZipEntry>?
    ): List<String> = document.selectFirst("body")
        .run { this ?: document.body() }
        .apply {
            // Remove manual line breaks from all <p>, <a>
            select("p").forEach { element ->
                yield()
                element.html(element.html().replace(newlineRunRegex, " "))
                element.append("\n")
            }
            select("a").forEach { element ->
                yield()
                element.html(element.html().replace(newlineRunRegex, ""))
            }

            // Remove <head>'s title
            select("title").remove()

            // Markdown
            select("hr").append("\n---\n")
            select("b").append("**").prepend("**")
            select("h1").append("**").prepend("**")
            select("h2").append("**").prepend("**")
            select("h3").append("**").prepend("**")
            select("strong").append("**").prepend("**")
            select("em").append("_").prepend("_")

            // A heading is its own line. Only <p> got a line break above, so
            // `<h2>Chapter 2</h2><p>Mr. Bennet…` with no whitespace between
            // the tags (common in generated EPUBs) came out as one line:
            // either a paragraph starting "Chapter 2Mr. Bennet" or, as the
            // document's first line, a whole paragraph swallowed into the
            // chapter title. Added after the ** markers so they stay inside.
            select("h1, h2, h3, h4, h5, h6").forEach { element ->
                element.prepend("\n")
                element.append("\n")
            }
            select("a").forEach { element ->
                var link = element.attr("href")
                if (!link.startsWith("http") || element.wholeText().isBlank()) return@forEach

                if (link.startsWith("http://")) {
                    link = link.replaceFirst("http://", "https://")
                }

                element.prepend("[")
                element.append("]($link)")
            }

            // Image (<img>)
            select("img").forEach { element ->
                val src = element.attr("src")
                    .trim()
                    .substringAfterLast(File.separator)
                    .lowercase()
                    .let { src -> URLDecoder.decode(src, StandardCharsets.UTF_8.name()) }
                    .takeIf {
                        it.containsVisibleText() && imagesByName?.containsKey(it) == true
                    } ?: return@forEach

                val alt = element.attr("alt").trim().takeIf {
                    it.clearMarkdown().containsVisibleText()
                } ?: "Image"

                element.append("\n[[$src|$alt]]\n")
            }

            // Image (<image>)
            select("image").forEach { element ->
                val src = element.attr("xlink:href")
                    .trim()
                    .substringAfterLast(File.separator)
                    .lowercase()
                    .let { src -> URLDecoder.decode(src, StandardCharsets.UTF_8.name()) }
                    .takeIf {
                        it.containsVisibleText() && imagesByName?.containsKey(it) == true
                    } ?: return@forEach

                val alt = "Image"

                element.append("\n[[$src|$alt]]\n")
            }
        }.wholeText().lines()

    /**
     * Runs [parseDocument]'s per-line rules over [lines][from, until) and
     * appends results into [state]. Identical semantics per line whether it
     * is called once for everything or once per batch.
     */
    private suspend fun consumeLines(
        lines: List<String>,
        from: Int,
        until: Int,
        state: ParseState,
        imagesByName: Map<String, ZipEntry>?,
        zipFile: ZipFile?,
        includeChapter: Boolean
    ) {
        for (index in from until until) {
            val line = lines[index]
            yield()

            val formattedLine = line.replace(
                boldItalicRegex, "_**$1**_"
            ).replace(
                boldRegex, "**$1**"
            ).replace(
                italicRegex, "_$1_"
            ).trim()

            if (!line.containsVisibleText()) continue

            when {
                imageRegex.matches(line) -> {
                    val trimmedLine = line.removeSurrounding("[[", "]]")
                    val src = trimmedLine.substringBefore("|")
                    val alt = "_${trimmedLine.substringAfter("|")}_"

                    val imageEntry = imagesByName?.get(src)
                    val image = try {
                        imageEntry?.let { zipFile?.getImage(it)?.asImageBitmap() }
                    } catch (e: Exception) {
                        e.printStackTrace()
                        null
                    }

                    if (image != null) {
                        image.prepareToDraw()
                        state.readerText.add( // Adding image
                            ReaderText.Image(
                                imageBitmap = image
                            )
                        )
                        state.readerText.add( // Alternative text (caption) for image
                            ReaderText.Text(
                                markdownParser.parse(alt)
                            )
                        )
                    }
                }

                line == "---" || line == "***" -> state.readerText.add(ReaderText.Separator)

                else -> {
                    if (
                        !state.chapterAdded &&
                        formattedLine.clearAllMarkdown().containsVisibleText() &&
                        includeChapter
                    ) {
                        state.readerText.add(
                            0, ReaderText.Chapter(
                                title = formattedLine.clearAllMarkdown(),
                                nested = false
                            )
                        )
                        state.chapterAdded = true
                    } else if (
                        formattedLine.clearMarkdown().containsVisibleText()
                    ) {
                        state.readerText.add(
                            ReaderText.Text(
                                line = markdownParser.parse(formattedLine)
                            )
                        )
                    }
                }
            }
        }
    }

    /** [parseDocument]'s original end-of-parse validation. */
    private fun finalize(
        readerText: List<ReaderText>,
        includeChapter: Boolean
    ): List<ReaderText> {
        if (
            readerText.filterIsInstance<ReaderText.Text>().isEmpty() ||
            (includeChapter && readerText.filterIsInstance<ReaderText.Chapter>().isEmpty())
        ) {
            return emptyList()
        }
        return readerText
    }

    /**
     * Getting bitmap from [ZipFile] with compression
     * that depends on the [imageEntry] size.
     */
    private fun ZipFile.getImage(imageEntry: ZipEntry): Bitmap? {
        // Covers are frequently several megapixels; decoding them at native
        // resolution stalled parsing for hundreds of milliseconds per image.
        // Cap the longest side — the reader scales images down anyway, so
        // anything above this is invisible on-device.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        getInputStream(imageEntry).use { inputStream ->
            BitmapFactory.decodeStream(inputStream, null, bounds)
        }
        var sampleSize = 1
        if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > MAX_IMAGE_SIDE) {
                sampleSize *= 2
            }
        }

        return getInputStream(imageEntry).use { inputStream ->
            BitmapFactory.decodeStream(
                inputStream,
                null,
                BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.RGB_565
                    inSampleSize = sampleSize
                }
            )
        }
    }

    private companion object {
        const val MAX_IMAGE_SIDE = 2048
    }
}