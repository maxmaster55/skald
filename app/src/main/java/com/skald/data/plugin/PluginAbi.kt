/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

/** Names and encodings of the plugin ABI (docs/plugins.md, "ABI"). */
object PluginAbi {
    const val VERSION = 1

    const val IMPORT_MODULE = "skald"
    const val EXPORT_MEMORY = "memory"
    const val EXPORT_ALLOC = "skald_alloc"
    const val EXPORT_INVOKE = "skald_invoke"

    const val IMPORT_LOG = "log"
    const val IMPORT_HTTP_GET = "http_get"
    const val IMPORT_KV_GET = "kv_get"
    const val IMPORT_KV_PUT = "kv_put"
    const val IMPORT_BOOK_INFO = "book_info"
    const val IMPORT_CHAPTER_TEXT = "chapter_text"
    const val IMPORT_READING_STATS = "reading_stats"

    // Entry functions per kind.
    const val FN_SEARCH = "search"
    const val FN_POPULAR = "popular"
    const val FN_CHAPTERS = "chapters"
    const val FN_CHAPTER_TEXT = "chapter_text"
    const val FN_FILTER = "filter"
    const val FN_RENDER = "render"

    const val MAX_LOG_BYTES = 4 * 1024
    const val MAX_LOGS_PER_CALL = 200
    const val MAX_HTTP_BODY_BYTES = 4 * 1024 * 1024
    const val MAX_KV_KEY_CHARS = 128
    const val MAX_KV_VALUE_BYTES = 64 * 1024
    const val MAX_KV_TOTAL_BYTES = 1024 * 1024
    const val DEFAULT_ACTIVITY_DAYS = 28
    const val MAX_ACTIVITY_DAYS = 365

    /** Largest envelope the host reads back from a plugin. */
    const val MAX_RESULT_BYTES = 8 * 1024 * 1024

    fun pack(ptr: Int, len: Int): Long = (ptr.toLong() shl 32) or (len.toLong() and 0xffff_ffffL)
    fun ptrOf(packed: Long): Int = (packed ushr 32).toInt()
    fun lenOf(packed: Long): Int = (packed and 0xffff_ffffL).toInt()
}
