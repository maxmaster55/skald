/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.models

import com.skald.core.log.logE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
    val downloadUrl: String get() = "$HF_HOST/$repoId/resolve/main/$fileName"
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

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Repositories matching [query], most-downloaded first.
     *
     * `filter=gguf` is the Hub's own tag, which is more reliable than matching on
     * the name — plenty of GGUF repos do not say "GGUF" in their title.
     */
    suspend fun search(query: String, limit: Int = 25): Result<List<HuggingFaceRepo>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val encoded = URLEncoder.encode(query.trim(), "UTF-8")
                val body = get(
                    "$HF_HOST/api/models?search=$encoded&filter=gguf" +
                        "&sort=downloads&direction=-1&limit=$limit"
                )
                json.parseToJsonElement(body).jsonArray.mapNotNull { element ->
                    val obj = element.jsonObject
                    val id = obj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    HuggingFaceRepo(
                        id = id,
                        downloads = obj["downloads"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0,
                        likes = obj["likes"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0
                    )
                }
            }.onFailure { logE(TAG, "search failed: ${it.message}") }
        }

    /**
     * The GGUF files in [repoId], smallest first.
     *
     * Sizes come from `?blobs=true`; when the Hub omits one the entry is still
     * returned with zero, because a missing size is not a reason to hide a file
     * the user can see on the website.
     */
    suspend fun ggufFiles(repoId: String): Result<List<HuggingFaceFile>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = get("$HF_HOST/api/models/$repoId?blobs=true")
                val siblings = json.parseToJsonElement(body)
                    .jsonObject["siblings"]?.jsonArray.orEmpty()

                siblings.mapNotNull { element ->
                    val obj = element.jsonObject
                    val name = obj["rfilename"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    if (!name.endsWith(".gguf", ignoreCase = true)) return@mapNotNull null
                    // Multi-part GGUFs need merging before llama.cpp will load
                    // them, which this app cannot do — offering one would give
                    // the user a download that silently fails at load time.
                    if (SHARD.containsMatchIn(name)) return@mapNotNull null

                    HuggingFaceFile(
                        repoId = repoId,
                        fileName = name,
                        bytes = obj["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                    )
                }.sortedBy { if (it.bytes == 0L) Long.MAX_VALUE else it.bytes }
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

        /** "model-00001-of-00003.gguf" and friends. */
        val SHARD = Regex("-\\d{5}-of-\\d{5}\\.gguf$", RegexOption.IGNORE_CASE)
    }
}
