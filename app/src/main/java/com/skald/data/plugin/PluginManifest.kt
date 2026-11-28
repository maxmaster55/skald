/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What a plugin is for; decides its entry functions and which permissions it may hold. */
@Serializable
enum class PluginKind {
    @SerialName("source") SOURCE,
    @SerialName("filter") FILTER,
    @SerialName("widget") WIDGET
}

/** Where a filter plugin runs: on the text the reader shows (and TTS reads), or only on what TTS speaks. */
@Serializable
enum class FilterStage {
    @SerialName("display") DISPLAY,
    @SerialName("speech") SPEECH
}

/** A capability that links the matching `skald.*` host imports. See docs/plugins.md. */
@Serializable
enum class PluginPermission {
    @SerialName("http") HTTP,
    @SerialName("storage") STORAGE,
    @SerialName("book") BOOK,
    @SerialName("activity") ACTIVITY
}

/**
 * Per-call sandbox limits. In a manifest these are requests; the host clamps
 * them to [CEILING]. Null fields fall back to [DEFAULT].
 */
@Serializable
data class PluginLimits(
    val fuel: Long? = null,
    val timeoutMs: Long? = null,
    val memoryPages: Int? = null
) {
    /** This request clamped to [ceiling], with [DEFAULT] filling the gaps. */
    fun resolve(ceiling: PluginLimits = CEILING): ResolvedLimits = ResolvedLimits(
        fuel = (fuel ?: DEFAULT.fuel!!).coerceIn(1, ceiling.fuel ?: Long.MAX_VALUE),
        timeoutMs = (timeoutMs ?: DEFAULT.timeoutMs!!).coerceIn(1, ceiling.timeoutMs ?: Long.MAX_VALUE),
        memoryPages = (memoryPages ?: DEFAULT.memoryPages!!).coerceIn(1, ceiling.memoryPages ?: MAX_PAGES)
    )

    companion object {
        const val MAX_PAGES = 65_536
        val DEFAULT = PluginLimits(fuel = 50_000_000, timeoutMs = 5_000, memoryPages = 256)
        val CEILING = PluginLimits(fuel = 500_000_000, timeoutMs = 30_000, memoryPages = 1_024)
    }
}

data class ResolvedLimits(val fuel: Long, val timeoutMs: Long, val memoryPages: Int)

/** `plugin.json`. Field rules are documented in docs/plugins.md. */
@Serializable
data class PluginManifest(
    val abi: Int = PluginAbi.VERSION,
    val id: String,
    val name: String,
    val version: String,
    val kind: PluginKind,
    val description: String? = null,
    val author: String? = null,
    val permissions: Set<PluginPermission> = emptySet(),
    val allowedHosts: List<String> = emptyList(),
    val limits: PluginLimits? = null,
    val wasm: String = DEFAULT_WASM,
    val sha256: String? = null,
    /** Filters only; null = [FilterStage.DISPLAY]. */
    val stage: FilterStage? = null
) {
    val filterStage: FilterStage get() = stage ?: FilterStage.DISPLAY

    val parsedVersion: PluginVersion get() = PluginVersion.parse(version)

    /** Throws [PluginException.InvalidManifest] on the first rule this manifest breaks. */
    fun validate(): PluginManifest {
        fun fail(msg: String): Nothing = throw PluginException.InvalidManifest("$id: $msg")
        if (abi != PluginAbi.VERSION) fail("unsupported abi $abi")
        if (!ID_RE.matches(id)) fail("id must match ${ID_RE.pattern}")
        if (name.isBlank() || name.length > 64) fail("name must be 1..64 chars")
        runCatching { parsedVersion }.onFailure { fail("version must be MAJOR.MINOR.PATCH") }
        if (PluginPermission.HTTP in permissions) {
            if (kind != PluginKind.SOURCE) fail("http is only for source plugins")
            if (allowedHosts.isEmpty()) fail("http needs a non-empty allowedHosts")
        }
        if (PluginPermission.BOOK in permissions && kind == PluginKind.SOURCE) {
            fail("book is only for filter and widget plugins")
        }
        if (PluginPermission.ACTIVITY in permissions && kind != PluginKind.WIDGET) {
            fail("activity is only for widget plugins")
        }
        if (stage != null && kind != PluginKind.FILTER) fail("stage is only for filter plugins")
        if (allowedHosts.isNotEmpty() && PluginPermission.HTTP !in permissions) {
            fail("allowedHosts without the http permission")
        }
        allowedHosts.forEach { if (!HOST_RE.matches(it)) fail("bad allowedHosts entry '$it'") }
        if (sha256 != null && !SHA_RE.matches(sha256)) fail("sha256 must be 64 lowercase hex chars")
        if (wasm.isBlank()) fail("wasm must not be blank")
        return this
    }

    companion object {
        const val FILE_NAME = "plugin.json"
        const val DEFAULT_WASM = "plugin.wasm"

        private val ID_RE = Regex("[a-z0-9][a-z0-9_.-]{1,62}[a-z0-9]")
        private val HOST_RE = Regex("(\\*\\.)?[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*")
        private val SHA_RE = Regex("[0-9a-f]{64}")

        val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

        fun parse(text: String): PluginManifest = try {
            json.decodeFromString(serializer(), text)
        } catch (e: IllegalArgumentException) {
            throw PluginException.InvalidManifest("unreadable manifest: ${e.message}", e)
        }
    }
}

/** Numeric `MAJOR.MINOR.PATCH`, ordered for update checks. */
data class PluginVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<PluginVersion> {
    override fun compareTo(other: PluginVersion): Int =
        compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })

    companion object {
        fun parse(text: String): PluginVersion {
            val parts = text.split('.')
            require(parts.size == 3) { "version '$text' is not MAJOR.MINOR.PATCH" }
            val (a, b, c) = parts.map { p -> requireNotNull(p.toIntOrNull()?.takeIf { it >= 0 }) { "bad version '$text'" } }
            return PluginVersion(a, b, c)
        }
    }
}
