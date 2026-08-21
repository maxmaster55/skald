/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.embeddings

/**
 * The embedder used for semantic search, chosen by the user.
 *
 * The choice that matters is quality against size, and [BUILT_IN] is a real
 * option rather than a degraded fallback: it needs no download, works the moment
 * a book finishes importing, and matches on words and word fragments. What it
 * cannot do is connect "church" to "cathedral", which is the entire reason to
 * download one of the others.
 *
 * All three index the same chunks. Switching re-indexes in the background
 * because vectors are stored under the engine's own [EmbeddingEngine.id], so a
 * change invalidates exactly its own rows and nothing else.
 */
enum class EmbeddingModel(
    val id: String,
    val displayName: String,
    val description: String,
    /** Null for the built-in engine, which is code rather than a file. */
    val fileName: String?,
    val url: String?,
    val bytes: Long,
    val dimension: Int,
    /** Which inference stack loads this file — it decides what hardware can run it. */
    val runtime: EmbeddingRuntime = EmbeddingRuntime.LLAMA
) {
    BUILT_IN(
        id = "hash-v1-256",
        displayName = "Built-in (no download)",
        description = "Matches words and fragments. Instant, offline, no storage.",
        fileName = null,
        url = null,
        bytes = 0,
        dimension = 256,
        runtime = EmbeddingRuntime.BUILT_IN
    ),

    BGE_SMALL(
        id = "bge-small-en-v1.5-q8",
        displayName = "BGE Small (recommended)",
        description = "Matches by meaning. 36 MB, fast enough for a whole novel.",
        fileName = "bge-small-en-v1.5-q8_0.gguf",
        url = "https://huggingface.co/CompendiumLabs/bge-small-en-v1.5-gguf/resolve/main/" +
            "bge-small-en-v1.5-q8_0.gguf",
        bytes = 36_806_944,
        dimension = 384
    ),

    BGE_BASE(
        id = "bge-base-en-v1.5-q8",
        displayName = "BGE Base (most accurate)",
        description = "Noticeably better retrieval. 118 MB and slower to index.",
        fileName = "bge-base-en-v1.5-q8_0.gguf",
        url = "https://huggingface.co/CompendiumLabs/bge-base-en-v1.5-gguf/resolve/main/" +
            "bge-base-en-v1.5-q8_0.gguf",
        bytes = 117_974_304,
        dimension = 768
    ),

    MINILM_L6_TFLITE_NNAPI(
        id = "minilm-l6-v2-tflite-nnapi",
        displayName = "MiniLM-L6 (NPU via NNAPI)",
        description = "384-dim sentence encoder, ~23 MB. Runs on NPU via NNAPI delegate — actual delegation reported honestly.",
        fileName = "sentence_transformer.tflite",
        url = "https://huggingface.co/Madhur-Prakash-Mangal/all-MiniLM-L6-v2-tflite/resolve/main/sentence_transformer.tflite",
        bytes = 22_793_792L,
        dimension = 384,
        runtime = EmbeddingRuntime.TFLITE
    ),

    // The two entries below are the same encoder as above in the numeric formats
    // an NPU can actually take. Vendor NNAPI drivers are built around fp16 and
    // int8 tensors, and a driver handed fp32 weights either refuses the graph or
    // splits it so finely that the copies cost more than the acceleration saves
    // — which is what the fp32 export above measured on this class of hardware.
    // Both are offered because which one wins is a property of the driver, and
    // the only way to find out is to run them.

    MINILM_L6_TFLITE_FP16(
        id = "minilm-l6-v2-tflite-fp16",
        displayName = "MiniLM-L6 fp16 (NPU)",
        description = "Half-precision, the format NPUs are built for. 45 MB, 384 dimensions.",
        fileName = "all-MiniLM-L6-v2-fp16.tflite",
        url = "https://huggingface.co/NeuML/all-MiniLM-L6-v2-litert/resolve/main/" +
            "all-MiniLM-L6-v2-fp16.tflite",
        bytes = 45_469_072L,
        dimension = 384,
        runtime = EmbeddingRuntime.TFLITE
    ),

    MINILM_L6_TFLITE_INT8(
        id = "minilm-l6-v2-tflite-int8",
        displayName = "MiniLM-L6 int8 (NPU)",
        description = "Eight-bit weights — smallest and the easiest for a driver to take. 24 MB.",
        fileName = "all-MiniLM-L6-v2-int8.tflite",
        url = "https://huggingface.co/NeuML/all-MiniLM-L6-v2-litert/resolve/main/" +
            "all-MiniLM-L6-v2-int8.tflite",
        bytes = 23_719_920L,
        dimension = 384,
        runtime = EmbeddingRuntime.TFLITE
    ),

    // The two MediaPipe embedders below carry their tokenizer inside the file's
    // metadata. That is the whole reason to prefer them: the MiniLM entry above
    // needs a hand-written WordPiece tokenizer and a bundled vocab.txt kept in
    // step with it, and a tokenizer that silently drifts from its model produces
    // embeddings that are wrong rather than absent.

    USE_LITE(
        id = "use-lite-v1",
        displayName = "Universal Sentence Encoder (GPU)",
        description = "Small and quick at 6 MB. Coarser matching — 100 dimensions.",
        fileName = "universal_sentence_encoder.tflite",
        url = "https://storage.googleapis.com/mediapipe-models/text_embedder/" +
            "universal_sentence_encoder/float32/latest/universal_sentence_encoder.tflite",
        bytes = 6_120_274L,
        dimension = 100,
        runtime = EmbeddingRuntime.MEDIAPIPE
    ),

    MOBILE_BERT(
        id = "mobilebert-embedder-v1",
        displayName = "MobileBERT (GPU)",
        description = "512 dimensions and a real transformer. 26 MB.",
        fileName = "bert_embedder.tflite",
        url = "https://storage.googleapis.com/mediapipe-models/text_embedder/" +
            "bert_embedder/float32/latest/bert_embedder.tflite",
        bytes = 26_142_232L,
        dimension = 512,
        runtime = EmbeddingRuntime.MEDIAPIPE
    );

    val requiresDownload: Boolean get() = fileName != null

    /** Every piece of hardware this model can run on. */
    val accelerators: Set<Accelerator> get() = runtime.accelerators

    companion object {
        val DEFAULT: EmbeddingModel = BGE_SMALL

        fun fromId(id: String): EmbeddingModel = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

/**
 * The stack that loads a model file, and therefore the hardware it can reach.
 *
 * Capability is a property of the runtime, not of the device or the weights —
 * which is why it is answered here rather than probed. llama.cpp has no NPU
 * backend at all, and both of its GPU backends are unreachable for embeddings:
 * the Vulkan path runs only inside the isolated :llamavk process, while the
 * OpenCL path is used only after the shared allocation probe has approved it.
 * MediaPipe's task library exposes a GPU delegate but no NNAPI one. Only a raw
 * TFLite interpreter can reach all three.
 *
 * This says what is *possible*. Whether an accelerator is actually faster than
 * the CPU is a separate question, and one the engines answer by timing it.
 */
enum class EmbeddingRuntime(val accelerators: Set<Accelerator>) {
    /** Pure Kotlin hashing — no model, and nothing to choose. */
    BUILT_IN(emptySet()),

    /** GGUF through llama.cpp; Vulkan is isolated from the main process. */
    LLAMA(setOf(Accelerator.CPU, Accelerator.GPU)),

    /** MediaPipe's TextEmbedder task: CPU or its own GPU delegate. */
    MEDIAPIPE(setOf(Accelerator.CPU, Accelerator.GPU)),

    /** A raw TFLite interpreter, which reaches NNAPI and the GPU delegate alike. */
    TFLITE(setOf(Accelerator.CPU, Accelerator.NPU, Accelerator.GPU));
}

/**
 * A piece of hardware a model can run on.
 *
 * Ordered worst-to-best only in the sense of what is interesting to show; every
 * model that runs at all runs on [CPU], so a CPU tag alone is a statement that
 * nothing else is available rather than a missing value.
 */
enum class Accelerator { CPU, GPU, NPU }
