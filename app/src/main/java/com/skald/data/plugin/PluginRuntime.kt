/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import com.skald.data.source.SourceCatalog
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Loads the plugins at app start and keeps the app in step with them:
 * enabled source plugins are listed in [SourceCatalog]. Filters and widgets
 * are read from the registry when used, so they need no syncing.
 */
@Singleton
class PluginRuntime @Inject constructor(
    private val registry: PluginRegistry,
    private val host: PluginHost
) {
    private val started = AtomicBoolean(false)

    /** Refreshes the registry, then follows it for the life of the process. Call once. */
    suspend fun run() {
        if (!started.compareAndSet(false, true)) return
        registry.refresh()
        registry.plugins
            .map { list -> list.filter { it.usable && it.manifest.kind == PluginKind.SOURCE }.mapNotNull { it.loaded } }
            .distinctUntilChanged { a, b -> a.map { it.sha256 } == b.map { it.sha256 } }
            .collect { sources -> SourceCatalog.setPluginSources(sources.map { PluginOnlineSource(it, host) }) }
    }
}
