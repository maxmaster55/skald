/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.metadata

import com.skald.core.log.logD
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/** A novel as AniList knows it. */
data class AniListMedia(
    val id: Int,
    val romaji: String?,
    val english: String?,
    val native: String?,
    val description: String?,
    val coverUrl: String?,
    val siteUrl: String
) {
    val bestTitle: String get() = english ?: romaji ?: native.orEmpty()
}

/** One character of a novel, with the portrait AniList holds for them. */
data class AniListCharacter(
    val id: Int,
    val fullName: String,
    val nativeName: String?,
    val imageLarge: String?,
    val imageMedium: String?,
    val siteUrl: String
)

/**
 * Looks novels and their casts up on AniList.
 *
 * Added because the original sources could not see the books people actually
 * read here: Open Library indexes printed editions and English Wikipedia
 * indexes notable works, so a translated Chinese or Korean web novel — and
 * every character in it — returns nothing from both. AniList catalogues exactly
 * that corner of publishing, including the manhua and manhwa adaptations that
 * are where character artwork exists at all.
 *
 * Public GraphQL endpoint, no key, and its terms permit non-commercial use.
 *
 * Characters are fetched per *novel*, not per character: one request returns the
 * whole cast with portraits, which is both far more accurate than searching a
 * name globally — "Fang Yuan" alone matches people from unrelated series — and a
 * fraction of the requests.
 */
@Singleton
class AniListClient @Inject constructor() {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun searchMedia(title: String): Result<AniListMedia?> = withContext(Dispatchers.IO) {
        runCatching {
            val body = post(
                query = MEDIA_QUERY,
                variables = buildJsonObject { put("search", title.trim()) }
            )
            val media = body["data"]?.jsonObject?.get("Media")?.takeIf { it is JsonObject }
                ?.jsonObject ?: return@runCatching null

            AniListMedia(
                id = media["id"]?.jsonPrimitive?.content?.toIntOrNull() ?: return@runCatching null,
                romaji = media.title("romaji"),
                english = media.title("english"),
                native = media.title("native"),
                description = media["description"]?.jsonPrimitive?.contentOrNull()?.stripHtml(),
                coverUrl = media["coverImage"]?.jsonObject?.get("large")
                    ?.jsonPrimitive?.contentOrNull(),
                siteUrl = media["siteUrl"]?.jsonPrimitive?.contentOrNull().orEmpty()
            )
        }
    }

    /** The whole cast in one request, portraits included. */
    suspend fun characters(mediaId: Int): Result<List<AniListCharacter>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = post(
                    query = CHARACTERS_QUERY,
                    variables = buildJsonObject {
                        put("id", mediaId)
                        put("perPage", CHARACTERS_PER_PAGE)
                    }
                )
                val nodes = body["data"]?.jsonObject
                    ?.get("Media")?.jsonObject
                    ?.get("characters")?.jsonObject
                    ?.get("nodes")?.jsonArray
                    ?: return@runCatching emptyList()

                nodes.mapNotNull { element ->
                    val node = element.jsonObject
                    val name = node["name"]?.jsonObject
                    AniListCharacter(
                        id = node["id"]?.jsonPrimitive?.content?.toIntOrNull()
                            ?: return@mapNotNull null,
                        fullName = name?.get("full")?.jsonPrimitive?.contentOrNull()
                            ?: return@mapNotNull null,
                        nativeName = name["native"]?.jsonPrimitive?.contentOrNull(),
                        imageLarge = node["image"]?.jsonObject?.get("large")
                            ?.jsonPrimitive?.contentOrNull(),
                        imageMedium = node["image"]?.jsonObject?.get("medium")
                            ?.jsonPrimitive?.contentOrNull(),
                        siteUrl = node["siteUrl"]?.jsonPrimitive?.contentOrNull().orEmpty()
                    )
                }.also { logD(TAG, "media $mediaId has ${it.size} characters") }
            }
        }

    private fun post(query: String, variables: JsonObject): JsonObject {
        val payload = buildJsonObject {
            put("query", query)
            put("variables", variables)
        }.toString()

        val connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", USER_AGENT)
        }
        return try {
            connection.outputStream.use { it.write(payload.toByteArray()) }
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            json.parseToJsonElement(body).jsonObject
        } finally {
            connection.disconnect()
        }
    }

    private fun JsonObject.title(field: String): String? =
        this["title"]?.jsonObject?.get(field)?.jsonPrimitive?.contentOrNull()

    private fun kotlinx.serialization.json.JsonPrimitive.contentOrNull(): String? =
        content.takeIf { it.isNotBlank() && it != "null" }

    /** AniList blurbs carry light HTML even with asHtml:false. */
    private fun String.stripHtml(): String = replace(BR, "\n")
        .replace(TAG_RE, "")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()

    private companion object {
        const val TAG = "AniList"
        const val ENDPOINT = "https://graphql.anilist.co"
        const val TIMEOUT_MS = 12_000
        const val CHARACTERS_PER_PAGE = 50
        const val USER_AGENT = "Skald/1.8 (Android eBook reader)"

        val BR = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
        val TAG_RE = Regex("<[^>]+>")

        // MANGA covers manhua, manhwa, light novels and web novels on AniList;
        // NOVEL as a format sits underneath it rather than beside it.
        val MEDIA_QUERY = """
            query(${'$'}search: String) {
              Media(search: ${'$'}search, type: MANGA) {
                id
                title { romaji english native }
                description(asHtml: false)
                coverImage { large }
                siteUrl
              }
            }
        """.trimIndent()

        val CHARACTERS_QUERY = """
            query(${'$'}id: Int, ${'$'}perPage: Int) {
              Media(id: ${'$'}id) {
                characters(sort: FAVOURITES_DESC, perPage: ${'$'}perPage) {
                  nodes {
                    id
                    name { full native }
                    image { large medium }
                    siteUrl
                  }
                }
              }
            }
        """.trimIndent()
    }
}
