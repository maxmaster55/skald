/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts.narration.analysis

import android.content.Context
import com.skald.core.log.logE
import com.skald.data.llm.IsolatedVulkanGenerator
import com.skald.data.llm.LlamaJni
import com.skald.domain.tts.narration.Gender
import com.skald.domain.tts.narration.Utterance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * The optional deep scan: a small on-device LLM (Qwen2.5 via llama.cpp) reads the
 * book and reports the cast and each character's gender.
 *
 * This is the slower, more accurate pass the heuristic cannot manage — it reads
 * dialogue in context rather than pattern-matching one sentence, so it catches
 * speakers named far from their lines and infers gender from how a character is
 * described, not just their first name. It runs in the background while playback
 * proceeds on the heuristic's cast, then upgrades it.
 *
 * The model file is downloaded separately (a few hundred MB); [modelFile] points
 * at it. Inference is heavy, so the book is fed in chunks and results merged.
 *
 * When [isolatedVulkan] is provided, the ENTIRE llama.cpp lifecycle (load,
 * generate/verify, free) runs in the separate :llamavk process so a driver crash
 * inside ggml's Vulkan allocator cannot take down the main app. If the isolate
 * crashes, the binder dies and future calls fall back to CPU in the main process.
 */
class LlamaCharacterAnalyzer(
    private val context: Context,
    private val modelFile: File,
    /** Sentences per prompt. Small enough to fit the model's context comfortably. */
    private val chunkSize: Int = 40,
    /**
     * Layers to offload, supplied by CharacterAnalyzerProvider. Zero is
     * CPU-only, which is also the default for direct construction: the GPU
     * path is only safe inside the isolated :llamavk process, and a caller
     * that constructs this class without an [isolatedVulkan] must never ask
     * the native side for GPU layers (see ggml-vulkan.cpp).
     */
    private val gpuLayers: Int = 0,
    /** When non-null, the ENTIRE llama.cpp lifecycle runs in the isolated :llamavk process. */
    private val isolatedVulkan: IsolatedVulkanGenerator? = null
) : CharacterAnalyzer {

    override val requiresModel = true

    private var handle: Long = 0L
    private var isolateHandleId: Long = -1L

    /**
     * Serialises the handle's lifecycle (load and free).
     *
     * This must be a coroutine Mutex rather than `synchronized`: the isolate
     * path suspends on IPC inside the critical section, and holding a JVM
     * monitor across a suspension point can deadlock the thread pool. Same
     * pattern as SherpaTtsEngine.nativeLock.
     */
    private val loadLock = Mutex()

    override suspend fun isReady(): Boolean = modelFile.exists()

    private suspend fun ensureLoaded(): Long = loadLock.withLock {
        if (handle != 0L) {
            handle
        } else if (isolateHandleId != -1L) {
            isolateHandleId  // Already loaded in the isolate
        } else if (isolatedVulkan != null) {
            // Load in isolate
            val loadedHandle = isolatedVulkan.loadModel(
                modelPath = modelFile.absolutePath,
                nCtx = N_CTX,
                nGpuLayers = gpuLayers,
                nThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 8),
                seed = 0
            ) ?: throw IllegalStateException("llama.cpp failed to load model in isolate")
            isolateHandleId = loadedHandle
            loadedHandle
        } else {
            // Local (non-isolate) path. Only ever reached with zero layers or
            // the OpenCL Adreno/Intel path — never 99 for Vulkan (see
            // CharacterAnalyzerProvider.deepScanAnalyzer).
            val created = LlamaJni.nativeInit(
                modelPath = modelFile.absolutePath,
                nCtx = N_CTX,
                nGpuLayers = gpuLayers,
                nThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 8),
                seed = 0
            )
            if (created == 0L) throw IllegalStateException("llama.cpp failed to load model")
            handle = created
            created
        }
    }

    override suspend fun analyze(
        utterances: List<Utterance>,
        onProgress: suspend (Float) -> Unit
    ): List<CharacterProfile> = withContext(Dispatchers.IO) {
        ensureLoaded()

        val profiles = LinkedHashMap<String, Gender>()

        // Capped. The uncapped version walked a million-word novel at ~10s a
        // chunk, which is hours; nothing should be able to trigger that by
        // calling the obvious-looking method. The pipeline uses verify().
        val chunks = utterances.chunked(chunkSize).take(MAX_SCAN_CHUNKS)
        chunks.forEachIndexed { index, chunk ->
            // Generation blocks natively; cancellation lands between chunks.
            coroutineContext.ensureActive()
            val prompt = buildPrompt(chunk.joinToString(" ") { it.text })
            val response = withContext(Dispatchers.IO) {
                if (isolatedVulkan != null && isolateHandleId != -1L) {
                    isolatedVulkan.generateWithHandle(isolateHandleId, prompt, MAX_PREDICT_TOKENS) ?: ""
                } else {
                    runCatching {
                        LlamaJni.nativeGenerate(handle, prompt, MAX_PREDICT_TOKENS)
                            ?.toString(Charsets.UTF_8) ?: ""
                    }.onFailure { logE(TAG, "generation failed: ${it.message}") }
                        .getOrDefault("")
                }
            }
            parse(response).forEach { (name, gender) ->
                // Keep the first confident gender; don't let a later "unknown"
                // overwrite a known one.
                val existing = profiles[name]
                if (existing == null || existing == Gender.UNKNOWN) profiles[name] = gender
            }
            onProgress((index + 1f) / chunks.size)
        }

        profiles.map { (name, gender) ->
            CharacterProfile(name = name, gender = gender, source = AnalysisSource.MODEL)
        }
    }

    /**
     * Judge a shortlist instead of re-reading the book.
     *
     * Batched because a 0.5B model loses the thread on a long list, and because
     * a short prompt with a pinned output shape is the only way one this size
     * stays parseable. Anything it fails to answer for is dropped by the caller
     * rather than guessed at here.
     */
    override suspend fun verify(
        candidates: List<CharacterCandidate>,
        onProgress: suspend (Float) -> Unit
    ): List<CharacterProfile> = withContext(Dispatchers.IO) {
        if (candidates.isEmpty()) return@withContext emptyList()
        ensureLoaded()

        val verified = mutableListOf<CharacterProfile>()
        val batches = candidates.chunked(VERIFY_BATCH)

        batches.forEachIndexed { index, batch ->
            coroutineContext.ensureActive()
            val response = if (isolatedVulkan != null && isolateHandleId != -1L) {
                isolatedVulkan.generateWithHandle(isolateHandleId, buildVerifyPrompt(batch), VERIFY_MAX_TOKENS) ?: ""
            } else {
                runCatching {
                    LlamaJni.nativeGenerate(handle, buildVerifyPrompt(batch), VERIFY_MAX_TOKENS)
                        ?.toString(Charsets.UTF_8) ?: ""
                }.onFailure { logE(TAG, "verify failed: ${it.message}") }
                    .getOrDefault("")
            }

            val answers = parseCharacterVerdicts(response)
            batch.forEach { candidate ->
                val verdict = answers[candidate.name.lowercase()] ?: return@forEach
                if (verdict.isCharacter) {
                    verified.add(
                        CharacterProfile(
                            name = candidate.name,
                            gender = verdict.gender,
                            source = AnalysisSource.MODEL
                        )
                    )
                }
            }
            onProgress((index + 1f) / batches.size)
        }

        verified
    }

    private fun buildVerifyPrompt(batch: List<CharacterCandidate>): String {
        val list = batch.joinToString("\n") { candidate ->
            val sample = candidate.sample.take(MAX_SAMPLE_CHARS).replace('\n', ' ')
            "${candidate.name} — spoke ${candidate.linesSpoken} lines, e.g. \"$sample\""
        }
        val instruction = buildString {
            append("These names were extracted from a novel. For each, say whether it is ")
            append("a PERSON (a character) or NOT a person (a title, place, object or ")
            append("ordinary word), and the person's gender.\n")
            append("Output only lines of `Name | yes/no | male/female/unknown`.\n\n")
            append("Example input:\n")
            append("Tom — spoke 40 lines, e.g. \"I won't go.\"\n")
            append("The Academy — spoke 3 lines, e.g. \"Classes begin.\"\n")
            append("Example output:\n")
            append("Tom | yes | male\n")
            append("The Academy | no | unknown\n\n")
            append("Input:\n")
            append(list)
        }
        return "<|im_start|>system\nYou decide whether a name refers to a person." +
            "<|im_end|>\n<|im_start|>user\n$instruction<|im_end|>\n<|im_start|>assistant\n"
    }

    override fun close() {
        // The interface declares a non-suspend close(), but freeing the
        // isolate handle is an IPC round-trip. runBlocking is safe here: the
        // caller is the analysis service's background job, and the free is
        // bounded by the IPC timeout. It also serialises against any load
        // still in flight via the same lock ensureLoaded() holds.
        runBlocking {
            loadLock.withLock {
                if (isolatedVulkan != null && isolateHandleId != -1L) {
                    isolatedVulkan.freeHandle(isolateHandleId)
                    isolateHandleId = -1L
                }
                if (handle != 0L) {
                    LlamaJni.nativeFree(handle)
                    handle = 0L
                }
            }
        }
    }

    /**
     * Qwen2.5-Instruct only follows instructions when the prompt is wrapped in
     * its ChatML template; fed raw text it just continues it, which is why an
     * un-templated prompt made the model echo the format header. A one-shot
     * example pins the output format for a model this small.
     */
    private fun buildPrompt(passage: String): String {
        val instruction = buildString {
            append("List each character who SPEAKS in the passage and their gender ")
            append("(male, female, or unknown). Output only lines of `Name | gender`, ")
            append("nothing else.\n\n")
            append("Example passage:\n")
            append("\"I won't,\" said Tom. Mary laughed. \"You always say that,\" she replied.\n")
            append("Example output:\n")
            append("Tom | male\n")
            append("Mary | female\n\n")
            append("Passage:\n")
            append(passage.take(MAX_PASSAGE_CHARS))
        }
        return "<|im_start|>system\nYou extract character names and genders from prose." +
            "<|im_end|>\n<|im_start|>user\n$instruction<|im_end|>\n<|im_start|>assistant\n"
    }

    /**
     * Find every `Name | gender` pair anywhere in the response with one regex,
     * rather than trusting the model to put each on its own clean line. Names are
     * one or two capitalised words; the format's own words are rejected.
     */
    private fun parse(response: String): List<Pair<String, Gender>> =
        PAIR.findAll(response)
            .mapNotNull { match ->
                val name = match.groupValues[1].trim().trim('.', ',', '*').trim()
                if (name.isEmpty() || name.lowercase() in NON_CHARACTER_WORDS) return@mapNotNull null
                name to genderOf(match.groupValues[2])
            }
            .distinctBy { it.first }
            .toList()

    private companion object {
        const val TAG = "LlamaCharacterAnalyzer"

        val NON_CHARACTER_WORDS = setOf(
            "name", "character", "characters", "gender", "male", "female",
            "unknown", "narrator", "output", "example", "passage", "none"
        )

        /**
         * Output is a few short `Name | gender` lines. Anything beyond that is the
         * model rambling — the old 1024-token budget let it run to the context
         * limit every chunk, which is what made a deep scan take an hour.
         */
        const val MAX_PREDICT_TOKENS = 80

        /** Prompt (3000 chars ≈ 1k tokens) plus a capped answer. */
        const val N_CTX = 2048

        /** `Name` (1-2 capitalised words) then a separator then a gender word. */
        val PAIR = Regex(
            "([A-Z][A-Za-z'\\-]+(?: [A-Z][A-Za-z'\\-]+)?)\\s*[|:\\-]\\s*" +
                "(?i:(male|female|unknown))"
        )
        const val MAX_PASSAGE_CHARS = 3000

        /** Names per verification prompt. More than this and a 0.5B model drifts. */
        const val VERIFY_BATCH = 15

        /** ~15 short verdict lines. */
        const val VERIFY_MAX_TOKENS = 200

        const val MAX_SAMPLE_CHARS = 90

        /** Ceiling on the legacy whole-book scan so it cannot run for hours. */
        const val MAX_SCAN_CHUNKS = 24

    }
}

internal data class Verdict(val isCharacter: Boolean, val gender: Gender)

/**
 * Read `Name | yes/no | gender` verdicts out of a model response.
 *
 * Regex over the whole response rather than line-by-line parsing, because a
 * small model prefixes chatter ("Sure, here are the results:") often enough that
 * trusting line positions loses answers. Keyed by lowercase name so the model's
 * casing does not have to match the candidate's.
 */
internal fun parseCharacterVerdicts(response: String): Map<String, Verdict> =
    VERDICT.findAll(response).associate { match ->
        val name = match.groupValues[1].trim().trim('.', ',', '*').trim()
        name.lowercase() to Verdict(
            isCharacter = match.groupValues[2].startsWith("y", ignoreCase = true),
            gender = genderOf(match.groupValues[3])
        )
    }

internal fun genderOf(raw: String): Gender = when {
    raw.contains("female", ignoreCase = true) -> Gender.FEMALE
    raw.contains("male", ignoreCase = true) -> Gender.MALE
    else -> Gender.UNKNOWN
}

/** `Name | yes/no | gender`. */
private val VERDICT = Regex(
    "([A-Za-z][A-Za-z'\\- ]{0,40}?)\\s*[|]\\s*(yes|no)\\s*[|]\\s*(male|female|unknown)",
    RegexOption.IGNORE_CASE
)
