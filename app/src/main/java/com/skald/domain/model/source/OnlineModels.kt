/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.model.source

/**
 * A book as it appears in an online source catalog, before download.
 *
 * [sourceId] + [remoteId] uniquely identify it across sources; [url] is the
 * canonical remote text location the downloader fetches.
 */
data class OnlineBook(
    val sourceId: String,
    val remoteId: String,
    val title: String,
    val author: String,
    val coverUrl: String?,
    val url: String
)

/** One downloadable chapter of an [OnlineBook]. */
data class OnlineChapter(
    val index: Int,
    val title: String,
    /** Remote URL the chapter content is fetched from, if addressable. */
    val url: String?
)
