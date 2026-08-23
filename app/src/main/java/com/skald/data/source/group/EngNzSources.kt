/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Bespoke English-language sites, lnreader-plugins 'english/' files n-z (MIT).

package com.skald.data.source.group

import com.skald.data.source.OnlineSource
import com.skald.data.source.site.Novel7sSource
import com.skald.data.source.site.NovelArrowSource
import com.skald.data.source.site.NovelBuddySource
import com.skald.data.source.site.NovelHallSource
import com.skald.data.source.site.NovelHiSource
import com.skald.data.source.site.NovelRestSource
import com.skald.data.source.site.NovelsOnlineSource
import com.skald.data.source.site.NovelightSource
import com.skald.data.source.site.NovelUpdatesSource
import com.skald.data.source.site.PawReadSource
import com.skald.data.source.site.PeachPuffSource
import com.skald.data.source.site.PuffinFolioSource
import com.skald.data.source.site.RainofsnowSource
import com.skald.data.source.site.ReadFromSource
import com.skald.data.source.site.ReLibrarySource
import com.skald.data.source.site.RoyalRoadSource
import com.skald.data.source.site.ScribbleHubSource
import com.skald.data.source.site.SkyTheWoodSource
import com.skald.data.source.site.StorySeedlingSource
import com.skald.data.source.site.VyNovelSource
import com.skald.data.source.site.WctSource
import com.skald.data.source.site.WebnovelSource
import com.skald.data.source.site.WtrLabSource
import com.skald.data.source.site.WuxiaWorldSource

val ENG_NZ_SOURCES: List<OnlineSource> = buildList {
    add(Novel7sSource())
    add(NovelArrowSource())
    add(NovelBuddySource())
    add(NovelHallSource())
    add(NovelHiSource())
    add(NovelightSource())
    add(NovelsOnlineSource())
    add(NovelRestSource())
    add(NovelUpdatesSource())
    add(PawReadSource())
    add(PeachPuffSource())
    add(PuffinFolioSource())
    add(RainofsnowSource())
    add(ReadFromSource())
    add(ReLibrarySource())
    add(RoyalRoadSource())
    add(ScribbleHubSource())
    add(SkyTheWoodSource())
    add(StorySeedlingSource())
    add(VyNovelSource())
    add(WctSource())
    add(WebnovelSource())
    add(WtrLabSource())
    add(WuxiaWorldSource())
}
