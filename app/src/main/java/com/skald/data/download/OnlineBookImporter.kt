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

/**
 * Cover requests must look like a browser visiting the site itself: most
 * catalogs guard their art behind hotlink protection and answer 403 to
 * anything else (LNReader wraps every image fetch in imageRequestInit for
 * exactly this reason). Both cover paths — the importer's downloads below
 * and Coil's rendering on the online screen — share these values.
 */
object CoverFetch {
    /** Same browser agent the scraped sources send for their HTML. */
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"

    /**
     * [url]'s own origin — the Referer hotlink checks expect, since cover
     * URLs are already resolved against their site root. Null when [url]
     * is not a usable http(s) address.
     */
    fun referer(url: String): String? = runCatching {
        val parsed = URL(url)
        "${parsed.protocol}://${parsed.host}/"
    }.getOrNull()
}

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
    /**
     * Legacy: highest chapter index present in the file, -1 = header only.
     * Superseded by OnlineChapterEntity.downloaded, which can express a gap;
     * still read once, to carry an existing install's progress into the table.
     */
    val downloaded: Int = -1,
    /** Library id this online book was imported as; null until imported. */
    val bookId: Int? = null,
    /**
     * Positions actually present in the assembled TXT, in order.
     *
     * The file is the only thing that can answer "what does the reader see",
     * and chapter files existing is not the same question: a download can be
     * cancelled between writing a chapter and folding it into the book. Deciding
     * append-vs-rebuild from anything else leaves holes that are never repaired.
     */
    val materialized: List<Int> = emptyList()
)

class OnlineBookImporter @Inject constructor(
    private val application: Application,
    private val bookRepository: com.skald.domain.repository.BookRepository,
    private val coverImageHandler: CoverImageHandler
) {

    // ---- Import: metadata now, chapters as they are downloaded ----------------

    fun textFileFor(remoteId: String) =
        File(application.filesDir, "$BOOKS_DIR/${remoteId.asSafeFileName()}.txt")

    /**
     * Where one chapter's own text lives.
     *
     * Chapters are stored individually and the library's TXT is assembled from
     * them, rather than the TXT being the only copy. That is what lets a
     * download land out of order — tap chapter 40 and only chapter 40 is
     * fetched — and what stops a later import from destroying earlier work,
     * since nothing ever rewrites a chapter it did not just download. It is
     * also how LNReader stores them: one file per chapter, the database
     * carrying which exist.
     */
    private fun chapterFileFor(remoteId: String, position: Int) = File(
        File(application.filesDir, "$BOOKS_DIR/${remoteId.asSafeFileName()}"),
        "ch_%05d.txt".format(position)
    )

    private fun metaFileFor(remoteId: String) =
        File(application.filesDir, "$BOOKS_DIR/${remoteId.asSafeFileName()}.meta.json")

    fun readMeta(remoteId: String): OnlineMeta? = runCatching {
        val o = org.json.JSONObject(metaFileFor(remoteId).readText())
        OnlineMeta(
            sourceId = o.getString("sourceId"),
            remoteId = o.getString("remoteId"),
            url = o.getString("url"),
            downloaded = o.optInt("downloaded", -1),
            bookId = if (o.has("bookId") && !o.isNull("bookId")) o.getInt("bookId") else null,
            materialized = o.optJSONArray("materialized")?.let { arr ->
                List(arr.length()) { arr.getInt(it) }
            }.orEmpty()
        )
    }.getOrNull()

    fun writeMeta(meta: OnlineMeta) {
        metaFileFor(meta.remoteId).parentFile?.mkdirs()
        metaFileFor(meta.remoteId).writeText(
            org.json.JSONObject()
                .put("sourceId", meta.sourceId)
                .put("remoteId", meta.remoteId)
                .put("url", meta.url)
                .put("downloaded", meta.downloaded)
                .put("bookId", meta.bookId)
                .put("materialized", org.json.JSONArray(meta.materialized))
                .toString()
        )
    }

    /**
     * Library id of a previously imported book — but only if that book is still
     * on the shelf.
     *
     * The sidecar outlives the library row: delete the book and the id it names
     * is a number pointing at nothing. Trusting it meant every later download
     * "succeeded" into a book that did not exist, which is what made chapters
     * pile up on disk while the home screen stayed empty. A stale id is cleared
     * so the next import re-shelves the book instead of inheriting the ghost.
     */
    suspend fun importedBookIdFor(remoteId: String): Int? {
        val meta = readMeta(remoteId) ?: return null
        val bookId = meta.bookId ?: return null
        if (bookRepository.getBook(bookId).isSuccess) return bookId
        logW(TAG, "Book [$bookId] for [$remoteId] is gone; re-importing on next download.")
        writeMeta(meta.copy(bookId = null))
        return null
    }

    /** Every online book this install has imported, by its sidecar. */
    fun allMeta(): List<OnlineMeta> =
        File(application.filesDir, BOOKS_DIR)
            .listFiles { f -> f.name.endsWith(".meta.json") }
            .orEmpty()
            .mapNotNull { file ->
                runCatching {
                    val o = org.json.JSONObject(file.readText())
                    OnlineMeta(
                        sourceId = o.getString("sourceId"),
                        remoteId = o.getString("remoteId"),
                        url = o.getString("url"),
                        downloaded = o.optInt("downloaded", -1),
                        bookId = if (o.has("bookId") && !o.isNull("bookId")) o.getInt("bookId") else null
                    )
                }.getOrNull()
            }

    /** Reader lines an already-downloaded chapter contributes. */
    fun lineCountOf(remoteId: String, position: Int): Int = runCatching {
        chapterFileFor(remoteId, position).readText().lineSequence().count { it.isNotBlank() }
    }.getOrDefault(0)

    /** Whether this chapter's text is already on disk. */
    fun hasChapter(remoteId: String, position: Int): Boolean =
        chapterFileFor(remoteId, position).let { it.exists() && it.length() > 0 }

    /**
     * Imports the book WITHOUT its content: an empty TXT plus a meta sidecar.
     * Chapters are appended as they are downloaded.
     *
     * Re-entrant on purpose. This used to overwrite the TXT with a bare title
     * every time it ran, so opening the chapter list of a fully downloaded book
     * erased it and shelved a duplicate; now an existing import is recognised
     * and returned as-is.
     */
    suspend fun importMetadataOnly(book: OnlineBook, coverUrl: String?): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                importedBookIdFor(book.remoteId)?.let { existing ->
                    logI(TAG, "[${book.title}] is already imported as book [$existing].")
                    return@runCatching existing
                }

                val booksDir = File(application.filesDir, BOOKS_DIR)
                if (!booksDir.exists() && !booksDir.mkdirs()) error("Could not create books directory.")

                val target = textFileFor(book.remoteId)
                if (!target.exists()) target.writeText("")
                // Keep whatever the sidecar already knows (a re-import after
                // the book was deleted still owns its downloaded chapters).
                writeMeta(
                    readMeta(book.remoteId)?.copy(bookId = null)
                        ?: OnlineMeta(
                            sourceId = book.sourceId,
                            remoteId = book.remoteId,
                            url = book.url
                        )
                )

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

                writeMeta(readMeta(book.remoteId)!!.copy(bookId = bookId))
                logI(TAG, "Metadata-only import of [${book.title}] as book [$bookId].")
                bookId
            }.onFailure { logE(TAG, "Metadata import failed: ${it.message}") }
        }

    /**
     * Writes one chapter's text to its own file. Position is the chapter's
     * place in the source's ordering, so a gap is simply a missing file.
     */
    suspend fun saveChapter(
        remoteId: String,
        position: Int,
        title: String,
        content: String
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val file = chapterFileFor(remoteId, position)
            file.parentFile?.mkdirs()
            val body = buildString {
                append(title.trim())
                append("\n\n")
                append(content.trim())
            }
            BufferedWriter(OutputStreamWriter(FileOutputStream(file), Charsets.UTF_8)).use { writer ->
                writer.write(body)
            }
            // What the TXT parser will make of it: one reader item per
            // non-blank line, which is the unit the reader scrolls in.
            body.lineSequence().count { it.isNotBlank() }
        }
    }

    /**
     * Rebuilds the library TXT from the chapters on disk, in reading order.
     *
     * [positions] is what the database says exists. The common case — the new
     * chapter follows everything already written — appends instead, because
     * rewriting the whole novel on every chapter of a thousand-chapter book is
     * quadratic and the user feels it.
     */
    suspend fun materialize(
        remoteId: String,
        positions: List<Int>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val target = textFileFor(remoteId)
            target.parentFile?.mkdirs()
            val meta = readMeta(remoteId)
            // Duplicate rows can name the same position (a site that changes a
            // chapter's URL inserts a second row); writing it twice would put
            // the chapter in the book twice.
            val wanted = positions.distinct().sorted().filter { chapterFileFor(remoteId, it).exists() }
            val inFile = meta?.materialized.orEmpty()

            // Append only when the file already holds exactly the earlier
            // chapters — otherwise there is a hole in it and it must be rebuilt.
            val appending = target.exists() &&
                inFile.isNotEmpty() &&
                wanted.size > inFile.size &&
                wanted.take(inFile.size) == inFile

            if (appending) {
                BufferedWriter(
                    OutputStreamWriter(FileOutputStream(target, true), Charsets.UTF_8)
                ).use { writer ->
                    wanted.drop(inFile.size).forEach { position ->
                        if (target.length() > 0) writer.write("\n\n")
                        writer.write(chapterFileFor(remoteId, position).readText())
                        writer.flush()
                    }
                }
            } else {
                BufferedWriter(OutputStreamWriter(FileOutputStream(target), Charsets.UTF_8)).use { writer ->
                    wanted.forEachIndexed { i, position ->
                        if (i > 0) writer.write("\n\n")
                        writer.write(chapterFileFor(remoteId, position).readText())
                    }
                }
            }
            // Recorded only after the write lands, so an interruption leaves the
            // sidecar describing the smaller, still-correct file.
            if (meta != null) writeMeta(meta.copy(materialized = wanted))
        }.onFailure { logE(TAG, "Could not assemble [$remoteId]: ${it.message}") }
    }

    /**
     * Splits a legacy whole-book TXT into per-chapter files, so a book
     * downloaded before chapters were tracked keeps its content and gains the
     * per-chapter state the UI now reads.
     *
     * Not optional: [materialize] assembles the book from chapter files, so
     * without this a legacy book would be rebuilt from the one chapter that
     * happened to be downloaded next, throwing the rest away. Returns each
     * recovered position and its line count.
     */
    suspend fun adoptLegacyDownload(remoteId: String): Map<Int, Int> = withContext(Dispatchers.IO) {
        val target = textFileFor(remoteId)
        if (!target.exists() || target.length() == 0L) return@withContext emptyMap()
        if (chapterFileFor(remoteId, 0).exists()) return@withContext emptyMap()
        val chapters = splitIntoChapters(target.readText(), fallbackTitle = remoteId)
        val lines = chapters.mapIndexed { index, (title, body) ->
            index to saveChapter(remoteId, index, title, body).getOrDefault(0)
        }.toMap()
        logI(TAG, "Adopted ${chapters.size} legacy chapters of [$remoteId].")
        lines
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
            // Hotlink protection: a bare client request reads as leeching,
            // so identify as the browser and name the cover's own site.
            connection.setRequestProperty("User-Agent", CoverFetch.USER_AGENT)
            CoverFetch.referer(url)?.let { connection.setRequestProperty("Referer", it) }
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

    private fun String.asSafeFileName(): String = safeFileName(this)
}

/**
 * A file name for [raw] that stays inside its parent directory. Dots are allowed
 * (ids like "1.2"), so a name made only of dots ("..") must be replaced too: as a
 * chapter directory it would resolve to the parent of the books dir.
 */
internal fun safeFileName(raw: String): String {
    val name = raw.replace(UNSAFE_FILE_CHARS, "_")
    return if (name.isBlank() || name.all { it == '.' }) "book" else name
}
