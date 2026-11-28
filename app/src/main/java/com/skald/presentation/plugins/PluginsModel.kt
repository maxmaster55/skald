/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.plugins

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.domain.plugin.PluginInfo
import com.skald.domain.plugin.PluginManifest
import com.skald.domain.plugin.PluginRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The install-from-URL flow: type a link, review what it asks for, install. */
sealed interface InstallFlow {
    data object Closed : InstallFlow
    data class EnterUrl(
        val url: String = "",
        val loading: Boolean = false,
        val error: String? = null
    ) : InstallFlow
    data class Review(val manifest: PluginManifest, val installing: Boolean = false) : InstallFlow
}

sealed interface PluginsEffect {
    data class Installed(val name: String) : PluginsEffect
    data class Updated(val name: String, val version: String) : PluginsEffect
    data class Uninstalled(val plugin: PluginInfo) : PluginsEffect
    data class Failed(val message: String) : PluginsEffect
}

@HiltViewModel
class PluginsModel @Inject constructor(
    private val repository: PluginRepository
) : ViewModel() {

    val plugins: StateFlow<List<PluginInfo>> = repository.plugins

    private val _updating = MutableStateFlow(emptySet<String>())
    /** Plugin ids with an update in flight, so their row shows progress. */
    val updating: StateFlow<Set<String>> = _updating.asStateFlow()

    private val _install = MutableStateFlow<InstallFlow>(InstallFlow.Closed)
    val install: StateFlow<InstallFlow> = _install.asStateFlow()

    private val _effects = Channel<PluginsEffect>(8, BufferOverflow.DROP_OLDEST)
    val effects = _effects.receiveAsFlow()

    fun setEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch { repository.setEnabled(id, enabled) }
    }

    fun update(id: String) {
        if (id in _updating.value) return
        _updating.update { it + id }
        viewModelScope.launch {
            repository.update(id)
                .onSuccess { _effects.send(PluginsEffect.Updated(it.name, it.version)) }
                .onFailure { _effects.send(PluginsEffect.Failed(it.message.orEmpty())) }
            _updating.update { it - id }
        }
    }

    /** Removes at once; the screen offers Undo, which calls [restore]. */
    fun uninstall(plugin: PluginInfo) {
        viewModelScope.launch {
            repository.uninstall(plugin.id)
            _effects.send(PluginsEffect.Uninstalled(plugin))
        }
    }

    fun restore(plugin: PluginInfo) {
        viewModelScope.launch { repository.restore(plugin) }
    }

    fun openInstall() {
        _install.value = InstallFlow.EnterUrl()
    }

    fun closeInstall() {
        _install.value = InstallFlow.Closed
    }

    fun onUrlChange(url: String) {
        _install.update { flow ->
            // Typing clears a stale error rather than leaving it red under new text.
            if (flow is InstallFlow.EnterUrl && !flow.loading) flow.copy(url = url, error = null) else flow
        }
    }

    fun fetchManifest() {
        val flow = _install.value as? InstallFlow.EnterUrl ?: return
        if (flow.loading || flow.url.isBlank()) return
        _install.value = flow.copy(loading = true, error = null)
        viewModelScope.launch {
            repository.fetchManifest(flow.url)
                .onSuccess { _install.value = InstallFlow.Review(it) }
                .onFailure {
                    _install.value = flow.copy(loading = false, error = it.message.orEmpty())
                }
        }
    }

    fun confirmInstall() {
        val flow = _install.value as? InstallFlow.Review ?: return
        if (flow.installing) return
        _install.value = flow.copy(installing = true)
        viewModelScope.launch {
            repository.install(flow.manifest)
                .onSuccess {
                    _install.value = InstallFlow.Closed
                    _effects.send(PluginsEffect.Installed(it.name))
                }
                .onFailure {
                    _install.value = flow.copy(installing = false)
                    _effects.send(PluginsEffect.Failed(it.message.orEmpty()))
                }
        }
    }
}

/** Read-only widget output plus the one action the catalog banner needs. */
@HiltViewModel
class PluginWidgetsModel @Inject constructor(
    private val repository: PluginRepository
) : ViewModel() {
    fun characters(bookId: Int) = repository.characters(bookId)
    fun readingStats() = repository.readingStats()
    fun sourceHealth(sourceId: String) = repository.sourceHealth(sourceId)

    private val _updating = MutableStateFlow(emptySet<String>())
    val updating: StateFlow<Set<String>> = _updating.asStateFlow()

    fun update(pluginId: String) {
        if (pluginId in _updating.value) return
        _updating.update { it + pluginId }
        viewModelScope.launch {
            repository.update(pluginId)
            _updating.update { it - pluginId }
        }
    }
}
