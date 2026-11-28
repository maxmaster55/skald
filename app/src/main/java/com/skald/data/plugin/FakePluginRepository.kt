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
import com.skald.domain.plugin.PluginRepository
import com.skald.domain.plugin.ReadingStatsWidget
import com.skald.domain.plugin.SourceHealth
import com.skald.domain.plugin.SourceStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory plugin host used until the wasm host is bound (see PluginModule).
 * Delays mimic network and verification time so loading states get exercised.
 */
@Singleton
class FakePluginRepository @Inject constructor() : PluginRepository {

    private val state = MutableStateFlow(FakePluginSamples.installed)
    /** Plugin ids whose update just fixed a broken source. */
    private val justFixed = MutableStateFlow(emptySet<String>())

    override val plugins: StateFlow<List<PluginInfo>> = state.asStateFlow()

    override suspend fun setEnabled(id: String, enabled: Boolean) {
        state.update { list -> list.map { if (it.id == id) it.copy(enabled = enabled) else it } }
    }

    override suspend fun update(id: String): Result<PluginInfo> {
        delay(1_200)
        val current = state.value.firstOrNull { it.id == id }
            ?: return Result.failure(IllegalArgumentException("No plugin $id"))
        val next = current.updateVersion ?: return Result.success(current)
        val updated = current.copy(
            version = next,
            updateVersion = null,
            updateNote = null,
            health = SourceHealth.HEALTHY
        )
        if (current.health == SourceHealth.BROKEN) justFixed.update { it + id }
        state.update { list -> list.map { if (it.id == id) updated else it } }
        return Result.success(updated)
    }

    override suspend fun uninstall(id: String) {
        state.update { list -> list.filterNot { it.id == id } }
    }

    override suspend fun restore(plugin: PluginInfo) {
        state.update { list -> if (list.any { it.id == plugin.id }) list else list + plugin }
    }

    override suspend fun fetchManifest(url: String): Result<PluginManifest> {
        delay(900)
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("Plugins install over https only"))
        }
        return Result.success(FakePluginSamples.manifestFor(trimmed))
    }

    override suspend fun install(manifest: PluginManifest): Result<PluginInfo> {
        delay(700)
        val plugin = PluginInfo(
            id = manifest.id,
            name = manifest.name,
            author = manifest.author,
            kind = manifest.kind,
            version = manifest.version,
            enabled = true,
            permissions = manifest.permissions
        )
        state.update { list -> list.filterNot { it.id == plugin.id } + plugin }
        return Result.success(plugin)
    }

    override fun sourceHealth(sourceId: String): Flow<SourceStatus?> =
        kotlinx.coroutines.flow.combine(state, justFixed) { list, fixed ->
            val plugin = list.firstOrNull { sourceId in it.sourceIds && it.enabled }
                ?: return@combine null
            SourceStatus(
                pluginId = plugin.id,
                pluginName = plugin.name,
                health = plugin.health,
                fixedInVersion = plugin.updateVersion.takeIf { plugin.health == SourceHealth.BROKEN },
                justFixed = plugin.id in fixed
            )
        }

    override fun characters(bookId: Int): Flow<CharacterTrackerWidget?> =
        widget("skald.widget.characters") { FakePluginSamples.characters(bookId) }

    override fun readingStats(): Flow<ReadingStatsWidget?> =
        widget("skald.widget.stats") { FakePluginSamples.stats }

    private fun <T> widget(id: String, output: () -> T): Flow<T?> = state.map { list ->
        list.firstOrNull { it.id == id && it.kind == PluginKind.WIDGET && it.enabled }?.let { output() }
    }
}
