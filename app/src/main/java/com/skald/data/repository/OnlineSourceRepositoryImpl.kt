/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.repository

import com.skald.core.log.logE
import com.skald.data.download.OnlineBookImporter
import com.skald.data.source.OnlineSource
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import com.skald.domain.repository.OnlineSourceRepository
import javax.inject.Inject
import java.io.IOException
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "OnlineSourceRepository"

private const val MAX_PARALLEL_SEARCHES = 8
private const val SEARCH_TIMEOUT_MS = 10_000L

@Singleton
class OnlineSourceRepositoryImpl @Inject constructor(
    private val sourcesById: Map<String, @JvmSuppressWildcards OnlineSource>,
    private val importer: OnlineBookImporter
) : OnlineSourceRepository {

    // Catalog order, not sorted: the map is built Gutenberg-first and then by
    // display name, and the UI's default pick is `sources.first()`. Sorting by
    // id here would hand a fresh reader whatever site sorts first alphabetically.
    override val sources: List<String> get() = sourcesById.keys.toList()

    override fun search(sourceId: String, query: String): Flow<Result<List<OnlineBook>>> = flow {
        // Sources report most failures as a Result rather than throwing (plugin
        // sources always do), so log those too or they vanish into an empty list.
        emit(resolve(sourceId).search(query).onFailure { logE(TAG, "Search on [$sourceId] failed: ${it.message}") })
    }.flowOn(Dispatchers.IO).catch { e ->
        logE(TAG, "Search on [$sourceId] failed: ${e.message}")
        emit(Result.failure(e))
    }

    override fun searchAcross(
        sourceIds: List<String>,
        query: String
    ): Flow<Result<List<OnlineBook>>> = flow {
        val ids = sourceIds.distinct().filter { it in sourcesById }
        if (ids.isEmpty()) {
            emit(Result.success(emptyList()))
            return@flow
        }
        // Up to ~170 catalogs run blocking requests; unbounded they saturate
        // Dispatchers.IO (starving every other network/disk job) and the sweep
        // waits on the slowest site. Cap concurrency and give each its own
        // deadline so one dead mirror can't hold the whole result back.
        val permits = Semaphore(MAX_PARALLEL_SEARCHES)
        val perSource = coroutineScope {
            ids.map { id ->
                async {
                    try {
                        permits.withPermit {
                            withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
                                resolve(id).search(query).getOrThrow()
                            }
                        } ?: run {
                            logE(TAG, "Search on [$id] timed out.")
                            null
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logE(TAG, "Search on [$id] failed: ${e.message}")
                        null
                    }
                }
            }.awaitAll()
        }
        if (perSource.all { it == null }) {
            emit(Result.failure(IOException("Every pinned catalog failed for [$query].")))
            return@flow
        }
        // Round-robin rather than concatenate: one catalog with 40 hits must
        // not bury every other catalog below the fold.
        val lists = perSource.filterNotNull().filter { it.isNotEmpty() }
        val merged = buildList {
            var index = 0
            while (lists.any { index < it.size }) {
                lists.forEach { books -> books.getOrNull(index)?.let(::add) }
                index++
            }
        }
        emit(Result.success(merged))
    }.flowOn(Dispatchers.IO).catch { e ->
        logE(TAG, "Multi-source search failed: ${e.message}")
        emit(Result.failure(e))
    }

    override fun popular(sourceId: String): Flow<Result<List<OnlineBook>>> = flow {
        emit(resolve(sourceId).popular())
    }.flowOn(Dispatchers.IO).catch { e ->
        logE(TAG, "Popular on [$sourceId] failed: ${e.message}")
        emit(Result.failure(e))
    }

    override fun recommended(sourceId: String, topics: List<String>): Flow<Result<List<OnlineBook>>> = flow {
        val source = resolve(sourceId)
        var lastError: Throwable? = null
        for (topic in topics) {
            try {
                val books = source.searchByTopic(topic)
                if (books.isEmpty()) continue
                emit(Result.success(books))
                return@flow
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // One dead topic must not sink the remaining candidates.
                logE(TAG, "Recommended topic [$topic] on [$sourceId] failed: ${e.message}")
                lastError = e
            }
        }
        lastError?.let { throw it }
        emit(Result.success(emptyList()))
    }.flowOn(Dispatchers.IO).catch { e ->
        logE(TAG, "Recommended on [$sourceId] failed: ${e.message}")
        emit(Result.failure(e))
    }

    override suspend fun chapterContent(
        book: OnlineBook,
        chapter: OnlineChapter
    ): Result<String> = runCatching {
        sourcesById.getValue(book.sourceId).chapterContent(book, chapter).getOrThrow()
    }

    override suspend fun chapters(book: OnlineBook): Result<List<OnlineChapter>> = runCatching {
        resolve(book.sourceId).chapters(book).getOrThrow()
    }.onFailure { e ->
        logE(TAG, "Chapters of [${book.title}] failed: ${e.message}")
    }

    private fun resolve(sourceId: String): OnlineSource =
        sourcesById[sourceId]
            ?: throw IllegalArgumentException("Unknown online source [$sourceId].")
}
