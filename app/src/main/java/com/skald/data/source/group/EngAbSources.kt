/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'plugins/english/*' (MIT).

package com.skald.data.source.group

import com.skald.data.source.OnlineSource
import com.skald.data.source.ParserSpec
import com.skald.data.source.SiteConfig
import com.skald.data.source.SpecSource
import com.skald.data.source.site.AnimeAnywaySource
import com.skald.data.source.site.BakaTsukiSource
import com.skald.data.source.site.ChikariSource
import com.skald.data.source.site.ChrysanthemumGardenSource
import com.skald.data.source.site.CrimsonScrollsSource
import com.skald.data.source.site.DivineDaoLibrarySource
import com.skald.data.source.site.DreamBigTlSource
import com.skald.data.source.site.DreamyTranslationsSource
import com.skald.data.source.site.FaqWikiUsSource
import com.skald.data.source.site.FenrirRealmSource
import com.skald.data.source.site.FictionZoneSource
import com.skald.data.source.site.FoxtellerSource
import com.skald.data.source.site.FuckNovelpiaSource
import com.skald.data.source.site.GenesisSource
import com.skald.data.source.site.INovelTranslationSource
import com.skald.data.source.site.InkittSource
import com.skald.data.source.site.KonkonSource
import com.skald.data.source.site.LeafStudioSource
import com.skald.data.source.site.LightNovelTranslationSource
import com.skald.data.source.site.LightNovelWorldSource
import com.skald.data.source.site.LnmtlSource
import com.skald.data.source.site.LnoriSource
import com.skald.data.source.site.MvlempyrSource
import com.skald.data.source.site.MynovelsSource

/**
 * Bespoke English sources, files a–m of the LNReader english plugin folder.
 * Sites that are just "a listing page and a content page" appear here as
 * inline [SpecSource] rows; everything needing real logic lives in its own
 * class under data/source/site/.
 */
val ENG_AB_SOURCES: List<OnlineSource> = buildList {
    add(AnimeAnywaySource())
    add(BakaTsukiSource())

    add(
        SpecSource(
            SiteConfig(id = "archiveofourown", name = "Archive Of Our Own", baseUrl = "https://archiveofourown.org/"),
            ParserSpec(
                popularPath = "works/search?commit=Search&work_search[language_id]=en" +
                    "&work_search[sort_column]=hits&work_search[sort_direction]=desc",
                searchPath = "works/search?commit=Search&work_search[language_id]=en" +
                    "&work_search[sort_column]=hits&work_search[sort_direction]=desc&work_search[query]={query}",
                listItem = "li.work",
                listTitle = "h4.heading > a",
                listLink = "h4.heading > a",
                chapterItem = "ol.index li",
                chapterLink = "a",
                chapterListPath = "/navigate",
                content = listOf("#chapters > div")
            )
        )
    )

    add(ChikariSource())
    add(ChrysanthemumGardenSource())
    add(CrimsonScrollsSource())
    add(DivineDaoLibrarySource())
    add(DreamBigTlSource())
    add(DreamyTranslationsSource())
    add(FaqWikiUsSource())
    add(FenrirRealmSource())
    add(FictionZoneSource())
    add(FoxtellerSource())
    add(FuckNovelpiaSource())
    add(GenesisSource())
    add(INovelTranslationSource())
    add(InkittSource())

    add(
        SpecSource(
            SiteConfig(id = "indratranslations", name = "Indra Translations", baseUrl = "https://indratranslations.com"),
            ParserSpec(
                popularPath = "/series/",
                searchPath = "/?s={query}&post_type=wp-manga",
                listItem = ".page-item-detail, .c-tabs-item__content",
                listTitle = ".post-title a, h3 a",
                listLink = "a[href*=\"/series/\"]",
                chapterItem = "li.wp-manga-chapter",
                chapterTitle = "a",
                chapterLink = "a",
                content = listOf(".reading-content", ".text-left", ".entry-content")
            )
        )
    )

    add(KonkonSource())
    add(LeafStudioSource())
    add(LightNovelTranslationSource())
    add(LightNovelWorldSource())
    add(LnmtlSource())
    add(LnoriSource())
    add(MvlempyrSource())
    add(MynovelsSource())
}
