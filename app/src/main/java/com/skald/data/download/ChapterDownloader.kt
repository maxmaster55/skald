/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.download

import com.skald.core.log.logW
import com.skald.data.local.dto.OnlineChapterEntity
import com.skald.data.local.room.BookDatabase
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import com.skald.domain.repository.BookRepository
import com.skald.domain.repository.OnlineSourceRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

private const val TAG = "ChapterDownloader"

/** Hard ceiling for one chapter fetch; a stuck source must never spin forever. */
const val CHAPTER_FETCH_TIMEOUT_MS = 30_000L

/**
 * Downloading chapters, in the one place both screens use.
 *
 * The online sheet and the library's own chapter list ask for exactly the same
 * thing — fetch these chapters, put them on disk, record them — and the last
 * time this logic existed twice, one copy wrote the state and the other did
 * not, which is precisely why finished downloads showed as never downloaded.
 */
@Singleton
class ChapterDownloader @Inject constructor(
    private val importer: OnlineBookImporter,
    private val repository: OnlineSourceRepository,
    private val bookRepository: BookRepository,
    private val database: BookDatabase
) {
    private val dao get() = database.onlineChapterDao

    /**
     * Serialises every write to a book's files.
     *
     * Two screens can download the same book at once — the catalog sheet and
     * the library's chapter list — and one appends to the assembled TXT while
     * the other truncates it for a rebuild. Nothing below is safe to interleave.
     *
     * ponytail: one lock for all books, not one per book. Downloads are network
     * bound and already serialised per screen; split it if parallel downloads
     * across different novels ever become a feature.
     */
    private val writeLock = Mutex()

    fun keyOf(book: OnlineBook): String = "${book.sourceId}:${book.remoteId}"

    /**
     * The library id of [book], importing it if this is its first chapter, and
     * tying the stored chapter rows to it.
     */
    suspend fun ensureImported(book: OnlineBook): Int? {
        val known = importer.importedBookIdFor(book.remoteId)
        val bookId = known ?: importer.importMetadataOnly(book, book.coverUrl).getOrNull()
        if (bookId == null) return null
        dao.linkBook(keyOf(book), bookId)
        return bookId
    }

    /**
     * Stores [chapters] as this book's list without disturbing what is already
     * downloaded, and returns the stored rows.
     */
    suspend fun store(book: OnlineBook, chapters: List<OnlineChapter>): List<OnlineChapterEntity> {
        val key = keyOf(book)
        dao.upsertKeepingDownloads(
            chapters.mapIndexedNotNull { position, chapter ->
                val url = chapter.url ?: return@mapIndexedNotNull null
                OnlineChapterEntity(
                    bookKey = key,
                    position = position,
                    title = chapter.title,
                    url = url
                )
            }
        )
        return dao.forBook(key)
    }

    /**
     * Fetches [positions], writes each chapter's own file, records it, and
     * rebuilds the assembled book.
     *
     * State is committed per chapter: a batch that dies at chapter 30 of 100
     * leaves 29 downloaded, readable and ticked, instead of losing the lot.
     * [onChapter] reports the position currently in flight (null when idle) and
     * [onDownloaded] the full downloaded set after each success, so a caller can
     * show progress without polling.
     *
     * Returns false if any chapter failed.
     */
    suspend fun download(
        book: OnlineBook,
        positions: List<Int>,
        skipFailures: Boolean = false,
        onChapter: (Int?) -> Unit = {},
        onDownloaded: (Set<Int>) -> Unit = {}
    ): Boolean {
        val key = keyOf(book)
        val remoteId = book.remoteId
        if (ensureImported(book) == null) return false
        var failed = false
        var wrote = false
        try {
            // Loaded once: re-reading the whole table per chapter turns a
            // 1000-chapter download into a thousand full-table scans.
            val rows = dao.forBook(key).associateBy { it.position }
            for (position in positions) {
                val row = rows[position] ?: continue
                if (importer.hasChapter(remoteId, position)) {
                    // Already on disk but not recorded: mark it WITH its real
                    // line count and fold it into the book, or it stays ticked
                    // and invisible, and the reader jump lands at line 0.
                    writeLock.withLock {
                        dao.markDownloaded(key, row.url, importer.lineCountOf(remoteId, position))
                        importer.materialize(remoteId, dao.downloadedForBook(key).map { it.position })
                    }
                    wrote = true
                    continue
                }
                onChapter(position)
                val content = try {
                    withTimeout(CHAPTER_FETCH_TIMEOUT_MS) {
                        repository.chapterContent(
                            book,
                            OnlineChapter(row.position, row.title, row.url)
                        )
                    }.getOrNull()
                } catch (e: TimeoutCancellationException) {
                    null
                }
                if (content == null) {
                    // One dead chapter must not abandon the other 900.
                    logW(TAG, "Chapter [${row.title}] of [${book.title}] failed.")
                    failed = true
                    if (skipFailures) continue else break
                }
                val lines = importer.saveChapter(remoteId, position, row.title, content)
                    .getOrElse {
                        failed = true
                        if (skipFailures) continue else break
                    }
                // Recording the chapter and folding it into the book is one
                // step: cancelled in between, the row says downloaded while the
                // book does not contain it, and no later pass repairs the hole.
                val downloaded = withContext(NonCancellable) {
                    writeLock.withLock {
                        dao.markDownloaded(key, row.url, lines)
                        val done = dao.downloadedForBook(key).map { it.position }
                        importer.materialize(remoteId, done)
                        done
                    }
                }
                wrote = true
                onDownloaded(downloaded.toSet())
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            onChapter(null)
        }
        if (wrote) refreshBookLength(book)
        return !failed
    }

    /** Line the chapter at [position] starts on in the assembled book. */
    suspend fun readerIndexOf(book: OnlineBook, position: Int): Int =
        dao.readerIndexOf(keyOf(book), position)

    /**
     * Ties an already-imported book to its stored chapters.
     *
     * The link column arrived after the chapters did, so a book imported before
     * it exists with none — and would show no chapter list at all until its next
     * download. The sidecar knows the pairing; this just writes it down.
     */
    suspend fun linkExisting(bookId: Int) {
        if (dao.anyForBookId(bookId) != null) return
        val meta = importer.allMeta().firstOrNull { it.bookId == bookId } ?: return
        dao.linkBook("${meta.sourceId}:${meta.remoteId}", bookId)
    }

    /**
     * Rebuilds the [OnlineBook] a shelved book came from, so the library can
     * offer its chapter list without going through the catalog screen.
     */
    suspend fun onlineBookFor(bookId: Int): OnlineBook? {
        val row = dao.anyForBookId(bookId) ?: return null
        val remoteId = row.bookKey.substringAfter(':')
        val meta = importer.readMeta(remoteId) ?: return null
        val book = bookRepository.getBook(bookId).getOrNull() ?: return null
        return OnlineBook(
            sourceId = meta.sourceId,
            remoteId = meta.remoteId,
            title = book.title,
            author = "",
            coverUrl = null,
            url = meta.url
        )
    }

    /** Refreshes the source's chapter list for a shelved book. */
    suspend fun refresh(book: OnlineBook): List<OnlineChapterEntity> =
        refreshChecked(book).getOrElse { dao.forBook(keyOf(book)) }

    /** Like [refresh], but a source that did not answer is a failure, not the stale list. */
    suspend fun refreshChecked(book: OnlineBook): Result<List<OnlineChapterEntity>> =
        repository.chapters(book).map { store(book, it) }

    fun sourceName(book: OnlineBook): String = repository.displayName(book.sourceId)

    fun sourceEnabled(book: OnlineBook): Boolean = repository.isEnabled(book.sourceId)

    /** Every known chapter of a shelved book, downloaded or not; empty for ordinary files. */
    suspend fun chaptersFor(bookId: Int): List<OnlineChapterEntity> =
        dao.anyForBookId(bookId)?.let { dao.forBook(it.bookKey) }.orEmpty()

    /**
     * The library's progress is measured against the file, so a book that just
     * grew by a chapter must not keep reporting itself finished.
     */
    private suspend fun refreshBookLength(book: OnlineBook) {
        val bookId = importer.importedBookIdFor(book.remoteId) ?: return
        val shelved = bookRepository.getBook(bookId).getOrNull() ?: return
        if (shelved.progress >= 1f) {
            bookRepository.updateBook(shelved.copy(progress = 0.99f))
        }
    }
}
