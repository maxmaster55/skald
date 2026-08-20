/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

/**
 * A downloadable LLM for the deep character scan.
 *
 * All models are Qwen2.5-Instruct in GGUF form, so they share one chat template,
 * one tokenizer and one on-device runtime (llama.cpp). The two entries differ
 * only in size: 0.5B is fast enough to read a whole book in the background, 1.5B
 * is slower but attributes dialogue more reliably. Q4_K_M keeps both small
 * enough for phone storage and fits the Vulkan GPU backend comfortably.
 */
enum class DeepScanModel(
    val id: String,
    val displayName: String,
    val fileName: String,
    val url: String,
    val bytes: Long,
    val description: String
) {
    QWEN_0_5(
        id = "qwen2.5-0.5b-q4-k-m",
        displayName = "Qwen 2.5 0.5B (fast)",
        fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
        url = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/" +
            "qwen2.5-0.5b-instruct-q4_k_m.gguf",
        bytes = 491_000_000,
        description = "Fastest option; good speaker and gender accuracy."
    ),
    QWEN_1_5(
        id = "qwen2.5-1.5b-q4-k-m",
        displayName = "Qwen 2.5 1.5B (accurate)",
        fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        url = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/" +
            "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        bytes = 1_120_000_000,
        description = "Most accurate cast attribution; slower and larger."
    ),

    /**
     * The same Qwen 0.5B, packaged for LiteRT-LM instead of llama.cpp, which is
     * the only way generation reaches the GPU on a Mali device: llama.cpp's
     * Vulkan backend requires 1.2 against a GPU reporting 1.1, and its OpenCL
     * backend exits the process on any vendor outside its Adreno/Intel
     * allowlist. Verified downloadable without a token, unlike the Gemma
     * bundles in the same collection.
     */
    QWEN_0_5_GPU(
        id = "qwen2.5-0.5b-litertlm-q8",
        displayName = "Qwen 2.5 0.5B (GPU)",
        fileName = "Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
        url = "https://huggingface.co/litert-community/Qwen2.5-0.5B-Instruct/resolve/main/" +
            "Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
        bytes = 546_660_344,
        description = "Runs on the GPU where the device allows it. 64-bit devices only."
    );

    companion object {
        fun fromId(id: String): DeepScanModel =
            entries.firstOrNull { it.id == id } ?: DEFAULT

        val DEFAULT: DeepScanModel = QWEN_0_5
    }

    /** The uniform form everything downstream works in. */
    fun toLlmModel(): com.skald.data.models.LlmModel = com.skald.data.models.LlmModel(
        id = id,
        displayName = displayName,
        fileName = fileName,
        url = url,
        bytes = bytes,
        description = description,
        userAdded = false
    )
}
