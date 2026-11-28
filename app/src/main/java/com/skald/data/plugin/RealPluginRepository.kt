/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import com.skald.domain.plugin.CharacterTrackerWidget
import com.skald.domain.plugin.PluginInfo
import com.skald.domain.plugin.PluginRepository
import com.skald.domain.plugin.ReadingStatsWidget
import com.skald.domain.plugin.SourceHealth
import com.skald.domain.plugin.SourceStatus
import com.skald.domain.plugin.TrackedCharacter
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import com.skald.domain.plugin.PluginKind as UiKind
import com.skald.domain.plugin.PluginManifest as UiManifest
import com.skald.domain.plugin.PluginPermission as UiPermission

/**
 * The UI's [PluginRepository] over the wasm runtime: [PluginRegistry] for
 * install state, [PluginHost.stats] for source health, widget plugins for the
 * reader and library cards.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RealPluginRepository(
    private val registry: PluginRegistry,
    private val host: PluginHost,
    private val books: PluginBookAccess,
    /** Most recently opened book id, or null (reading stats are per book). */
    private val lastOpenedBook: suspend () -> Int?,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) : PluginRepository {

    private val updates = MutableStateFlow<Map<String, PluginCatalogEntry>>(emptyMap())
    private val justFixed = MutableStateFlow<Set<String>>(emptySet())

    /** Card type each widget plugin produced last, so a lookup skips widgets of other types. */
    private val cardTypes = ConcurrentHashMap<String, String>()

    override val plugins: StateFlow<List<PluginInfo>> =
        combine(registry.plugins, host.stats, updates) { list, stats, updates ->
            list.map { it.toInfo(stats[it.id], updates[it.id]) }
        }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    init {
        scope.launch { refreshUpdates() }
    }

    private suspend fun refreshUpdates() {
        registry.availableUpdates().onSuccess { updates.value = it }
    }

    override suspend fun setEnabled(id: String, enabled: Boolean) = registry.setEnabled(id, enabled)

    override suspend fun update(id: String): Result<PluginInfo> {
        val wasBroken = plugins.value.firstOrNull { it.id == id }?.health == SourceHealth.BROKEN
        return registry.update(id).map { installed ->
            host.resetStats(id)
            refreshUpdates()
            if (wasBroken) justFixed.update { it + id }
            installed.toInfo(null, null)
        }
    }

    override suspend fun uninstall(id: String) {
        registry.uninstall(id)
    }

    override suspend fun restore(plugin: PluginInfo) {
        registry.restore(plugin.id)
    }

    override suspend fun fetchManifest(url: String): Result<UiManifest> =
        registry.fetchManifest(url.trim()).map { it.toUi(url.trim()) }

    override suspend fun install(manifest: UiManifest): Result<PluginInfo> =
        registry.install(manifest.sourceUrl).map { installed ->
            refreshUpdates()
            installed.toInfo(null, null)
        }

    override fun sourceHealth(sourceId: String): Flow<SourceStatus?> =
        combine(plugins, justFixed) { list, fixed ->
            val plugin = list.firstOrNull { sourceId in it.sourceIds && it.enabled } ?: return@combine null
            SourceStatus(
                pluginId = plugin.id,
                pluginName = plugin.name,
                health = plugin.health,
                fixedInVersion = plugin.updateVersion.takeIf { plugin.health == SourceHealth.BROKEN },
                justFixed = plugin.id in fixed && plugin.health == SourceHealth.HEALTHY
            )
        }.distinctUntilChanged()

    override fun characters(bookId: Int): Flow<CharacterTrackerWidget?> = widgetCard(CARD_CHARACTERS) {
        card(CARD_CHARACTERS, bookId, currentChapter(bookId))?.let { toCharacters(bookId, it) }
    }

    override fun readingStats(): Flow<ReadingStatsWidget?> = widgetCard(CARD_STATS) {
        val bookId = lastOpenedBook() ?: return@widgetCard null
        card(CARD_STATS, bookId, currentChapter(bookId))?.let(::toStats)
    }

    /** Re-renders whenever the set of usable widgets changes. */
    private fun <T> widgetCard(type: String, render: suspend () -> T?): Flow<T?> =
        registry.plugins
            .map { list -> list.filter { it.usable && it.manifest.kind == PluginKind.WIDGET }.map { it.sha256 } }
            .distinctUntilChanged()
            .mapLatest { if (it.isEmpty()) null else render() }
            .flowOn(Dispatchers.IO)

    private suspend fun card(type: String, bookId: Int, chapter: Int?): JsonObject? {
        for (plugin in registry.usable(PluginKind.WIDGET).sortedBy { it.manifest.id }) {
            val known = cardTypes[plugin.manifest.id]
            if (known != null && known != type) continue
            val card = try {
                PluginWidget(plugin, host).render(bookId, chapter)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                continue
            }
            val actual = PluginWidget.typeOf(card)
            cardTypes[plugin.manifest.id] = actual
            if (actual == type) return card
        }
        return null
    }

    /** Chapter the reader is in, estimated from progress (keeps widgets spoiler-free). */
    private fun currentChapter(bookId: Int): Int? {
        val book = books.book(bookId) ?: return null
        if (book.chapters.isEmpty()) return null
        return (book.progress * book.chapters.size).toInt().coerceIn(0, book.chapters.lastIndex)
    }

    private fun InstalledPlugin.toInfo(stats: PluginCallStats?, update: PluginCatalogEntry?) = PluginInfo(
        id = id,
        name = manifest.name,
        author = manifest.author.orEmpty(),
        kind = manifest.kind.toUi(),
        version = manifest.version,
        enabled = enabled && loaded != null,
        updateVersion = update?.version,
        updateNote = update?.description,
        permissions = manifest.uiPermissions(),
        sourceIds = if (manifest.kind == PluginKind.SOURCE) listOf(PluginOnlineSource.ID_PREFIX + id) else emptyList(),
        health = if (loaded == null || (stats?.consecutiveFailures ?: 0) >= BROKEN_AFTER) SourceHealth.BROKEN
        else SourceHealth.HEALTHY
    )

    private fun PluginManifest.toUi(url: String) = UiManifest(
        id = id,
        name = name,
        author = author.orEmpty(),
        kind = kind.toUi(),
        version = version,
        description = description.orEmpty(),
        sourceUrl = url,
        permissions = uiPermissions(),
        // No signatures in ABI v1: "verified" = served by the app's own catalog host (sha256-pinned).
        verified = runCatching { URI(url).host == URI(registry.catalogUrl).host }.getOrDefault(false)
    )

    private fun PluginManifest.uiPermissions(): List<UiPermission> = permissions.sorted().map {
        when (it) {
            PluginPermission.HTTP -> UiPermission.Network(allowedHosts)
            PluginPermission.STORAGE -> UiPermission.Storage
            PluginPermission.BOOK -> UiPermission.BookText
            PluginPermission.ACTIVITY -> UiPermission.ReadingActivity
        }
    }

    private fun PluginKind.toUi() = when (this) {
        PluginKind.SOURCE -> UiKind.SOURCE
        PluginKind.FILTER -> UiKind.TEXT_FILTER
        PluginKind.WIDGET -> UiKind.WIDGET
    }

    companion object {
        const val CARD_CHARACTERS = "characters"
        const val CARD_STATS = "stats"

        /** Consecutive failed calls after which a plugin is shown as broken. */
        const val BROKEN_AFTER = 3

        private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
        private fun JsonObject.int(key: String) = (this[key] as? JsonPrimitive)?.intOrNull

        fun toCharacters(bookId: Int, card: JsonObject) = CharacterTrackerWidget(
            bookId = bookId,
            characters = (card["characters"] as? JsonArray).orEmpty().mapNotNull { e ->
                val c = e as? JsonObject ?: return@mapNotNull null
                TrackedCharacter(
                    name = c.str("name") ?: return@mapNotNull null,
                    note = c.str("note").orEmpty(),
                    mentions = c.int("mentions") ?: 0,
                    // Plugins send a chapter number or a title.
                    firstSeenChapter = c.int("firstSeenChapter")?.let { "Ch. $it" } ?: c.str("firstSeenChapter"),
                    inThisChapter = (c["inThisChapter"] as? JsonPrimitive)?.booleanOrNull ?: false
                )
            }
        )

        fun toStats(card: JsonObject) = ReadingStatsWidget(
            minutesThisWeek = card.int("minutesThisWeek") ?: 0,
            minutesLastWeek = card.int("minutesLastWeek") ?: 0,
            streakDays = card.int("streakDays") ?: 0,
            pagesThisWeek = card.int("pagesThisWeek") ?: 0
        )
    }
}
