/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'multisrc/hotnovelpub/template.ts' (MIT).

package com.skald.data.source.html

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.io.IOException

/**
 * HotNovelPub and EzNovels: the web pages were thin shells around a JSON API
 * living on the `api.` subdomain, so everything went through that.
 *
 * Verified dead in 2026: both domains now answer ParkLogic parking pages and
 * ad-redirectors, so every request fails fast with a clear message rather
 * than decoding a monetisation page into empty results.
 */
class HotNovelPubSource(config: SiteConfig) : HtmlSource(config) {

    override suspend fun fetchPopular(): List<OnlineBook> = parked()

    private fun parked(): Nothing =
        throw IOException("[${config.name}] domain is parked; the site is gone.")

    override suspend fun fetchSearch(query: String): List<OnlineBook> = parked()

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> = parked()

    override suspend fun fetchChapterText(url: String): String =
        throw IOException("[${config.name}] domain is parked; the site is gone.")
}
