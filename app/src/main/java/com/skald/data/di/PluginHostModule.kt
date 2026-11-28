/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.di

import android.content.Context
import android.content.res.AssetManager
import com.skald.data.plugin.FilePluginKvStore
import com.skald.data.plugin.aot.AotPlugins
import com.skald.data.plugin.OkHttpPluginNetwork
import com.skald.data.plugin.PluginAssets
import com.skald.data.plugin.PluginHost
import com.skald.data.plugin.PluginLog
import com.skald.data.plugin.PluginRegistry
import com.skald.data.plugin.PluginServices
import com.skald.data.plugin.RepositoryPluginActivityAccess
import com.skald.data.plugin.PluginBookAccess
import com.skald.data.plugin.PluginTextFilters
import com.skald.data.plugin.RealPluginRepository
import com.skald.data.plugin.RepositoryPluginBookAccess
import com.skald.domain.plugin.TextFilters
import com.skald.domain.repository.BookRepository
import com.skald.domain.repository.HistoryRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.io.FileNotFoundException
import javax.inject.Singleton

/** WASM plugin runtime (docs/plugins.md). UI-facing repositories build on [PluginRegistry]. */
@Module
@InstallIn(SingletonComponent::class)
object PluginHostModule {

    @Provides
    @Singleton
    fun providePluginKvStore(@ApplicationContext context: Context): FilePluginKvStore =
        FilePluginKvStore(File(context.filesDir, "plugin-data"))

    @Provides
    @Singleton
    fun providePluginNetwork(): OkHttpPluginNetwork = OkHttpPluginNetwork()

    @Provides
    @Singleton
    fun providePluginBookAccess(books: BookRepository): PluginBookAccess = RepositoryPluginBookAccess(books)

    @Provides
    @Singleton
    fun providePluginHost(
        network: OkHttpPluginNetwork,
        kv: FilePluginKvStore,
        books: PluginBookAccess,
        history: HistoryRepository
    ): PluginHost = PluginHost(
        PluginServices(
            http = network,
            kv = kv,
            books = books,
            activity = RepositoryPluginActivityAccess(history),
            log = PluginLog { id, level, message ->
                android.util.Log.println(LOG_PRIORITY.getOrElse(level) { android.util.Log.INFO }, "Plugin/$id", message)
            }
        ),
        // Bundled plugins run as build-time compiled code (scripts/ChicoryAot.java).
        compiledMachines = { sha256 -> AotPlugins.machineFor(sha256) }
    )

    @Provides
    @Singleton
    fun providePluginRegistry(
        @ApplicationContext context: Context,
        host: PluginHost,
        network: OkHttpPluginNetwork
    ): PluginRegistry = PluginRegistry(
        host = host,
        assets = AssetPluginAssets(context.assets),
        root = File(context.filesDir, "plugins"),
        fetcher = network
    )

    @Provides
    @Singleton
    fun provideTextFilters(registry: PluginRegistry, host: PluginHost): TextFilters = PluginTextFilters(registry, host)

    @Provides
    @Singleton
    fun provideRealPluginRepository(
        registry: PluginRegistry,
        host: PluginHost,
        books: PluginBookAccess,
        history: HistoryRepository
    ): RealPluginRepository = RealPluginRepository(registry, host, books, lastOpenedBook = {
        history.getHistory().getOrNull()?.maxByOrNull { it.time }?.book?.id
    })

    private val LOG_PRIORITY = listOf(android.util.Log.DEBUG, android.util.Log.INFO, android.util.Log.WARN, android.util.Log.ERROR)
}

/** Bundled plugins under `assets/plugins/<id>/`. */
private class AssetPluginAssets(private val assets: AssetManager) : PluginAssets {
    override fun ids(): List<String> = assets.list(DIR)?.toList().orEmpty()

    override fun read(id: String, file: String): ByteArray? = try {
        assets.open("$DIR/$id/$file").use { it.readBytes() }
    } catch (e: FileNotFoundException) {
        null
    }

    private companion object {
        const val DIR = "plugins"
    }
}
