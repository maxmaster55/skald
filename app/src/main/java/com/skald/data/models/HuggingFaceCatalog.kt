/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.models

import androidx.annotation.StringRes
import com.skald.R
import com.skald.core.log.logE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/** A model repository on the Hub. */
data class HuggingFaceRepo(
    val id: String,
    val downloads: Long,
    val likes: Long
) {
    /** "TheBloke/Qwen-GGUF" -> "Qwen-GGUF" */
    val name: String get() = id.substringAfterLast('/')
    val owner: String get() = id.substringBefore('/')
}

/** One GGUF file inside a repository. */
data class HuggingFaceFile(
    val repoId: String,
    val fileName: String,
    val bytes: Long
) {
    /** "Qwen/Qwen2.5-0.5B-Instruct-GGUF/qwen2.5-0.5b-instruct-q4_k_m.gguf" -> "Q4_K_M" */
    val quant: String? get() = fileName.ggufQuantization()
    val downloadUrl: String get() = hfResolveUrl(repoId, fileName)
}

/**
 * A hand-picked model shown before the user types anything, so a reader who does
 * not know what to search for is not left staring at an empty screen.
 *
 * Each entry was verified against the Hub API by hand: public (not gated),
 * Apache-2.0, a single-file (not split) GGUF, and small enough for a phone.
 * They are also all models the app's deep scan can actually run — the Qwen2.5
 * pair share the exact chat template the on-device runtime uses, and SmolLM2
 * happens to speak the same ChatML format.
 */
data class HuggingFaceSuggestion(
    val repoId: String,
    val fileName: String,
    val bytes: Long,
    /** Why this model is offered here; rendered from strings.xml. */
    @StringRes val whyRes: Int,
    /** The one a new user should install first. */
    val recommended: Boolean = false
) {
    val file: HuggingFaceFile get() = HuggingFaceFile(repoId, fileName, bytes)
    val name: String get() = repoId.substringAfterLast('/')
}

private const val HF_HOST = "https://huggingface.co"

/**
 * Finds GGUF models on the Hugging Face Hub.
 *
 * The app ships two known-good models; this is the escape hatch for everything
 * else. It uses the Hub's documented public JSON API, which needs no key and no
 * scraping — the search endpoint for repositories, then the repo endpoint for
 * the list of files inside one.
 *
 * Deliberately not a general Hub client: it filters to GGUF because that is the
 * only format llama.cpp can load, and it never downloads anything itself —
 * fetching is the download service's job, so a model added here goes through the
 * same foreground-service, progress-notification and cancel path as the built-in
 * ones.
 */
@Singleton
class HuggingFaceCatalog @Inject constructor() {

    /**
     * Repositories matching [query], most-downloaded first.
     *
     * `filter=gguf` is the Hub's own tag, which is more reliable than matching on
     * the name — plenty of GGUF repos do not say "GGUF" in their title.
     */
    suspend fun search(
        query: String,
        formats: Set<ModelFormat> = ModelFormat.entries.toSet(),
        kinds: Set<ModelKind> = emptySet(),
        limit: Int = 25
    ): Result<List<HuggingFaceRepo>> = withContext(Dispatchers.IO) {
        runCatching {
            // A blank query is a browse rather than a search: the Hub returns
            // its most-downloaded models when `search` is absent, and sending an
            // empty one instead returns nothing at all.
            val term = query.trim()
                .takeIf { it.isNotEmpty() }
                ?.let { "&search=" + URLEncoder.encode(it, "UTF-8") }
                .orEmpty()
            // The Hub ANDs repeated `filter` parameters, so asking for
            // "gguf or tflite" in one call returns the repos that are both —
            // which is almost none. One call per format, merged here.
            val wanted = formats.ifEmpty { ModelFormat.entries.toSet() }
            // An empty kind set means no pipeline filter at all rather than a
            // query for models that do nothing.
            val pipelines = kinds.flatMap { it.pipelineTags }.ifEmpty { listOf("") }
            wanted.flatMap { format ->
                pipelines.map { pipeline ->
                    val tag = if (pipeline.isEmpty()) "" else "&pipeline_tag=$pipeline"
                    get(
                        "$HF_HOST/api/models?filter=${format.hubTag}$term$tag" +
                            "&sort=downloads&direction=-1&limit=$limit"
                    ).let(::parseRepos)
                }.flatten()
            }
                .distinctBy { it.id }
                .sortedByDescending { it.downloads }
                .take(limit)
        }.onFailure { logE(TAG, "search failed: ${it.message}") }
    }

    /**
     * The GGUF files in [repoId], smallest first.
     *
     * Sizes come from `?blobs=true`; when the Hub omits one the entry is still
     * returned with zero, because a missing size is not a reason to hide a file
     * the user can see on the website.
     */
    suspend fun ggufFiles(
        repoId: String,
        formats: Set<ModelFormat> = ModelFormat.entries.toSet()
    ): Result<List<HuggingFaceFile>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = get("$HF_HOST/api/models/$repoId?blobs=true")
                parseFiles(repoId, body, formats.ifEmpty { ModelFormat.entries.toSet() })
            }.onFailure { logE(TAG, "file listing failed for $repoId: ${it.message}") }
        }

    private fun get(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            // The Hub asks clients to identify themselves; an anonymous agent is
            // the first thing they rate-limit.
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${connection.responseCode} for $url")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TAG = "HuggingFaceCatalog"
        const val TIMEOUT_MS = 15_000
        const val USER_AGENT = "Skald/1.8 (Android eBook reader; +https://github.com/Acclorite/book-story)"
    }
}

// ---------------------------------------------------------------------------
// Pure parsing and selection logic, kept free of network and Android state so
// it can be unit tested. Sizes in the Hub API are JSON numbers, but a missing
// or null field must not crash the app — a dropped row beats a crash.
// ---------------------------------------------------------------------------

private val catalogJson = Json { ignoreUnknownKeys = true }

/** "model-00001-of-00003.gguf" and friends. */
private val SHARD = Regex("-\\d{5}-of-\\d{5}\\.gguf$", RegexOption.IGNORE_CASE)

/** Content of a JSON primitive, or null when absent / explicitly null / not scalar. */
private fun JsonElement?.safeContent(): String? = when (this) {
    is JsonNull, null -> null
    is JsonPrimitive -> content
    else -> null
}

/** Parse the `/api/models?search=` response into repositories. */
internal fun parseRepos(body: String): List<HuggingFaceRepo> =
    catalogJson.parseToJsonElement(body).jsonArray.mapNotNull { element ->
        if (element !is JsonObject) return@mapNotNull null
        val id = element["id"].safeContent() ?: return@mapNotNull null
        HuggingFaceRepo(
            id = id,
            downloads = element["downloads"].safeContent()?.toLongOrNull() ?: 0,
            likes = element["likes"].safeContent()?.toLongOrNull() ?: 0
        )
    }

/**
 * Parse the `/api/models/{repo}/?blobs=true` response into GGUF files, smallest
 * first. Multi-part ("model-00001-of-00003.gguf") files are dropped because the
 * app cannot merge them.
 */
internal fun parseFiles(
    repoId: String,
    body: String,
    formats: Set<ModelFormat> = ModelFormat.entries.toSet()
): List<HuggingFaceFile> {
    val siblings = catalogJson.parseToJsonElement(body)
        .jsonObject["siblings"]?.jsonArray.orEmpty()

    return siblings.mapNotNull { element ->
        if (element !is JsonObject) return@mapNotNull null
        val name = element["rfilename"].safeContent() ?: return@mapNotNull null
        if (formats.none { name.endsWith(it.extension, ignoreCase = true) }) return@mapNotNull null
        // Multi-part GGUFs need merging before llama.cpp will load them, which
        // this app cannot do — offering one would give the user a download that
        // silently fails at load time.
        if (SHARD.containsMatchIn(name)) return@mapNotNull null

        HuggingFaceFile(
            repoId = repoId,
            fileName = name,
            bytes = element["size"].safeContent()?.toLongOrNull() ?: 0L
        )
    }.sortedBy { if (it.bytes == 0L) Long.MAX_VALUE else it.bytes }
}

/**
 * Models curated for this app, shown on an empty search.
 *
 * Verified on 2026-08-18 against `api/models/{id}?blobs=true`:
 * - Qwen/Qwen2.5-0.5B-Instruct-GGUF — Apache-2.0, not gated, single-file.
 *   q4_k_m is the exact file the app ships as its fast built-in model.
 * - Qwen/Qwen2.5-1.5B-Instruct-GGUF — Apache-2.0, not gated, single-file.
 *   q4_k_m is the app's accurate built-in model.
 * - HuggingFaceTB/SmolLM2-1.7B-Instruct-GGUF — Apache-2.0, not gated,
 *   single-file, ChatML template compatible with the on-device runtime.
 *
 * Qwen2.5-3B and Qwen3 GGUF repos were checked and rejected: the 3B models sit
 * under a research-only license and Qwen's own Qwen3 GGUFs are gated.
 */
internal fun curatedSuggestions(): List<HuggingFaceSuggestion> = listOf(
    HuggingFaceSuggestion(
        repoId = "Qwen/Qwen2.5-0.5B-Instruct-GGUF",
        fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
        bytes = 491_400_032,
        whyRes = R.string.suggestion_why_qwen_05,
        recommended = true
    ),
    HuggingFaceSuggestion(
        repoId = "Qwen/Qwen2.5-1.5B-Instruct-GGUF",
        fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        bytes = 1_117_320_736,
        whyRes = R.string.suggestion_why_qwen_15
    ),
    HuggingFaceSuggestion(
        repoId = "HuggingFaceTB/SmolLM2-1.7B-Instruct-GGUF",
        fileName = "smollm2-1.7b-instruct-q4_k_m.gguf",
        bytes = 1_055_609_536,
        whyRes = R.string.suggestion_why_smollm
    )
)

/**
 * "qwen2.5-0.5b-instruct-q4_k_m.gguf" -> "Q4_K_M",
 * "Qwen2.5-0.5B-Instruct-IQ4_XS.gguf" -> "IQ4_XS", else null when the file name
 * carries no obvious quantisation.
 */
internal fun String.ggufQuantization(): String? {
    if (!endsWith(".gguf", ignoreCase = true)) return null
    val last = removeSuffix(".gguf").substringAfterLast('-')
    return if (QUANT.matches(last)) last.uppercase() else null
}

/** A resolve URL with path segments encoded, so files with odd names still fetch. */
internal fun hfResolveUrl(repoId: String, fileName: String): String {
    val id = repoId.split('/').joinToString("/") { it.urlSegment() }
    val file = fileName.urlSegment()
    return "$HF_HOST/$id/resolve/main/$file"
}

private fun String.urlSegment(): String = URLEncoder.encode(this, "UTF-8").replace("+", "%20")

private val QUANT = Regex("(?i)^(?:q|iq)\\d.*")

/**
 * A weights format the app can actually load, and the Hub tag that finds it.
 *
 * These are the two stacks already linked into the APK. Anything else on the Hub
 * — safetensors, ONNX, PyTorch — would download successfully and then fail at
 * load, so it is not offered.
 */
/**
 * The Hub pipeline tags that correspond to each job the app has.
 *
 * Embedders are split across two tags on the Hub with no consistency about
 * which one a given repo uses — `mxbai` files itself under feature-extraction,
 * `nomic` under sentence-similarity — so asking for one would silently hide
 * half of them.
 */
val ModelKind.pipelineTags: List<String>
    get() = when (this) {
        ModelKind.GENERATION -> listOf("text-generation")
        ModelKind.EMBEDDING -> listOf("feature-extraction", "sentence-similarity")
    }

enum class ModelFormat(val hubTag: String, val extension: String) {
    /** llama.cpp. Generation and GGUF embedders; CPU only on mobile GPUs. */
    GGUF("gguf", ".gguf"),

    /** A TFLite graph, which is the only format that can reach NNAPI or a GPU delegate. */
    TFLITE("tflite", ".tflite");
}
