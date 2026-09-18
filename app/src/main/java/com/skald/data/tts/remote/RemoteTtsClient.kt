/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts.remote

import com.skald.data.audiobook.ConversionServerPreferences
import com.skald.domain.tts.TtsEngineId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/** GET /v1/health. */
data class ServerHealth(
    val status: String,
    val backend: String,
    val gpuName: String?,
    val enginesInstalled: List<String>
)

/** One chapter submitted to a job: [index] is the book's own chapter index. */
data class ServerChapter(val index: Int, val text: String)

data class ServerChapterStatus(
    val index: Int,
    val status: String,
    val durationMs: Long?,
    val error: String?
)

/** GET /v1/jobs/{id}. */
data class ServerJobStatus(
    val jobId: String,
    val status: String,
    val backend: String,
    val chapters: List<ServerChapterStatus>
)

/** Last backend a server call actually observed, for surfacing GPU-vs-CPU to the user. */
data class ServerBackend(val backend: String, val gpuName: String?)

/**
 * Talks to the companion GPU rendering server described in the project's API
 * contract, over plain [HttpURLConnection] — same style as
 * [com.skald.data.metadata.AniListClient] and [com.skald.data.tts.TtsModelInstaller],
 * since this app has no HTTP client dependency to reach for instead.
 *
 * Base URL and API key are read from [ConversionServerPreferences] on every
 * call rather than cached, since the user can change either from Settings at
 * any time.
 */
@Singleton
class RemoteTtsClient @Inject constructor(
    private val preferences: ConversionServerPreferences
) {

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Updated by every successful [health] or [jobStatus] call. Shared so a
     * real chapter conversion updates the same "GPU or CPU?" surface the
     * settings screen's Test Connection uses — not just an explicit test.
     */
    private val _lastBackend = MutableStateFlow<ServerBackend?>(null)
    val lastBackend: StateFlow<ServerBackend?> = _lastBackend.asStateFlow()

    suspend fun health(): Result<ServerHealth> = withContext(Dispatchers.IO) {
        runCatching {
            val body = requestJson("GET", "/v1/health")
            val health = ServerHealth(
                status = body["status"]?.jsonPrimitive?.contentOrNull() ?: "",
                backend = body["backend"]?.jsonPrimitive?.contentOrNull() ?: "cpu",
                gpuName = body["gpu_name"]?.jsonPrimitive?.contentOrNull(),
                enginesInstalled = body["engines_installed"]?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull() } ?: emptyList()
            )
            _lastBackend.value = ServerBackend(health.backend, health.gpuName)
            health
        }
    }

    suspend fun preview(
        engine: TtsEngineId,
        voiceId: Int,
        speed: Float,
        text: String
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            requestBytes(
                "POST",
                "/v1/preview",
                buildJsonObject {
                    put("engine", engine.name)
                    put("voice_id", voiceId)
                    put("speed", speed)
                    put("text", text)
                }
            )
        }
    }

    /** Starts a job and returns its id. */
    suspend fun createJob(
        engine: TtsEngineId,
        voiceId: Int,
        speed: Float,
        chapters: List<ServerChapter>
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val body = requestJson(
                "POST",
                "/v1/jobs",
                buildJsonObject {
                    put("engine", engine.name)
                    put("voice_id", voiceId)
                    put("speed", speed)
                    put("chapters", chapters.toJsonArray())
                }
            )
            body["job_id"]?.jsonPrimitive?.contentOrNull()
                ?: throw IOException("Server did not return a job_id")
        }
    }

    suspend fun appendChapters(jobId: String, chapters: List<ServerChapter>): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                requestEmpty(
                    "POST",
                    "/v1/jobs/$jobId/chapters",
                    buildJsonObject { put("chapters", chapters.toJsonArray()) }
                )
            }
        }

    suspend fun jobStatus(jobId: String): Result<ServerJobStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val body = requestJson("GET", "/v1/jobs/$jobId")
            val backend = body["backend"]?.jsonPrimitive?.contentOrNull() ?: "cpu"
            val status = ServerJobStatus(
                jobId = body["job_id"]?.jsonPrimitive?.contentOrNull() ?: jobId,
                status = body["status"]?.jsonPrimitive?.contentOrNull() ?: "",
                backend = backend,
                chapters = body["chapters"]?.jsonArray?.map { element ->
                    val chapter = element.jsonObject
                    ServerChapterStatus(
                        index = chapter["index"]?.jsonPrimitive?.contentOrNull()?.toIntOrNull() ?: 0,
                        status = chapter["status"]?.jsonPrimitive?.contentOrNull() ?: "",
                        durationMs = chapter["duration_ms"]?.jsonPrimitive?.contentOrNull()?.toLongOrNull(),
                        error = chapter["error"]?.jsonPrimitive?.contentOrNull()
                    )
                } ?: emptyList()
            )
            // Preserve whatever gpu_name a previous /health call learned — a job
            // status response carries no gpu_name of its own.
            _lastBackend.update { ServerBackend(backend, it?.gpuName) }
            status
        }
    }

    suspend fun downloadChapterAudio(jobId: String, index: Int): Result<ByteArray> =
        withContext(Dispatchers.IO) {
            runCatching { requestBytes("GET", "/v1/jobs/$jobId/chapters/$index/audio") }
        }

    suspend fun cancelJob(jobId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching { requestEmpty("DELETE", "/v1/jobs/$jobId") }
    }

    private fun List<ServerChapter>.toJsonArray() = buildJsonArray {
        forEach { chapter ->
            add(buildJsonObject {
                put("index", chapter.index)
                put("text", chapter.text)
            })
        }
    }

    private suspend fun requestJson(method: String, path: String, payload: JsonObject? = null): JsonObject =
        json.parseToJsonElement(request(method, path, payload).bodyText()).jsonObject

    private suspend fun requestBytes(method: String, path: String, payload: JsonObject? = null): ByteArray =
        request(method, path, payload).bodyBytes()

    /** For 202/204 responses whose body carries nothing worth reading. */
    private suspend fun requestEmpty(method: String, path: String, payload: JsonObject? = null) {
        request(method, path, payload).disconnect()
    }

    /** Opens the connection, writes [payload] if present, and checks the response code. */
    private suspend fun request(method: String, path: String, payload: JsonObject? = null): HttpURLConnection {
        val baseUrl = preferences.serverUrl.first().trim().trimEnd('/')
        val apiKey = preferences.serverApiKey.first()
        if (baseUrl.isEmpty()) throw IOException("No conversion server address is set")

        val connection = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("X-Api-Key", apiKey)
            setRequestProperty("Accept", "*/*")
            if (payload != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        if (payload != null) {
            connection.outputStream.use { it.write(payload.toString().toByteArray()) }
        }

        val code = connection.responseCode
        if (code !in 200..299) {
            val errorBody = connection.errorStream?.bufferedReader()?.use { it.readText() }
            val message = errorBody?.let { body ->
                runCatching {
                    json.parseToJsonElement(body).jsonObject["error"]?.jsonObject
                        ?.get("message")?.jsonPrimitive?.contentOrNull()
                }.getOrNull()
            } ?: "HTTP $code"
            connection.disconnect()
            throw IOException(message)
        }
        return connection
    }

    private fun HttpURLConnection.bodyText(): String =
        try {
            inputStream.bufferedReader().use { it.readText() }
        } finally {
            disconnect()
        }

    private fun HttpURLConnection.bodyBytes(): ByteArray =
        try {
            inputStream.use { it.readBytes() }
        } finally {
            disconnect()
        }

    private fun JsonPrimitive.contentOrNull(): String? =
        content.takeIf { it.isNotBlank() && it != "null" }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
    }
}
