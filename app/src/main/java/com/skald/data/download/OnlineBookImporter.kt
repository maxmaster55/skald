/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.download

import android.app.Application
import android.graphics.BitmapFactory
import com.skald.core.CoverImage
import com.skald.core.log.logE
import com.skald.core.log.logI
import com.skald.core.log.logW
import com.skald.core.ui.UIText
import com.skald.domain.model.library.Book
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.service.CoverImageHandler
import androidx.core.net.toUri
import com.skald.domain.model.library.Book as BookModel
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "OnlineBookImporter"
private const val BOOKS_DIR = "books"

private val CHAPTER_HEADING = Regex(
    pattern = """^[ \t]*CHAPTER[ \t]+[-IVXLCivxlc0-9]+[ \t]*[-–—:.]?[^\n]{0,120}""",
    options = setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)
)

private val UNSAFE_FILE_CHARS = Regex("[^A-Za-z0-9._-]")

/** Persisted per-book online metadata, sidecar next to the growing TXT. */
data class OnlineMeta(
    val sourceId: String,
    val remoteId: String,
    val url: String,
    /** Highest chapter index present in the file; -1 = header only. */
    val downloaded: Int = -1,
    /** Library id this online book was imported as; null until imported. */
    val bookId: Int? = null
)

class OnlineBookImporter @Inject constructor(
    private val application: Application,
    private val bookRepository: com.skald.domain.repository.BookRepository,
    private val coverImageHandler: CoverImageHandler
) {

    suspend fun import(
        book: OnlineBook,
        plainText: String,
        coverUrl: String?,
        onProgress: (Float) -> Unit
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            onProgress(0.05f)

            val chapters = splitIntoChapters(plainText, fallbackTitle = book.title)
            if (chapters.isEmpty()) {
                throw Exception("Downloaded text of [${book.title}] was empty.")
            }
            onProgress(0.15f)

            val booksDir = File(application.filesDir, BOOKS_DIR)
            if (!booksDir.exists() && !booksDir.mkdirs()) {
                throw Exception("Could not create books directory.")
            }

            val target = File(booksDir, "${book.remoteId.asSafeFileName()}.txt")
            writeBook(target, chapters)
            onProgress(0.35f)

            val cover = resolveCover(coverUrl ?: book.coverUrl)
            onProgress(0.55f)

            // Same pipeline AddBookUseCase uses: cover first (its URI rides on
            // the book), then the insert — which triggers the analysis request.
            val coverUri = cover?.let { image ->
                coverImageHandler.saveCover(image).getOrElse { err ->
                    logW(TAG, "Could not save cover image with error: ${err.message}")
                    null
                }?.toUri()
            }

            val domainBook = Book(
                title = book.title,
                author = UIText.StringValue(book.author),
                description = null,
                filePath = target.absolutePath,
                coverImage = coverUri,
                scrollIndex = 0,
                scrollOffset = 0,
                progress = 0f,
                lastOpened = null,
                categories = emptyList()
            )

            onProgress(0.9f)
            val bookId = bookRepository.addBook(domainBook).getOrElse { error ->
                logE(TAG, "Could not insert [${book.title}] with error: ${error.message}")
                runCatching { if (target.exists()) target.delete() }
                    .onFailure { logW(TAG, "Could not delete orphaned file: ${it.message}") }
                return@withContext Result.failure<Int>(error)
            }

            onProgress(1f)
            logI(TAG, "Successfully imported [${book.title}] as book [$bookId].")
            Result.success(bookId)
        } catch (e: Exception) {
            logE(TAG, "Could not import [${book.title}] with error: ${e.message}")
            Result.failure(e)
        }
    }

    // ---- Incremental (LNReader-style) import: metadata now, chapters on demand ----

    fun textFileFor(remoteId: String) =
        File(application.filesDir, "$BOOKS_DIR/${remoteId.asSafeFileName()}.txt")

    private fun metaFileFor(remoteId: String) =
        File(application.filesDir, "$BOOKS_DIR/${remoteId.asSafeFileName()}.meta.json")

    fun readMeta(remoteId: String): OnlineMeta? = runCatching {
        val o = org.json.JSONObject(metaFileFor(remoteId).readText())
        OnlineMeta(
            sourceId = o.getString("sourceId"),
            remoteId = o.getString("remoteId"),
            url = o.getString("url"),
            downloaded = o.getInt("downloaded"),
            bookId = if (o.has("bookId")) o.getInt("bookId") else null
        )
    }.getOrNull()

    fun writeMeta(meta: OnlineMeta) {
        metaFileFor(meta.remoteId).writeText(
            org.json.JSONObject()
                .put("sourceId", meta.sourceId)
                .put("remoteId", meta.remoteId)
                .put("url", meta.url)
                .put("downloaded", meta.downloaded)
                .put("bookId", meta.bookId)
                .toString()
        )
    }

    /** Library id of a previously metadata-imported book, if any. */
    fun importedBookIdFor(remoteId: String): Int? = readMeta(remoteId)?.bookId

    /**
     * Imports the book WITHOUT its content: a header-only TXT plus a meta
     * sidecar. Chapters are appended one by one as the user reads them.
     */
    suspend fun importMetadataOnly(book: OnlineBook, coverUrl: String?): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val booksDir = File(application.filesDir, BOOKS_DIR)
                if (!booksDir.exists() && !booksDir.mkdirs()) error("Could not create books directory.")

                val target = textFileFor(book.remoteId)
                target.writeText("${book.title}\n\n")
                writeMeta(OnlineMeta(sourceId = book.sourceId, remoteId = book.remoteId, url = book.url))

                val coverUri = resolveCover(coverUrl ?: book.coverUrl)?.let { image ->
                    coverImageHandler.saveCover(image).getOrElse {
                        logW(TAG, "Could not save cover image with error: ${it.message}")
                        null
                    }?.toUri()
                }

                val bookId = bookRepository.addBook(
                    BookModel(
                        title = book.title,
                        author = UIText.StringValue(book.author),
                        description = null,
                        filePath = target.absolutePath,
                        coverImage = coverUri,
                        scrollIndex = 0,
                        scrollOffset = 0,
                        progress = 0f,
                        lastOpened = null,
                        categories = emptyList()
                    )
                ).getOrElse { error -> throw error }

                writeMeta(
                    readMeta(book.remoteId)!!.copy(bookId = bookId)
                )
                logI(TAG, "Metadata-only import of [${book.title}] as book [$bookId].")
                bookId
            }.onFailure { logE(TAG, "Metadata import failed: ${it.message}") }
        }

    /**
     * Appends [content] as the next sequential chapter of an incrementally
     * imported book; returns the chapter's 0-based index.
     */
    suspend fun appendChapter(book: OnlineBook, title: String, content: String): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val meta = readMeta(book.remoteId)
                    ?: error("[$book.title] was not imported incrementally; refusing to append.")
                val index = meta.downloaded + 1
                BufferedWriter(
                    OutputStreamWriter(FileOutputStream(textFileFor(book.remoteId), true), Charsets.UTF_8)
                ).use { writer ->
                    if (index > 0) writer.write("\n\n")
                    writer.write(title)
                    writer.write("\n\n")
                    writer.write(content.trim())
                }
                writeMeta(meta.copy(downloaded = index))
                index
            }
        }

    private fun splitIntoChapters(
        text: String,
        fallbackTitle: String
    ): List<Pair<String, String>> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()

        val headings = CHAPTER_HEADING.findAll(text).toList()
        if (headings.isEmpty()) return listOf(fallbackTitle to trimmed)

        val chapters = mutableListOf<Pair<String, String>>()

        val preamble = text.substring(0, headings.first().range.first).trim()
        if (preamble.isNotEmpty()) chapters += "Prologue" to preamble

        headings.forEachIndexed { index, match ->
            val start = match.range.first
            val end = headings.getOrNull(index + 1)?.range?.first ?: text.length
            val segment = text.substring(start, end)
            chapters += match.value.trim() to segment.substringAfter('\n', "").trim()
        }

        return chapters
    }

    private fun writeBook(target: File, chapters: List<Pair<String, String>>) {
        BufferedWriter(OutputStreamWriter(FileOutputStream(target), Charsets.UTF_8)).use { writer ->
            chapters.forEachIndexed { index, (title, body) ->
                if (index > 0) writer.write("\n\n")
                writer.write(title)
                writer.write("\n\n")
                writer.write(body)
            }
        }
    }

    private suspend fun resolveCover(url: String?): CoverImage? {
        if (url.isNullOrBlank()) return null

        val bitmap = downloadBitmap(url) ?: return null
        return coverImageHandler.compressCover(bitmap).getOrElse {
            logW(TAG, "Could not compress cover image with error: ${it.message}")
            bitmap
        }
    }

    private fun downloadBitmap(url: String): CoverImage? {
        var connection: HttpURLConnection? = null
        return try {
            connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.instanceFollowRedirects = true
            connection.inputStream.use { input ->
                val bytes = input.readBytes()
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        } catch (e: Exception) {
            logW(TAG, "Could not download cover image with error: ${e.message}")
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun String.asSafeFileName(): String =
        replace(UNSAFE_FILE_CHARS, "_").ifBlank { "book" }
}
