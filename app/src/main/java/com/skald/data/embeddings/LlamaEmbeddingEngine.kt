/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.embeddings

import com.skald.core.log.logE
import com.skald.data.llm.LlamaJni
import com.skald.data.llm.IsolatedVulkanGenerator
import com.skald.domain.analysis.EmbeddingEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Semantic embeddings from a Hugging Face GGUF embedding model running on the
 * llama.cpp build the app already ships — no second inference runtime, no new
 * native dependency, and the same [LlamaJni] the deep scan and QA use.
 *
 * The model is bge-small-en-v1.5, quantised Q8_0 by ggml-org: 384 dimensions,
 * roughly 36 MB on disk, and strong on MTEB retrieval benchmarks for its size —
 * a genuinely phone-sized embedder. It is a BERT-style encoder, so [LlamaJni]
 * routes it through llama_encode() and reads the pooled sequence embedding.
 *
 * bge v1.5 trains on a query-side instruction and a bare passage, and getting
 * that wrong quietly halves retrieval quality: the query is prefixed here,
 * stored passages are not.
 */
class LlamaEmbeddingEngine(
    private val modelFile: File,
    /**
     * Identifies the model *and* its version, and is stored beside every vector.
     * It has to come from the caller now that more than one model can be
     * selected — hardcoding it would make two different embedders claim each
     * other's vectors and silently return nonsense.
     */
    override val id: String = "bge-small-en-v1.5-q8",
    override var dimension: Int = 384,
    /**
     * Zero when the user has turned GPU offload off. Vulkan is supplied through
     * [isolatedVulkan]; this value is only for the proven in-process OpenCL
     * path. EmbeddingEngineProvider supplies it via
     * CharacterAnalyzerProvider.gpuLayers(isolateAware=false).
     */
    private val gpuLayers: Int = 0,
    /** Non-null only when the isolated process has proven Vulkan usable. */
    private val isolatedVulkan: IsolatedVulkanGenerator? = null
) : EmbeddingEngine {
    override val requiresModel: Boolean = true

    /**
     * llama.cpp owns one native context per handle and two concurrent embeds on
     * it crash rather than queue, so calls are serialised — the same rule the
     * generation path already lives by. The model loads on first use and can be
     * [release]d to hand the memory back (the deep scan's own handle is a
     * separate nativeInit, so the two never share a context).
     */
    private val mutex = Mutex()
    private var handle: Long = 0L
    private var isolatedHandle: Long = 0L
    private var isolatedDisabled = false

    /** Set by [close]; guarded by [mutex]. A closed engine never reloads its model. */
    private var closed = false

    override suspend fun isReady(): Boolean = modelFile.exists()

    override suspend fun embedQuery(text: String): FloatArray = embedText(queryPrefix() + text)

    override suspend fun embedDocument(text: String): FloatArray =
        embedText(documentPrefix() + text)

    override suspend fun embed(text: String): FloatArray = embedDocument(text)

    private suspend fun embedText(rawText: String): FloatArray = withContext(Dispatchers.IO) {
        // A chunk longer than the context window makes llama.cpp fail the whole
        // call, and a failed call used to be stored as a zero vector. Clipping
        // keeps the start of the passage, which is what the embedding is
        // dominated by anyway, and the prefix (also at the start) survives.
        val text = if (rawText.length > MAX_INPUT_CHARS) rawText.take(MAX_INPUT_CHARS) else rawText
        mutex.withLock {
            if (closed) throw EmbeddingFailedException("Embedding engine $id was closed")
            try {
                val remote = if (!isolatedDisabled && isolatedVulkan != null) {
                    val remoteHandle = ensureIsolatedLoaded()
                    remoteHandle?.let { isolatedVulkan.embedWithHandle(it, text) }
                } else {
                    null
                }
                if (remote != null) {
                    try {
                        checkedVector(remote)
                    } catch (failure: IllegalStateException) {
                        // A non-null IPC result can still be malformed (for
                        // example after a backend/driver returned a truncated
                        // tensor). Disable Vulkan for this engine and retry the
                        // same text through the local CPU context.
                        disableIsolate()
                        logE(TAG, "Invalid isolated embedding; retrying on CPU: ${failure.message}")
                        embedCpu(text)
                    }
                } else {
                    if (isolatedVulkan != null && !isolatedDisabled) {
                        // A failed/timed-out isolate request is never retried on
                        // the next chunk. The service may still be finishing the
                        // native call; its per-handle lock makes the async free
                        // wait for that call before releasing the context.
                        isolatedDisabled = true
                        val stale = isolatedHandle
                        isolatedHandle = 0L
                        if (stale != 0L) isolatedVulkan.freeHandleAsync(stale)
                    }
                    embedCpu(text)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                // Throw rather than return zeros: see EmbeddingFailedException.
                logE(TAG, "Embedding failed: ${failure.message}")
                throw EmbeddingFailedException("Embedding failed: ${failure.message}", failure)
            }
        }
    }

    private fun queryPrefix(): String = if (id.contains("nomic", ignoreCase = true)) {
        NOMIC_QUERY_PREFIX
    } else {
        QUERY_INSTRUCTION
    }

    private fun documentPrefix(): String = if (id.contains("nomic", ignoreCase = true)) {
        NOMIC_DOCUMENT_PREFIX
    } else {
        ""
    }

    private fun checkedVector(vector: FloatArray): FloatArray {
        if (vector.isEmpty()) throw IllegalStateException("llama.cpp returned an empty embedding")
        if (dimension > 0 && vector.size != dimension) {
            throw IllegalStateException("embedding dimension ${vector.size} != expected $dimension")
        }
        if (dimension == 0) dimension = vector.size
        return vector
    }

    private fun disableIsolate() {
        isolatedDisabled = true
        val stale = isolatedHandle
        isolatedHandle = 0L
        if (stale != 0L) isolatedVulkan?.freeHandleAsync(stale)
    }

    private suspend fun embedCpu(text: String): FloatArray {
        val engine = ensureLoaded()
        return checkedVector(
            LlamaJni.nativeEmbed(engine, text)
                ?: throw IllegalStateException("llama.cpp failed to embed")
        )
    }

    private suspend fun ensureIsolatedLoaded(): Long? {
        if (isolatedHandle != 0L) return isolatedHandle
        val isolate = isolatedVulkan ?: return null
        val loaded = isolate.loadModel(
            modelPath = modelFile.absolutePath,
            nCtx = N_CTX,
            nGpuLayers = 99,
            nThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 8),
            seed = 0
        )
        if (loaded == null) {
            isolatedDisabled = true
            return null
        }
        isolatedHandle = loaded
        return loaded
    }

    private suspend fun ensureLoaded(): Long = withContext(Dispatchers.IO) {
        synchronized(this@LlamaEmbeddingEngine) {
            if (handle != 0L) return@withContext handle
            if (!LlamaJni.available) throw IllegalStateException("llama.cpp is unavailable")
            val created = LlamaJni.nativeInit(
                modelPath = modelFile.absolutePath,
                nCtx = N_CTX,
                nGpuLayers = gpuLayers,
                nThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 8),
                seed = 0
            )
            if (created == 0L) throw IllegalStateException("llama.cpp failed to load embedding model")
            handle = created
            created
        }
    }

    /**
     * Hands the model's native memory back. The next embed reloads it.
     *
     * Takes the same [mutex] as [embedText]: freeing the context while
     * nativeEmbed is still running on it is a use-after-free SIGSEGV (a GPU
     * toggle or model switch during indexing did exactly that), so this waits
     * for the in-flight embed. The wait is bounded by one chunk's embed.
     */
    fun release() {
        runBlocking { mutex.withLock { freeLocked() } }
    }

    private fun freeLocked() {
        synchronized(this) {
            val remote = isolatedHandle
            isolatedHandle = 0L
            if (remote != 0L) isolatedVulkan?.freeHandleAsync(remote)
            if (handle != 0L) {
                LlamaJni.nativeFree(handle)
                handle = 0L
            }
        }
    }

    /**
     * Final release. Unlike [release], later embeds fail instead of quietly
     * reloading the model, so a caller still holding a discarded engine cannot
     * resurrect a native context nobody will ever free.
     */
    override fun close() {
        runBlocking {
            mutex.withLock {
                closed = true
                freeLocked()
            }
        }
    }

    companion object {
        private const val TAG = "LlamaEmbedding"

        /** Filename under the app's `models` directory once downloaded. */
        const val MODEL_FILE = "bge-small-en-v1.5-q8_0.gguf"

        const val MODEL_URL =
            "https://huggingface.co/ggml-org/bge-small-en-v1.5-Q8_0-GGUF/" +
                "resolve/main/bge-small-en-v1.5-q8_0.gguf"

        /** Roughly 36 MB — small enough to offer over mobile data. */
        const val MODEL_BYTES = 36_000_000L

        /**
         * bge v1.5's query instruction. Documents are embedded bare.
         */
        const val QUERY_INSTRUCTION = "Represent this sentence for searching relevant passages: "

        /** Nomic Embed v1.5's retrieval prefixes. */
        const val NOMIC_QUERY_PREFIX = "search_query: "
        const val NOMIC_DOCUMENT_PREFIX = "search_document: "

        /** bge-small-en-v1.5's training context is 512 tokens; chunks fit easily. */
        const val N_CTX = 512

        /**
         * Character cap that keeps input inside [N_CTX] tokens. English averages
         * ~4 chars per token; 3 per token leaves headroom for numerals and
         * punctuation-heavy text without tokenising twice.
         */
        const val MAX_INPUT_CHARS = 1400
    }
}
