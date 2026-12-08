/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.stages

import android.app.Application
import androidx.compose.ui.text.AnnotatedString
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.skald.data.analysis.AnalysisContext
import com.skald.data.local.room.BookDatabase
import com.skald.domain.analysis.EmbeddingEngine
import com.skald.domain.analysis.Vectors
import com.skald.domain.model.library.Book
import com.skald.domain.model.reader.ReaderText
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
 * Permanent guard for the analysis pipeline (audit guard 3).
 *
 * Runs chapter detection and embedding on a fixture book against an in-memory
 * Room database and checks the invariants every later feature relies on:
 * one embedding per chunk, no zero vectors, and chunks stored in book order.
 * The pager and zero-vector bugs fixed earlier each broke one of these silently.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AnalysisPipelineInvariantTest {

    private lateinit var db: BookDatabase
    private val bookId = 11

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Application>(),
            BookDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    /** Five chapters of uneven length, so chunk counts differ per chapter. */
    private val fixture: List<ReaderText> = buildList {
        for (chapter in 0 until 5) {
            add(ReaderText.Chapter(title = "Chapter ${chapter + 1}", nested = false))
            repeat(12 + chapter * 7) { paragraph ->
                add(
                    ReaderText.Text(
                        AnnotatedString(
                            "Chapter ${chapter + 1}, paragraph ${paragraph + 1}. " +
                                "The lantern swung over the quay while the tide came in, and " +
                                "nobody on the boats said a word about the stranger's ledger."
                        )
                    )
                )
            }
        }
    }

    private fun context(): AnalysisContext {
        val repository = Proxy.newProxyInstance(
            BookRepository::class.java.classLoader,
            arrayOf(BookRepository::class.java)
        ) { _, method, _ ->
            // getText is a suspend fun returning Result, so its JVM name is
            // mangled (getText-<hash>) and it returns the boxed Result directly.
            if (method.name.startsWith("getText-")) Result.success(fixture)
            else error("unexpected call ${method.name}")
        } as BookRepository
        return AnalysisContext(Book.default.copy(id = bookId), db, repository)
    }

    private class FakeEngine : EmbeddingEngine {
        override val id = "invariant-v1"
        override val dimension = 3
        override suspend fun isReady() = true
        override suspend fun embed(text: String): FloatArray =
            floatArrayOf(1f, text.length.toFloat(), text.hashCode().toFloat())

        override suspend fun embedAll(texts: List<String>): List<FloatArray?> = texts.map { embed(it) }
    }

    private fun runPipeline(engine: EmbeddingEngine) = runBlocking {
        val context = context()
        ChapterDetectionStage().run(context) { }
        EmbeddingStage({ engine }, batchSize = 16).run(context) { }
    }

    private fun assertInvariants(engine: EmbeddingEngine) = runBlocking {
        val chunks = db.chunkDao.getChunks(bookId)
        assertTrue("fixture produces several chunks per book", chunks.size > 10)
        assertTrue("fixture spans several chapters", chunks.map { it.chapterIndex }.distinct().size >= 2)

        // embeddings == chunks
        assertEquals(chunks.size, db.chunkDao.countEmbeddings(bookId, engine.id))
        val stored = db.chunkDao.getEmbeddingPage(bookId, engine.id, Int.MAX_VALUE, 0L)
        assertEquals(chunks.map { it.id }.toSet(), stored.map { it.chunkId }.toSet())

        // no zero / useless vectors
        assertTrue(stored.none { Vectors.isUseless(Vectors.fromBytes(it.vector)) })

        // chunk order is monotonic in the book
        chunks.zipWithNext().forEach { (a, b) ->
            assertTrue("chapter order ${a.chapterIndex} -> ${b.chapterIndex}", b.chapterIndex >= a.chapterIndex)
            assertTrue("offsets ${a.startOffset} -> ${b.startOffset}", b.startOffset > a.startOffset)
            assertTrue("reader index ${a.readerIndex} -> ${b.readerIndex}", b.readerIndex >= a.readerIndex)
            assertTrue("ids follow book order", b.id > a.id)
            if (a.chapterIndex == b.chapterIndex) assertEquals(a.index + 1, b.index)
        }
    }

    @Test
    fun `full analysis keeps embeddings, vectors and order consistent`() {
        val engine = FakeEngine()
        runPipeline(engine)
        assertInvariants(engine)
    }

    @Test
    fun `re-analysis replaces rather than duplicates`() {
        val engine = FakeEngine()
        runPipeline(engine)
        val firstCount = runBlocking { db.chunkDao.countChunks(bookId) }
        runPipeline(engine)
        assertEquals(firstCount, runBlocking { db.chunkDao.countChunks(bookId) })
        assertInvariants(engine)
    }
}
