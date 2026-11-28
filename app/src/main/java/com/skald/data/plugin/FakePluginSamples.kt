/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import com.skald.domain.plugin.CharacterTrackerWidget
import com.skald.domain.plugin.PluginInfo
import com.skald.domain.plugin.PluginKind
import com.skald.domain.plugin.PluginManifest
import com.skald.domain.plugin.PluginPermission
import com.skald.domain.plugin.ReadingStatsWidget
import com.skald.domain.plugin.SourceHealth
import com.skald.domain.plugin.TrackedCharacter

/**
 * Stand-in data for [FakePluginRepository] until the wasm host is bound.
 * The catalog ids are real ones from SourceCatalog, so the online screen
 * shows statuses on sources that exist.
 */
internal object FakePluginSamples {

    val installed: List<PluginInfo> = listOf(
        PluginInfo(
            id = "skald.source.ao3",
            name = "Archive of Our Own",
            author = "Skald",
            kind = PluginKind.SOURCE,
            version = "1.3.0",
            enabled = true,
            updateVersion = "1.3.1",
            updateNote = "Fixes chapter lists after the site's redesign",
            permissions = listOf(PluginPermission.Network(listOf("archiveofourown.org"))),
            sourceIds = listOf("archiveofourown"),
            health = SourceHealth.BROKEN
        ),
        PluginInfo(
            id = "skald.source.webnovel",
            name = "Webnovel",
            author = "community",
            kind = PluginKind.SOURCE,
            version = "0.9.2",
            enabled = true,
            permissions = listOf(PluginPermission.Network(listOf("webnovel.com", "img.webnovel.com"))),
            sourceIds = listOf("webnovel"),
            health = SourceHealth.BROKEN
        ),
        PluginInfo(
            id = "skald.source.novelhall",
            name = "NovelHall",
            author = "community",
            kind = PluginKind.SOURCE,
            version = "2.0.1",
            enabled = true,
            permissions = listOf(PluginPermission.Network(listOf("novelhall.com"))),
            sourceIds = listOf("novelhall")
        ),
        PluginInfo(
            id = "skald.filter.footnotes",
            name = "Translator notes",
            author = "Skald",
            kind = PluginKind.TEXT_FILTER,
            version = "1.0.4",
            enabled = true,
            permissions = listOf(PluginPermission.BookText)
        ),
        PluginInfo(
            id = "skald.filter.watermarks",
            name = "Strip site watermarks",
            author = "community",
            kind = PluginKind.TEXT_FILTER,
            version = "0.4.0",
            enabled = false,
            updateVersion = "0.5.0",
            permissions = listOf(PluginPermission.BookText)
        ),
        PluginInfo(
            id = "skald.widget.characters",
            name = "Character tracker",
            author = "Skald",
            kind = PluginKind.WIDGET,
            version = "1.0.2",
            enabled = true,
            permissions = listOf(PluginPermission.BookText, PluginPermission.Storage)
        ),
        PluginInfo(
            id = "skald.widget.stats",
            name = "Reading stats",
            author = "Skald",
            kind = PluginKind.WIDGET,
            version = "1.2.0",
            enabled = true,
            permissions = listOf(PluginPermission.ReadingActivity)
        )
    )

    fun manifestFor(url: String) = PluginManifest(
        id = "community.source.scribblehub",
        name = "Scribble Hub",
        author = "lnreader-port",
        kind = PluginKind.SOURCE,
        version = "1.0.0",
        description = "Browse and read stories from Scribble Hub",
        sourceUrl = url,
        permissions = listOf(
            PluginPermission.Network(listOf("scribblehub.com", "cdn.scribblehub.com")),
            PluginPermission.Storage
        ),
        verified = false
    )

    fun characters(bookId: Int) = CharacterTrackerWidget(
        bookId = bookId,
        characters = listOf(
            TrackedCharacter("Elizabeth Bennet", "Second Bennet daughter, quick and proud of her judgement", 412, "Chapter 1", true),
            TrackedCharacter("Mr Darcy", "Wealthy friend of Bingley, cold at the Meryton ball", 236, "Chapter 3", false),
            TrackedCharacter("Jane Bennet", "Eldest sister, gentle, fond of Mr Bingley", 198, "Chapter 1", true),
            TrackedCharacter("Mr Collins", "The Bennets' cousin and heir, a pompous clergyman", 121, "Chapter 13", true),
            TrackedCharacter("Charlotte Lucas", "Elizabeth's friend, sensible about marriage", 64, "Chapter 5", true),
            TrackedCharacter("Mr Wickham", "Charming officer with a grudge against Darcy", 58, "Chapter 15", false)
        )
    )

    val stats = ReadingStatsWidget(
        minutesThisWeek = 222,
        minutesLastWeek = 174,
        streakDays = 6,
        pagesThisWeek = 212
    )
}
