/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'multisrc/fictioneer/template.ts' (MIT).
// Source logic ported from lnreader-plugins 'multisrc/ifreedom/template.ts' (MIT).

package com.skald.data.source.group

import com.skald.data.source.OnlineSource
import com.skald.data.source.ParserSpec
import com.skald.data.source.SiteConfig
import com.skald.data.source.SpecSource
import com.skald.data.source.html.FICTIONEER_SITES
import com.skald.data.source.html.HOTNOVELPUB_SITES
import com.skald.data.source.html.HotNovelPubSource
import com.skald.data.source.html.IFREEDOM_SITES
import com.skald.data.source.html.MTLNOVEL_SITES
import com.skald.data.source.html.MtlnovelSource
import com.skald.data.source.html.NOVELCOOL_SITES
import com.skald.data.source.html.NovelCoolSource
import com.skald.data.source.html.RANOBES_SITES
import com.skald.data.source.html.RULATE_SITES
import com.skald.data.source.html.RanobesSource
import com.skald.data.source.html.RulateSource

/**
 * The misc basket: template families too small or too odd for a group of
 * their own. Fictioneer and Ifreedom are plain listing-plus-content sites and
 * reduce to [ParserSpec] rows; the rest need real code (JSON APIs at MTLNovel,
 * HotNovelPub, NovelCool and Rulate; walked chapter pagination at Ranobes).
 */
val MISC_SOURCES: List<OnlineSource> = buildList {
    FICTIONEER_SITES.mapTo(this, ::fictioneer)
    IFREEDOM_SITES.mapTo(this, ::ifreedom)
    MTLNOVEL_SITES.mapTo(this, ::MtlnovelSource)
    RANOBES_SITES.mapTo(this, ::RanobesSource)
    RULATE_SITES.mapTo(this, ::RulateSource)
    HOTNOVELPUB_SITES.mapTo(this, ::HotNovelPubSource)
    NOVELCOOL_SITES.mapTo(this, ::NovelCoolSource)
}

/**
 * Fictioneer WordPress theme. Each site picks its own browse path
 * (`collection/novels`, `stories`, …); search results live in a third list id,
 * so all three listing containers share one selector.
 */
private fun fictioneer(config: SiteConfig) = SpecSource(
    config,
    ParserSpec(
        popularPath = "/${config.opt("browsePage")?.trim('/').orEmpty()}/",
        searchPath = "/?s={query}&post_type=fcn_story",
        listItem = "#featured-list > li > div > div, #list-of-stories > li > div > div," +
            " #search-result-list > li > div > div",
        listTitle = "h3",
        listLink = "h3 a",
        listCover = "a.cell-img img",
        chapterItem = "li.chapter-group__list-item._publish:not(._password):not(:has(i.fa-lock))",
        content = listOf("section#chapter-content > div", "section#chapter-content")
    )
)

/**
 * Свободный Мир Ранобэ / Bookhamster. Cards are `item-book-slide` blocks whose
 * visible title is a sibling div rather than the link text; chapters list
 * newest first under `chapterinfo` rows behind `.entry-content`/`.chapter-content`.
 */
private fun ifreedom(config: SiteConfig) = SpecSource(
    config,
    ParserSpec(
        popularPath = "/vse-knigi/?sort=%D0%9F%D0%BE%20%D1%80%D0%B5%D0%B9%D1%82%D0%B8%D0%BD%D0%B3%D1%83&bpage={page}",
        searchPath = "/vse-knigi/?searchname={query}&bpage={page}",
        listItem = ".one-book-home, .item-book-slide",
        listTitle = ".block-book-slide-title",
        listLink = "a.link-book-slide",
        listCover = ".block-book-slide-img img",
        chapterItem = ".li-ranobe, .chapterinfo",
        chapterTitle = "a",
        chapterLink = "a",
        content = listOf(".chapter-content", ".entry-content"),
        reverseChapters = true
    )
)
