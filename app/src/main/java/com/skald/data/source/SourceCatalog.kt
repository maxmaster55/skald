/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.source

import com.skald.data.source.gutenberg.GutenbergSource
import com.skald.data.source.group.ENG_AB_SOURCES
import com.skald.data.source.group.ENG_NZ_SOURCES
import com.skald.data.source.group.MISC_SOURCES
import com.skald.data.source.group.WP_SOURCES
import com.skald.data.source.html.MADARA_SITES
import com.skald.data.source.html.MadaraSource

/**
 * Every online catalog the app can browse.
 *
 * Most sites are not individual ports: they run one of a handful of shared site
 * templates, so a template class plus its generated table in `SiteTables.kt`
 * covers dozens of them at once. Sites that run nothing reusable get their own
 * [HtmlSource] subclass and are listed in [bespoke].
 *
 * Adding sources means appending here — nothing else in the app knows the list.
 * Sources are stateless and cheap to build, so the UI reads this object
 * directly rather than routing a picker list through the repository.
 */
object SourceCatalog {

    /** Template families: each pairs a generated site table with its parser. */
    private val templated: List<OnlineSource> = buildList {
        MADARA_SITES.mapTo(this, ::MadaraSource)
        addAll(WP_SOURCES)
        addAll(MISC_SOURCES)
    }

    /** One-off ports, each site with its own layout. */
    private val bespoke: List<OnlineSource> = ENG_AB_SOURCES + ENG_NZ_SOURCES

    /** All sources, by id. Gutenberg leads: it is the default pick. */
    val byId: Map<String, OnlineSource> =
        (listOf(GutenbergSource()) + (templated + bespoke).sortedBy { it.name.lowercase() })
            .associateBy { it.id }

    /** A val, not a getter: the picker reads `all.size` on every recomposition. */
    val all: List<OnlineSource> = byId.values.toList()
}
