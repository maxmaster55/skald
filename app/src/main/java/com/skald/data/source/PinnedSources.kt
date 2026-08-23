/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.source

/**
 * Pinned catalogs are stored as one comma-separated preference string, and
 * read by three screens (settings, onboarding, the online catalog). Parsing
 * lives here so they cannot drift apart — and so an id left behind by an
 * uninstalled or renamed source is dropped in exactly one place.
 */
object PinnedSources {

    fun decode(raw: String): Set<String> =
        raw.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it in SourceCatalog.byId }
            .toSet()

    fun encode(ids: Set<String>): String = ids.sorted().joinToString(",")

    /** Adds or removes [id], returning the new set. */
    fun toggle(current: Set<String>, id: String): Set<String> =
        if (id in current) current - id else current + id
}
