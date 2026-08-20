/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.embeddings

import com.skald.core.log.logE
import com.skald.data.llm.LlamaJni
import com.skald.domain.analysis.EmbeddingEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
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
    override val dimension: Int = 384,
    /**
     * Zero when the user has turned GPU offload off. Defaults to CPU: this
     * engine has no isolated-process path, so a bare construction must never
     * request GPU layers that could resolve to Vulkan in the main process
     * (see ggml-vulkan.cpp). EmbeddingEngineProvider supplies the value via
     * CharacterAnalyzerProvider.gpuLayers(isolateAware=false).
     */
    private val gpuLayers: Int = 0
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

    override suspend fun isReady(): Boolean = modelFile.exists()

    override suspend fun embedQuery(text: String): FloatArray = embed(QUERY_INSTRUCTION + text)

    override suspend fun embed(text: String): FloatArray = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val engine = ensureLoaded()
                LlamaJni.nativeEmbed(engine, text)
                    ?: throw IllegalStateException("llama.cpp failed to embed")
            }.getOrElse {
                logE(TAG, "Embedding failed, returning a zero vector: ${it.message}")
                FloatArray(dimension)
            }
        }
    }

    private suspend fun ensureLoaded(): Long = withContext(Dispatchers.IO) {
        synchronized(this@LlamaEmbeddingEngine) {
            if (handle != 0L) return@withContext handle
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

    /** Hands the model's native memory back. The next embed reloads it. */
    fun release() {
        synchronized(this) {
            if (handle != 0L) {
                LlamaJni.nativeFree(handle)
                handle = 0L
            }
        }
    }

    override fun close() = release()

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

        /** bge-small-en-v1.5's training context is 512 tokens; chunks fit easily. */
        const val N_CTX = 512
    }
}