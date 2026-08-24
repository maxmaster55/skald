/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/lightnovelworld.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.io.IOException

/**
 * Django-ish catalogue: server-rendered listings plus offset-paged chapter JSON.
 *
 * The whole Light Novel World platform shut down in 2026: lightnovelworld.org
 * merged into Chikari, lightnovelworld.com relaunched as the NovelCodex
 * tracker, which hosts no chapters. Every request now answers a shutdown
 * notice page, so fail fast instead of parsing it into silent emptiness —
 * the surviving catalogue is served by [ChikariSource].
 */
class LightNovelWorldSource : HtmlSource(
    SiteConfig(id = "lightnovelworld", name = "LightNovelWorld", baseUrl = "https://lightnovelworld.org/")
) {

    override suspend fun fetchPopular(): List<OnlineBook> = shutDown()

    override suspend fun fetchSearch(query: String): List<OnlineBook> = shutDown()

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> = shutDown()

    override suspend fun fetchChapterText(url: String): String =
        throw IOException("LightNovelWorld shut down; its catalogue lives on as the Chikari source.")

    private fun shutDown(): Nothing =
        throw IOException("LightNovelWorld shut down; its catalogue lives on as the Chikari source.")
}
