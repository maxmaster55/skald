/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import kotlinx.serialization.Serializable

/**
 * What the `skald.*` host imports call into. The host itself enforces the
 * manifest (permissions, allowlist, size caps); implementations only do I/O.
 * All calls happen on the plugin's worker thread, so they may block.
 */
class PluginServices(
    val http: PluginHttp,
    val kv: PluginKvStoreFactory,
    val books: PluginBookAccess,
    val log: PluginLog = PluginLog.NONE,
    val activity: PluginActivityAccess = PluginActivityAccess.NONE,
    /** Unix seconds; plugins have no clock of their own. */
    val clock: () -> Long = { System.currentTimeMillis() / 1000 },
    /** Local time = UTC + this, in minutes (so widgets can find day boundaries). */
    val tzOffsetMinutes: () -> Int = { java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000 }
)

data class PluginHttpResponse(val status: Int, val url: String, val body: String)

fun interface PluginHttp {
    /**
     * GET [url]. [isAllowed] must be checked for every redirect hop; the host
     * already checked [url] itself. Bodies over [maxBytes] must fail.
     */
    fun get(
        url: String,
        headers: Map<String, String>,
        timeoutMs: Long,
        maxBytes: Int,
        isAllowed: (String) -> Boolean
    ): PluginHttpResponse
}

interface PluginKvStore {
    fun get(key: String): String?

    /** Stores [value], or deletes [key] when it is null. Throws [IllegalStateException] when over quota. */
    fun put(key: String, value: String?)
}

fun interface PluginKvStoreFactory {
    fun forPlugin(pluginId: String): PluginKvStore
}

@Serializable
data class PluginChapterInfo(val index: Int, val title: String)

@Serializable
data class PluginBook(
    val id: Int,
    val title: String,
    val author: String,
    val chapters: List<PluginChapterInfo>,
    /** Reading progress through the book, 0..1. */
    val progress: Float = 0f
)

interface PluginBookAccess {
    fun book(bookId: Int): PluginBook?
    fun chapterText(bookId: Int, chapter: Int): String?

    companion object {
        val NONE = object : PluginBookAccess {
            override fun book(bookId: Int): PluginBook? = null
            override fun chapterText(bookId: Int, chapter: Int): String? = null
        }
    }
}

/** One time the user opened a book (Skald records opens, not minutes or pages). */
@Serializable
data class PluginReadingEvent(val bookId: Int, val title: String, val time: Long, val progress: Float)

fun interface PluginActivityAccess {
    /** Book opens at or after [sinceEpochSec] (unix seconds), oldest first. */
    fun readingEvents(sinceEpochSec: Long): List<PluginReadingEvent>

    companion object {
        val NONE = PluginActivityAccess { emptyList() }
    }
}

fun interface PluginLog {
    /** [level]: 0 debug, 1 info, 2 warn, 3 error. */
    fun log(pluginId: String, level: Int, message: String)

    companion object {
        val NONE = PluginLog { _, _, _ -> }
    }
}

/** True when [host] is matched by [allowedHosts] (`*.x.com` = strict subdomains of x.com). */
fun hostAllowed(host: String, allowedHosts: List<String>): Boolean {
    val h = host.lowercase().trimEnd('.')
    return allowedHosts.any { pattern ->
        if (pattern.startsWith("*.")) h.endsWith(pattern.substring(1)) && h.length > pattern.length - 1
        else h == pattern
    }
}

/** True when [url] is https on a host [allowedHosts] permits. */
fun urlAllowed(url: String, allowedHosts: List<String>): Boolean {
    val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
    if (!uri.scheme.equals("https", ignoreCase = true)) return false
    val host = uri.host ?: return false
    return hostAllowed(host, allowedHosts)
}
