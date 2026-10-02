/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:OptIn(ExperimentalCoroutinesApi::class)

package com.skald.data.parser.text

import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import com.skald.core.data.ExtensionsData
import com.skald.core.helpers.addAll
import com.skald.core.helpers.containsVisibleText
import com.skald.core.log.logE
import com.skald.core.log.logI
import com.skald.core.log.logW
import com.skald.data.model.file.CachedFile
import com.skald.data.parser.document.DocumentParser
import com.skald.domain.model.reader.ReaderText
import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.inject.Inject

private const val TAG = "EpubTextParser"
private typealias Source = String

private val dispatcher = Dispatchers.IO.limitedParallelism(3)

class EpubTextParser @Inject constructor(
    private val documentParser: DocumentParser
) : TextParser {

    /**
     * Same as [parse], but emits a growing prefix of the book's text as
     * chapters finish parsing instead of waiting for all of them. Chapters
     * are still parsed with the same bounded parallelism as before; they are
     * simply awaited and appended in original book order so every emission
     * is a valid, stable prefix of the final list (safe for index-based
     * scrolling/restore).
     */
    override fun parseStream(cachedFile: CachedFile): Flow<List<ReaderText>> = flow {
        logI(TAG, "Started streaming EPUB parsing: ${cachedFile.name}.")

        val rawFile = cachedFile.rawFile
        if (rawFile == null || !rawFile.exists() || !rawFile.canRead()) return@flow

        try {
            yield()

            ZipFile(rawFile).use { zip ->
                val tocEntry = zip.entries().toList().find { entry ->
                    entry.name.endsWith(".ncx", ignoreCase = true)
                }
                val opfEntry = zip.entries().toList().find { entry ->
                    entry.name.endsWith(".opf", ignoreCase = true)
                }

                val chapterEntries = zip.getChapterEntries(opfEntry)
                val imageEntries = zip.entries().toList().filter {
                    ExtensionsData.imageExtensions.any { format ->
                        it.name.endsWith(format, ignoreCase = true)
                    }
                }
                val chapterTitleEntries = zip.getChapterTitleMapFromToc(tocEntry)

                val readerText = mutableListOf<ReaderText>()

                // Launch parsing for every chapter up-front (bounded parallelism),
                // then await/append them strictly in book order so each emission
                // is a valid growing prefix, never reordered.
                coroutineScope {
                    val deferredChapters = chapterEntries.mapIndexed { index, entry ->
                        async(dispatcher) {
                            yield()
                            // A broken chapter must only lose itself: an exception
                            // escaping an async child would cancel the whole
                            // coroutineScope and silently end the book early.
                            try {
                                val queue = ConcurrentLinkedQueue<Pair<Int, List<ReaderText>>>()
                                queue.parseZipEntry(
                                    zip = zip,
                                    index = index,
                                    entry = entry,
                                    imageEntries = imageEntries,
                                    chapterTitleMap = chapterTitleEntries
                                )
                                queue.toList().firstOrNull()?.second.orEmpty()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                logW(TAG, "Skipping chapter [${entry.name}]: ${e.message}.")
                                emptyList()
                            }
                        }
                    }

                    // Each emission copies the whole accumulated prefix, so
                    // emitting after EVERY chapter costs O(n^2) over the load
                    // and makes the UI re-diff the full list each time. The
                    // FIRST non-empty chapter always flushes immediately (the
                    // reader needs one chunk to paint / restore against);
                    // afterwards the prefix is flushed every five chapters,
                    // with a final guaranteed flush so nothing is lost.
                    var chaptersSinceEmission = 0
                    var emittedAny = false
                    for (deferred in deferredChapters) {
                        val chapterText = deferred.await()
                        if (chapterText.isEmpty()) continue
                        readerText.addAll(chapterText)
                        chaptersSinceEmission++
                        if (!emittedAny || chaptersSinceEmission >= 5) {
                            emit(readerText.toList())
                            emittedAny = true
                            chaptersSinceEmission = 0
                        }
                    }
                    if (chaptersSinceEmission > 0 || !emittedAny) {
                        emit(readerText.toList())
                    }
                }
            }

            logI(TAG, "Successfully finished streaming EPUB parsing.")
        } catch (e: CancellationException) {
            // Must reach the collector as cancellation, not a finished parse.
            throw e
        } catch (e: Exception) {
            logE(TAG, "Could not stream-parse text with message: ${e.message}.")
        }
    }

    override suspend fun parse(cachedFile: CachedFile): List<ReaderText> {
        logI(TAG, "Started EPUB parsing: ${cachedFile.name}.")

        return try {
            yield()
            var readerText = listOf<ReaderText>()

            val rawFile = cachedFile.rawFile
            if (rawFile == null || !rawFile.exists() || !rawFile.canRead()) return emptyList()

            withContext(Dispatchers.IO) {
                ZipFile(rawFile).use { zip ->
                    val tocEntry = zip.entries().toList().find { entry ->
                        entry.name.endsWith(".ncx", ignoreCase = true)
                    }
                    val opfEntry = zip.entries().toList().find { entry ->
                        entry.name.endsWith(".opf", ignoreCase = true)
                    }

                    val chapterEntries = zip.getChapterEntries(opfEntry)
                    val imageEntries = zip.entries().toList().filter {
                        ExtensionsData.imageExtensions.any { format ->
                            it.name.endsWith(format, ignoreCase = true)
                        }
                    }
                    val chapterTitleEntries = zip.getChapterTitleMapFromToc(tocEntry)

                    logI(TAG, "TOC Entry: ${tocEntry?.name ?: "no toc.ncx"}")
                    logI(TAG, "OPF Entry: ${opfEntry?.name ?: "no .opf entry"}")
                    logI(TAG, "Chapter entries, size: ${chapterEntries.size}")
                    logI(TAG, "Title entries, size: ${chapterTitleEntries?.size}")

                    readerText = zip.parseEpub(
                        chapterEntries = chapterEntries,
                        imageEntries = imageEntries,
                        chapterTitleEntries = chapterTitleEntries
                    )
                }
            }

            yield()

            // Prose is the requirement; chapter markers are not. An EPUB with
            // no usable .ncx — or one whose spine entries carry no recognised
            // titles — still yields a perfectly readable novel, and
            // ChapterDetectionStage exists precisely to find chapters in text
            // that arrived without them. Demanding a Chapter here threw the
            // whole book away: parseStream() has never had this guard, so such
            // a file opened fine in the reader while analysis reported "no text
            // could be extracted" and retried forever.
            if (readerText.filterIsInstance<ReaderText.Text>().isEmpty()) {
                logE(TAG, "Could not extract text from EPUB.")
                return emptyList()
            }
            if (readerText.filterIsInstance<ReaderText.Chapter>().isEmpty()) {
                logI(TAG, "EPUB has no chapter markers; detection will infer them.")
            }

            logI(TAG, "Successfully finished EPUB parsing.")
            readerText
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logE(TAG, "Could not parse text with message: ${e.message}.")
            emptyList()
        }
    }

    /**
     * Parses text and chapters from EPUB.
     * Uses toc.ncx(if present) to retrieve titles, otherwise uses first line as title.
     *
     * @param chapterTitleEntries Titles extracted from toc.ncx.
     * @param chapterEntries [ZipEntry]s to parse.
     *
     * @return Null if could not parse.
     */
    private suspend fun ZipFile.parseEpub(
        chapterEntries: List<ZipEntry>,
        imageEntries: List<ZipEntry>,
        chapterTitleEntries: Map<Source, ReaderText.Chapter>?
    ): List<ReaderText> {

        val readerText = mutableListOf<ReaderText>()
        withContext(Dispatchers.IO) {
            val unformattedText = ConcurrentLinkedQueue<Pair<Int, List<ReaderText>>>()

            // Asynchronously getting all chapters with text
            chapterEntries.mapIndexed { index, entry ->
                async(dispatcher) {
                    yield()

                    // Same as in parseStream: one bad chapter must not cancel the rest.
                    try {
                        unformattedText.parseZipEntry(
                            zip = this@parseEpub,
                            index = index,
                            entry = entry,
                            imageEntries = imageEntries,
                            chapterTitleMap = chapterTitleEntries
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logW(TAG, "Skipping chapter [${entry.name}]: ${e.message}.")
                    }

                    yield()
                }
            }.awaitAll()

            // Sorting chapters in correct order
            readerText.addAll {
                unformattedText.toList()
                    .sortedBy { (index, _) -> index }
                    .map { it.second }
                    .flatten()
            }
        }

        return readerText
    }

    /**
     * Parses [entry] to get it's text and chapter.
     * Adds parsed entry in [ConcurrentLinkedQueue].
     *
     * @param zip [ZipFile] of the [entry].
     * @param index Index of the [entry].
     * @param entry [ZipEntry].
     * @param chapterTitleMap Titles from [getChapterTitleMapFromToc].
     */
    private suspend fun ConcurrentLinkedQueue<Pair<Int, List<ReaderText>>>.parseZipEntry(
        zip: ZipFile,
        index: Int,
        entry: ZipEntry,
        imageEntries: List<ZipEntry>,
        chapterTitleMap: Map<Source, ReaderText.Chapter>?
    ) {
        // Getting all text
        val content = withContext(Dispatchers.IO) {
            zip.getInputStream(entry)
        }.bufferedReader().use { it.readText() }
        var readerText = documentParser.parseDocument(
            document = Jsoup.parse(content, Parser.htmlParser()),
            zipFile = zip,
            imageEntries = imageEntries,
            includeChapter = false
        ).toMutableList()

        // Adding chapter title from TOC if found
        getChapterTitleFromToc(
            chapterSource = entry.name,
            chapterTitleMap = chapterTitleMap
        ).apply {
            val chapter = this ?: run {
                val firstVisibleText = readerText.firstOrNull { line ->
                    line is ReaderText.Text && line.line.text.containsVisibleText()
                } as? ReaderText.Text ?: return

                return@run ReaderText.Chapter(
                    title = firstVisibleText.line.text,
                    nested = false
                )
            }

            readerText = readerText.dropWhile { line ->
                (line is ReaderText.Text && line.line.text.lowercase() == chapter.title.lowercase())
            }.toMutableList()

            readerText.add(
                0,
                chapter
            )
        }

        if (
            readerText.filterIsInstance<ReaderText.Text>().isEmpty() ||
            readerText.filterIsInstance<ReaderText.Chapter>().isEmpty()
        ) {
            logW(TAG, "Could not extract text from [${entry.name}].")
            return
        }

        add(index to readerText)
    }

    /**
     * Getting all titles from [tocEntry].
     *
     * @return null if [tocEntry] is null.
     */
    private suspend fun ZipFile.getChapterTitleMapFromToc(
        tocEntry: ZipEntry?
    ): Map<Source, ReaderText.Chapter>? {
        val tocContent = tocEntry?.let {
            withContext(Dispatchers.IO) {
                getInputStream(it)
            }.bufferedReader().use { it.readText() }
        }
        val tocDocument = tocContent?.let { Jsoup.parse(it) }

        if (tocDocument == null) return null
        val titleMap = mutableMapOf<Source, ReaderText.Chapter>()

        tocDocument.select("navPoint").forEach { navPoint ->
            val title = navPoint.selectFirst("navLabel > text")?.text()
                .let { title ->
                    if (title.isNullOrBlank()) return@forEach
                    title.trim()
                }

            val source = navPoint.selectFirst("content")?.attr("src")?.trim()
                .also { src -> if (src.isNullOrBlank()) return@forEach }
                .let { src -> URLDecoder.decode(src, StandardCharsets.UTF_8.name()) }
                .let { src -> src.toUri().path ?: src }
                .substringAfterLast(File.separator)

            val parent = navPoint.parent()
                ?.let { parent ->
                    if (!parent.tagName().equals("navPoint", ignoreCase = true)) return@let null

                    val parentSource = parent.selectFirst("content")?.attr("src")?.trim()
                        .also { src -> if (src.isNullOrBlank()) return@forEach }
                        .let { src -> URLDecoder.decode(src, StandardCharsets.UTF_8.name()) }
                        .let { src -> src.toUri().path ?: src }
                        .substringAfterLast(File.separator)

                    if (parentSource == source) return@let null
                    return@let parentSource
                }

            val chapter = ReaderText.Chapter(
                title = titleMap[source]?.title.run {
                    if (this == null) return@run title
                    return@run "$this / $title"
                },
                nested = titleMap[source]?.nested ?: (parent != null)
            )
            titleMap[source] = chapter
        }

        return titleMap
    }

    /**
     * Getting title from [chapterTitleMap].
     *
     * @return Null if did not find matching chapters to the [chapterSource].
     */
    private fun getChapterTitleFromToc(
        chapterSource: String,
        chapterTitleMap: Map<Source, ReaderText.Chapter>?
    ): ReaderText.Chapter? {
        if (chapterTitleMap.isNullOrEmpty()) return null
        return chapterTitleMap.getOrElse(chapterSource.substringAfterLast(File.separator)) { null }
    }

    /**
     * Getting all chapter entries.
     * If [opfEntry] is not null, then getting chapters from Spine.
     * If [opfEntry] is null, then getting chapters from the whole [ZipFile] and manually sorting them.
     *
     * @param opfEntry OPF entry. May be null.
     *
     * @return List of chapter entries in correct order (do not reorder).
     */
    private fun ZipFile.getChapterEntries(opfEntry: ZipEntry?): List<ZipEntry> {
        opfEntry?.let {
            val opfContent = getInputStream(opfEntry).bufferedReader().use {
                it.readText()
            }
            val document = Jsoup.parse(opfContent, Parser.xmlParser())
            val zipEntries = entries().toList()

            val manifestItems = document.select("manifest > item").associate {
                it.attr("id").to(
                    it.attr("href").let { src ->
                        URLDecoder.decode(src, StandardCharsets.UTF_8.name())
                    }
                )
            }

            document.select("spine > itemref").mapNotNull { itemRef ->
                val spineId = itemRef.attr("idref")
                val chapterSource = manifestItems[spineId]
                    .let { src ->
                        if (src.isNullOrBlank()) return@mapNotNull null
                        URLDecoder.decode(
                            src.substringAfterLast(File.separator).lowercase(),
                            StandardCharsets.UTF_8.name()
                        )
                    }

                zipEntries.find { entry ->
                    entry.name.substringAfterLast(File.separator).lowercase() == chapterSource
                }
            }.also { entries ->
                if (entries.isEmpty()) return@let

                logI(TAG, "Successfully parsed OPF to get entries from spine.")
                return entries
            }
        }

        logW(TAG, "Could not parse OPF, manual filtering.")
        return entries().toList().filter { entry ->
            listOf(".html", ".htm", ".xhtml").any {
                entry.name.endsWith(it, ignoreCase = true)
            }
        }.sortedBy {
            it.name.filter { char -> char.isDigit() }.toBigIntegerOrNull()
        }
    }
}
