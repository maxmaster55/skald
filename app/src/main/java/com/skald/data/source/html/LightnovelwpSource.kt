/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'multisrc/lightnovelwp/template.ts' (MIT).

package com.skald.data.source.html

import com.skald.data.source.ParserSpec
import com.skald.data.source.SiteConfig
import com.skald.data.source.SpecSource

/**
 * The "Light Novel WP" WordPress theme behind a few dozen translation blogs.
 * A plain listing-plus-content site, so the whole behaviour is one
 * [ParserSpec]; only the per-site switches vary (`reverseChapters`,
 * `seriesPath`). Not carried over from upstream: paid-chapter 🔒 marks and
 * stripping the novel-name prefix off chapter titles — neither is expressible
 * as a selector, and both are cosmetic.
 */
class LightnovelwpSource(config: SiteConfig) : SpecSource(
    config,
    ParserSpec(
        popularPath = "/" + (config.opt("seriesPath") ?: "series/").trim('/') + "?page={page}",
        searchPath = "/page/1/?s={query}",
        listItem = "article",
        // The theme renamed the card heading from h3 to h2 (verified on knoxt,
        // universalnovel and lazygirltranslations); keep both for safety.
        listTitle = "h2, h3",
        listLink = "a[href]",
        listCover = "img",
        chapterItem = "[class*=eplister] li",
        chapterTitle = ".epl-title",
        chapterLink = "a[href]",
        content = listOf("div[class^=epcontent]", "div[class*=epcontent]", ".entry-content"),
        reverseChapters = config.flag("reverseChapters")
    )
)
