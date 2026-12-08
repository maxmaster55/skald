/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.stages

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.skald.data.analysis.AnalysisContext
import com.skald.data.local.dto.ChunkEntity
import com.skald.data.local.dto.EmbeddingEntity
import com.skald.data.local.room.BookDatabase
import com.skald.domain.analysis.EmbeddingEngine
import com.skald.domain.analysis.StageProgress
import com.skald.domain.analysis.Vectors
import com.skald.domain.model.library.Book
import com.skald.domain.repository.BookRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/**
 * The embedding index against a real (in-memory) Room database: the pager used
 * to key on the per-chapter chunk `index` and skip most of a multi-chapter book,
 * and failed embeds used to be stored as zero vectors that were never retried.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EmbeddingStageTest {

    private lateinit var db: BookDatabase
    private val bookId = 7

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Application>(),
            BookDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    /** Inserted chapter by chapter, exactly as ChapterDetectionStage does. */
    private fun insertBook(chapters: Int, chunksPerChapter: Int) = runBlocking {
        repeat(chapters) { chapter ->
            db.chunkDao.insertChunks(
                List(chunksPerChapter) { i ->
                    ChunkEntity(
                        bookId = bookId,
                        chapterId = chapter + 100L,
                        chapterIndex = chapter,
                        index = i,
                        startOffset = 0,
                        endOffset = 10,
                        readerIndex = 0,
                        text = "chapter $chapter chunk $i",
                        wordCount = 4
                    )
                }
            )
        }
    }

    private fun context(): AnalysisContext {
        val repository = Proxy.newProxyInstance(
            BookRepository::class.java.classLoader,
            arrayOf(BookRepository::class.java)
        ) { _, method, _ -> error("unexpected call ${method.name}") } as BookRepository
        return AnalysisContext(Book.default.copy(id = bookId), db, repository)
    }

    private class FakeEngine(private val failText: (String) -> Boolean = { false }) : EmbeddingEngine {
        override val id = "fake-v1"
        override val dimension = 4
        val calls = mutableListOf<Int>()
        override suspend fun isReady() = true
        override suspend fun embed(text: String): FloatArray? =
            if (failText(text)) null else floatArrayOf(1f, text.length.toFloat(), 0f, 1f)

        override suspend fun embedAll(texts: List<String>): List<FloatArray?> {
            calls += texts.size
            return texts.map { embed(it) }
        }
    }

    private fun runStage(engine: EmbeddingEngine, batch: Int): List<StageProgress> {
        val reports = mutableListOf<StageProgress>()
        runBlocking { EmbeddingStage({ engine }, batch).run(context()) { reports += it } }
        return reports
    }

    private fun embeddedCount(engine: EmbeddingEngine) =
        runBlocking { db.chunkDao.countEmbeddings(bookId, engine.id) }

    @Test
    fun `every chunk of a multi-chapter book is embedded`() {
        insertBook(chapters = 3, chunksPerChapter = 40)
        val engine = FakeEngine()

        val reports = runStage(engine, batch = 32)

        assertEquals(120, embeddedCount(engine))
        assertEquals(StageProgress(120, 120), reports.last())
        assertTrue("no batch exceeds the page size", engine.calls.all { it <= 32 })
    }

    @Test
    fun `many short chapters split by the batch boundary are all embedded`() {
        // 30 x 3 with batch 24 splits index ties at every page; the old pager
        // keyed on `index` and lost most of them.
        insertBook(chapters = 30, chunksPerChapter = 3)
        val engine = FakeEngine()

        runStage(engine, batch = 24)

        assertEquals(90, embeddedCount(engine))
    }

    @Test
    fun `a failed row is left unembedded and filled by the next run`() {
        insertBook(chapters = 3, chunksPerChapter = 40)
        var broken = true
        val engine = FakeEngine { text -> broken && text == "chapter 1 chunk 7" }

        val first = runStage(engine, batch = 32)

        assertEquals(119, embeddedCount(engine))
        assertEquals("the real count is reported", StageProgress(119, 120), first.last())
        val stored = runBlocking { db.chunkDao.getEmbeddingPage(bookId, engine.id, 500, 0L) }
        assertTrue("no zero vector is stored", stored.none { Vectors.isUseless(Vectors.fromBytes(it.vector)) })

        broken = false
        val second = runStage(engine, batch = 32)

        assertEquals(120, embeddedCount(engine))
        assertEquals(StageProgress(120, 120), second.last())
    }

    @Test
    fun `a transient failure is retried within the same run`() {
        insertBook(chapters = 2, chunksPerChapter = 10)
        var failuresLeft = 3
        val engine = FakeEngine { failuresLeft-- > 0 }

        runStage(engine, batch = 8)

        assertEquals(20, embeddedCount(engine))
    }

    @Test
    fun `zero vectors from older builds are dropped and re-embedded`() {
        insertBook(chapters = 2, chunksPerChapter = 5)
        val engine = FakeEngine()
        val chunks = runBlocking { db.chunkDao.getChunks(bookId) }
        runBlocking {
            db.chunkDao.upsertEmbeddings(
                chunks.map {
                    EmbeddingEntity(it.id, bookId, engine.id, 4, Vectors.toBytes(FloatArray(4)))
                }
            )
        }

        runStage(engine, batch = 4)

        val stored = runBlocking { db.chunkDao.getEmbeddingPage(bookId, engine.id, 500, 0L) }
        assertEquals(10, stored.size)
        assertTrue(stored.none { Vectors.isUseless(Vectors.fromBytes(it.vector)) })
    }

    @Test
    fun `chunks are read back in book order`() {
        insertBook(chapters = 3, chunksPerChapter = 4)

        val order = runBlocking { db.chunkDao.getChunks(bookId) }.map { it.chapterIndex to it.index }

        assertEquals(
            (0 until 3).flatMap { chapter -> (0 until 4).map { chapter to it } },
            order
        )
    }

    @Test
    fun `character chapter range is right on interleaved chunks`() {
        // The order the old getChunks produced: ch0#0, ch1#0, ch2#0, ch0#1, ...
        val interleaved = listOf(2, 0, 1, 2, 0, 1)
        val first = IntArray(1) { -1 }
        val last = IntArray(1) { -1 }

        interleaved.forEach { widenChapterRange(first, last, 0, it) }

        assertEquals(0, first[0])
        assertEquals(2, last[0])
    }
}
