/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts.narration.analysis

import android.content.Context
import com.skald.core.log.logD
import com.skald.core.log.logE
import com.skald.data.llm.IsolatedVulkanGenerator
import com.skald.data.llm.LlamaJni
import com.skald.domain.decision.Decision
import com.skald.domain.decision.Decisions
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
    private val isolatedVulkan: IsolatedVulkanGenerator? = null,
    /**
     * Judge each candidate with one forward-pass decision instead of the batched
     * generate-and-parse. Off by default so direct construction keeps the old
     * behaviour; the provider turns it on from the fast-decisions preference.
     */
    private val useDecisions: Boolean = false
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

        if (useDecisions) verifyByDecision(candidates, onProgress)
        else verifyByGeneration(candidates, onProgress)
    }

    /**
     * One forward pass per candidate: the model never writes text, so there is
     * nothing to mis-parse and no batch for a 0.5B model to lose the thread in.
     * If any candidate yields no decision (native failure, or an old library
     * without nativeDecide) the remaining candidates are handed to the
     * generate-based path rather than dropped.
     */
    private suspend fun verifyByDecision(
        candidates: List<CharacterCandidate>,
        onProgress: suspend (Float) -> Unit
    ): List<CharacterProfile> {
        val started = System.currentTimeMillis()
        val verified = mutableListOf<CharacterProfile>()
        val labels = Decisions.labels(CharacterKind.entries.size).toTypedArray()
        var decided = 0

        for ((index, candidate) in candidates.withIndex()) {
            coroutineContext.ensureActive()
            val prompt = buildDecisionPrompt(candidate)
            val scores: FloatArray? = if (isolatedVulkan != null && isolateHandleId != -1L) {
                isolatedVulkan.decideWithHandle(isolateHandleId, prompt, labels)
            } else {
                try {
                    LlamaJni.nativeDecide(handle, prompt, labels)
                } catch (e: Throwable) {
                    // UnsatisfiedLinkError on an old .so is an Error, not an Exception.
                    logE(TAG, "decide failed: ${e.message}")
                    null
                }
            }
            val decision = Decisions.decide(CharacterKind.entries.toList(), scores)
            if (decision == null) {
                logD(TAG, "verify: no decision for \"${candidate.name}\", falling back to generation for the rest")
                verified += verifyByGeneration(candidates.drop(index)) { inner ->
                    onProgress((index + inner * (candidates.size - index)) / candidates.size)
                }
                return verified
            }
            decided++
            val verdict = verdictFromDecision(decision)
            if (verdict != null) {
                verified.add(
                    CharacterProfile(
                        name = candidate.name,
                        gender = verdict.gender,
                        source = AnalysisSource.MODEL,
                        isCharacter = verdict.isCharacter
                    )
                )
            }
            onProgress((index + 1f) / candidates.size)
        }

        logD(TAG, "verify: decided $decided/${candidates.size} candidates in ${System.currentTimeMillis() - started}ms, ${verified.size} kept")
        return verified
    }

    private fun buildDecisionPrompt(candidate: CharacterCandidate): String {
        val sample = candidate.sample.take(MAX_SAMPLE_CHARS).replace('\n', ' ')
        val state = "Name: ${candidate.name}\n" +
            "Lines spoken: ${candidate.linesSpoken}\n" +
            "Sample line: \"$sample\""
        val question = "Who or what is \"${candidate.name}\" in this novel?"
        return Decisions.chatMl(
            "You decide whether a name extracted from a novel refers to a person.",
            Decisions.choicePrompt(state, question, CharacterKind.entries.map { it.description })
        )
    }

    private suspend fun verifyByGeneration(
        candidates: List<CharacterCandidate>,
        onProgress: suspend (Float) -> Unit
    ): List<CharacterProfile> {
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
                val verdict = answers[verdictKey(candidate.name)] ?: return@forEach
                verified.add(
                    CharacterProfile(
                        name = candidate.name,
                        gender = verdict.gender,
                        source = AnalysisSource.MODEL,
                        isCharacter = verdict.isCharacter
                    )
                )
            }
            onProgress((index + 1f) / batches.size)
        }

        return verified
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

/**
 * The answers offered to the model for each candidate, in label order (A, B, C,
 * D). The order is part of the contract with [verdictFromDecision].
 */
internal enum class CharacterKind(val description: String, val isPerson: Boolean, val gender: Gender) {
    MALE("a male character (a person)", true, Gender.MALE),
    FEMALE("a female character (a person)", true, Gender.FEMALE),
    UNCLEAR("a character (a person) whose gender is unclear", true, Gender.UNKNOWN),
    NOT_PERSON("not a person \u2014 a title, place, group, object or ordinary word", false, Gender.UNKNOWN)
}

/**
 * Collapse a decision over [CharacterKind] into a verdict.
 *
 * "Is it a person" is judged on the summed probability of the three person
 * options, because a model torn between male and female is still sure it is a
 * person and splitting that vote would wrongly reject it. Gender is only trusted
 * when the winning person option holds at least [GENDER_CONFIDENCE] of the
 * person mass; otherwise it stays UNKNOWN and the heuristic or voice default
 * decides. Null when the decision has no person options at all.
 */
internal fun verdictFromDecision(decision: Decision<CharacterKind>): Verdict? {
    val people = decision.options.indices.filter { decision.options[it].isPerson }
    if (people.isEmpty()) return null
    val personMass = people.sumOf { decision.probabilities[it].toDouble() }
    val bestPerson = people.maxBy { decision.probabilities[it] }
    // Mass alone, deliberately not "did a person option win": male 0.3,
    // female 0.3, not-a-person 0.4 is a person whose gender the model is
    // unsure of, not a non-person.
    if (personMass < PERSON_THRESHOLD) {
        return Verdict(isCharacter = false, gender = Gender.UNKNOWN)
    }
    val share = decision.probabilities[bestPerson] / personMass
    val gender = if (share >= GENDER_CONFIDENCE) decision.options[bestPerson].gender else Gender.UNKNOWN
    return Verdict(isCharacter = true, gender = gender)
}

private const val PERSON_THRESHOLD = 0.5
private const val GENDER_CONFIDENCE = 0.6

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
        verdictKey(name) to Verdict(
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
    // Any letter, not just ASCII, and periods: "Zoë" and "Mr. Darcy" were
    // unmatchable, so the model's answer for them was lost and the name read
    // as rejected.
    "(\\p{L}[\\p{L}'.\\- ]{0,40}?)\\s*[|]\\s*(yes|no)\\s*[|]\\s*(male|female|unknown)",
    RegexOption.IGNORE_CASE
)

/**
 * How a name is compared between the candidate list and the model's answer:
 * case, periods and repeated spaces ignored, since candidates are normalised
 * ("Mr Darcy") while a model echoes the book's spelling ("Mr. Darcy").
 */
internal fun verdictKey(name: String): String =
    name.lowercase().replace(".", "").replace(Regex("\\s+"), " ").trim()
