/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.plugin

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * What the UI needs from the plugin host.
 *
 * Plugins are sandboxed wasm modules (see docs/plugins.md on the wasm-host
 * branch). The UI only ever talks to this interface, so the screens can be
 * built and tested against [com.skald.data.plugin.FakePluginRepository] while
 * the host itself lands; binding the real host is a one-line change in
 * `PluginModule`.
 */
interface PluginRepository {

    /** Every installed plugin, enabled or not, in install order. */
    val plugins: StateFlow<List<PluginInfo>>

    suspend fun setEnabled(id: String, enabled: Boolean)

    /** Installs the pending update; a no-op when there is none. */
    suspend fun update(id: String): Result<PluginInfo>

    /**
     * Removes a plugin but keeps what is needed to [restore] it, so the
     * manager can offer Undo instead of an "are you sure" dialog.
     */
    suspend fun uninstall(id: String)

    suspend fun restore(plugin: PluginInfo)

    /** Downloads and verifies a plugin's manifest without installing it. */
    suspend fun fetchManifest(url: String): Result<PluginManifest>

    /** Installs a manifest the user has reviewed (permissions granted). */
    suspend fun install(manifest: PluginManifest): Result<PluginInfo>

    /**
     * Health of the plugin that serves an online catalog, or null when the
     * catalog is built in (no plugin, nothing to report).
     */
    fun sourceHealth(sourceId: String): Flow<SourceStatus?>

    // Widget output. Each returns null while no enabled widget provides it,
    // so a disabled or missing widget simply makes its card disappear.

    fun characters(bookId: Int): Flow<CharacterTrackerWidget?>

    fun readingStats(): Flow<ReadingStatsWidget?>
}

enum class PluginKind { SOURCE, TEXT_FILTER, WIDGET }

data class PluginInfo(
    val id: String,
    val name: String,
    val author: String,
    val kind: PluginKind,
    val version: String,
    val enabled: Boolean,
    /** Newer version on the plugin's update URL, if any. */
    val updateVersion: String? = null,
    /** One-line note from the update, shown next to the update action. */
    val updateNote: String? = null,
    val permissions: List<PluginPermission> = emptyList(),
    /** Catalog ids a source plugin serves (empty for other kinds). */
    val sourceIds: List<String> = emptyList(),
    /** Last known health; only meaningful for [PluginKind.SOURCE]. */
    val health: SourceHealth = SourceHealth.HEALTHY
)

/** A plugin as offered for install, before the user grants anything. */
data class PluginManifest(
    val id: String,
    val name: String,
    val author: String,
    val kind: PluginKind,
    val version: String,
    val description: String,
    val sourceUrl: String,
    val permissions: List<PluginPermission>,
    /** True when the signature matches a key the app already trusts. */
    val verified: Boolean
)

sealed interface PluginPermission {
    /** Fetch pages from these hosts only. */
    data class Network(val hosts: List<String>) : PluginPermission
    /** Read the text of the open book (text filters, recap, characters). */
    data object BookText : PluginPermission
    /** Read reading time and progress (stats widgets). */
    data object ReadingActivity : PluginPermission
    /** Store its own data between runs (cache, settings). */
    data object Storage : PluginPermission
}

enum class SourceHealth { HEALTHY, BROKEN }

/** What the online catalog shows about the plugin behind a source. */
data class SourceStatus(
    val pluginId: String,
    val pluginName: String,
    val health: SourceHealth,
    /** Set when the source is broken and an update says it fixes it. */
    val fixedInVersion: String? = null,
    /** True right after an update fixed a broken source, until dismissed. */
    val justFixed: Boolean = false
)

data class CharacterTrackerWidget(
    val bookId: Int,
    val characters: List<TrackedCharacter>
)

data class TrackedCharacter(
    val name: String,
    /** One line about who they are, from the text read so far. */
    val note: String,
    val mentions: Int,
    val firstSeenChapter: String?,
    /** Seen in the current chapter. */
    val inThisChapter: Boolean
)

data class ReadingStatsWidget(
    val minutesThisWeek: Int,
    val minutesLastWeek: Int,
    val streakDays: Int,
    val pagesThisWeek: Int
)
