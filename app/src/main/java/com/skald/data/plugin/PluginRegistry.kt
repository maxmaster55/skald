/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import java.io.File
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

enum class PluginOrigin { BUNDLED, INSTALLED }

/** One known plugin. [loaded] is null when it failed to load; [error] says why. */
data class InstalledPlugin(
    val manifest: PluginManifest,
    val origin: PluginOrigin,
    val sha256: String,
    val enabled: Boolean,
    val loaded: LoadedPlugin?,
    val error: String?,
    /** Manifest URL it was installed from (update channel); null for bundled ones. */
    val sourceUrl: String?
) {
    val id: String get() = manifest.id
    val usable: Boolean get() = enabled && loaded != null
}

/** Read-only plugins shipped in the APK under `assets/plugins/<id>/`. */
interface PluginAssets {
    fun ids(): List<String>
    fun read(id: String, file: String): ByteArray?

    companion object {
        val NONE = object : PluginAssets {
            override fun ids() = emptyList<String>()
            override fun read(id: String, file: String): ByteArray? = null
        }
    }
}

/** One plugin listed in a catalog (`index.json`); [manifest] is resolved to an absolute URL. */
@Serializable
data class PluginCatalogEntry(
    val id: String,
    val name: String,
    val version: String,
    val kind: PluginKind,
    val description: String? = null,
    val permissions: Set<PluginPermission> = emptySet(),
    val allowedHosts: List<String> = emptyList(),
    val sha256: String? = null,
    val manifest: String,
    val size: Long? = null
)

/** Blocking download; must fail rather than return more than [maxBytes]. */
fun interface PluginFetcher {
    fun fetch(url: String, maxBytes: Int): ByteArray
}

/**
 * Finds bundled and installed plugins, loads them into [host], and installs
 * or updates plugins from a manifest URL. Installed plugins live in
 * `root/<id>/` and override a bundled plugin with the same id.
 */
class PluginRegistry(
    private val host: PluginHost,
    private val assets: PluginAssets,
    private val root: File,
    private val fetcher: PluginFetcher,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Catalog that lists installable plugins and is the update channel for bundled ones. */
    val catalogUrl: String = DEFAULT_CATALOG_URL
) {
    private val mutex = Mutex()
    private val _plugins = MutableStateFlow<List<InstalledPlugin>>(emptyList())
    val plugins: StateFlow<List<InstalledPlugin>> = _plugins.asStateFlow()

    fun get(id: String): InstalledPlugin? = _plugins.value.firstOrNull { it.id == id }

    /** Enabled, loaded plugins of [kind]. */
    fun usable(kind: PluginKind): List<LoadedPlugin> =
        _plugins.value.filter { it.usable && it.manifest.kind == kind }.mapNotNull { it.loaded }

    suspend fun refresh() = mutex.withLock { withContext(io) { rescan() } }

    /** Downloads and validates the manifest at [url] without installing anything. */
    suspend fun fetchManifest(url: String): Result<PluginManifest> = withContext(io) {
        runCatching { fetchRemoteManifest(url) }
    }

    /** Installs (or replaces) the plugin whose manifest is at [manifestUrl]. */
    suspend fun install(manifestUrl: String): Result<InstalledPlugin> = mutex.withLock {
        withContext(io) { runCatching { installLocked(manifestUrl) } }
    }

    /** Plugins listed by [catalogUrl]; entries this host cannot read are skipped. */
    suspend fun catalog(): Result<List<PluginCatalogEntry>> = withContext(io) { runCatching { fetchCatalog() } }

    /** Catalog entries newer than what is installed, by plugin id (one catalog fetch). */
    suspend fun availableUpdates(): Result<Map<String, PluginCatalogEntry>> = withContext(io) {
        runCatching {
            val installed = _plugins.value.associateBy { it.id }
            fetchCatalog().filter { entry ->
                val current = installed[entry.id] ?: return@filter false
                runCatching { PluginVersion.parse(entry.version) > current.manifest.parsedVersion }.getOrDefault(false)
            }.associateBy { it.id }
        }
    }

    /** The newer remote manifest for [id], or null when it is up to date. */
    suspend fun checkUpdate(id: String): Result<PluginManifest?> = withContext(io) {
        runCatching { newerManifest(id)?.first }
    }

    /** Installs the update for [id] if there is one; returns the (possibly unchanged) plugin. */
    suspend fun update(id: String): Result<InstalledPlugin> {
        val (_, url) = withContext(io) { runCatching { newerManifest(id) } }.getOrElse { return Result.failure(it) }
            ?: return Result.success(get(id)!!)
        return install(url)
    }

    /**
     * Removes [id] so that [restore] can bring it back: an installed plugin is
     * moved to the trash (one copy per id), a bundled one is hidden.
     */
    suspend fun uninstall(id: String): Result<Unit> = mutex.withLock {
        withContext(io) {
            runCatching {
                val current = get(id) ?: throw PluginException.Install("unknown plugin $id")
                when (current.origin) {
                    PluginOrigin.INSTALLED -> {
                        val trash = File(trashDir, id)
                        trash.deleteRecursively()
                        trashDir.mkdirs()
                        if (!pluginDir(id).renameTo(trash)) throw PluginException.Install("cannot remove $id")
                    }
                    PluginOrigin.BUNDLED -> writeState(readState().let { it.copy(removed = it.removed + id) })
                }
                rescan()
            }
        }
    }

    /** Undoes [uninstall]. */
    suspend fun restore(id: String): Result<Unit> = mutex.withLock {
        withContext(io) {
            runCatching {
                val trash = File(trashDir, id)
                if (trash.isDirectory) swapInto(trash, pluginDir(id))
                writeState(readState().let { it.copy(removed = it.removed - id) })
                rescan()
                if (get(id) == null) throw PluginException.Install("nothing to restore for $id")
            }
        }
    }

    suspend fun setEnabled(id: String, enabled: Boolean) = mutex.withLock {
        withContext(io) {
            val state = readState()
            writeState(state.copy(disabled = if (enabled) state.disabled - id else state.disabled + id))
            _plugins.value = _plugins.value.map { if (it.id == id) it.copy(enabled = enabled) else it }
        }
    }

    // ---- internals (callers hold [mutex] where they mutate) ----------------------------------------

    /** (newer manifest, its URL) for [id], or null when up to date. Installed plugins update from where they came. */
    private fun newerManifest(id: String): Pair<PluginManifest, String>? {
        val current = get(id) ?: throw PluginException.Install("unknown plugin $id")
        val url = current.sourceUrl
            ?: fetchCatalog().firstOrNull { it.id == id }?.manifest
            ?: return null
        val remote = fetchRemoteManifest(url)
        if (remote.id != id) throw PluginException.Install("update for $id carries id ${remote.id}")
        return (remote to url).takeIf { remote.parsedVersion > current.manifest.parsedVersion }
    }

    private fun fetchCatalog(): List<PluginCatalogEntry> {
        requireHttps(catalogUrl)
        val root = PluginManifest.json.parseToJsonElement(fetcher.fetch(catalogUrl, MAX_CATALOG_BYTES).decodeToString())
        val entries = (root as? JsonObject)?.get("plugins") as? JsonArray
            ?: throw PluginException.Install("catalog $catalogUrl has no plugins list")
        val base = URI(catalogUrl)
        return entries.mapNotNull { e ->
            runCatching { PluginManifest.json.decodeFromJsonElement(PluginCatalogEntry.serializer(), e) }.getOrNull()
                ?.let { it.copy(manifest = base.resolve(it.manifest).toString()) }
        }
    }

    private fun fetchRemoteManifest(url: String): PluginManifest {
        requireHttps(url)
        val m = PluginManifest.parse(fetcher.fetch(url, MAX_MANIFEST_BYTES).decodeToString()).validate()
        if (m.sha256 == null) throw PluginException.InvalidManifest("${m.id}: URL installs need a sha256")
        return m
    }

    private fun installLocked(manifestUrl: String): InstalledPlugin {
        val remote = fetchRemoteManifest(manifestUrl)
        val wasmUrl = URI(manifestUrl).resolve(remote.wasm).toString()
        requireHttps(wasmUrl)
        val wasm = fetcher.fetch(wasmUrl, MAX_WASM_BYTES)
        // load() checks sha256, permissions and linking before anything touches disk.
        host.load(remote, wasm)
        val stored = remote.copy(wasm = PluginManifest.DEFAULT_WASM)

        root.mkdirs()
        val staging = File(root, ".staging-${UUID.randomUUID()}")
        try {
            staging.mkdirs()
            File(staging, PluginManifest.DEFAULT_WASM).writeBytes(wasm)
            File(staging, PluginManifest.FILE_NAME).writeText(PluginManifest.json.encodeToString(PluginManifest.serializer(), stored))
            swapInto(staging, pluginDir(remote.id))
        } finally {
            staging.deleteRecursively()
        }
        File(trashDir, remote.id).deleteRecursively()
        writeState(readState().let { it.copy(sources = it.sources + (remote.id to manifestUrl), removed = it.removed - remote.id) })
        rescan()
        return get(remote.id) ?: throw PluginException.Install("${remote.id} vanished after install")
    }

    /** Replaces [target] with [staging] so a crash leaves either the old or the new plugin. */
    private fun swapInto(staging: File, target: File) {
        val old = File(root, ".old-${UUID.randomUUID()}")
        if (target.exists() && !target.renameTo(old)) throw PluginException.Install("cannot move old ${target.name}")
        if (!staging.renameTo(target)) {
            old.renameTo(target)
            throw PluginException.Install("cannot move ${target.name} into place")
        }
        old.deleteRecursively()
    }

    private fun rescan() {
        val state = readState()
        val installedIds = root.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }?.map { it.name }.orEmpty()
        val bundledIds = runCatching { assets.ids() }.getOrDefault(emptyList())
        val found = buildMap {
            for (id in bundledIds) if (id !in state.removed) put(id, read(id, PluginOrigin.BUNDLED, state))
            for (id in installedIds) put(id, read(id, PluginOrigin.INSTALLED, state))
        }
        _plugins.value = found.values.filterNotNull().sortedBy { it.manifest.name.lowercase() }
    }

    private fun read(id: String, origin: PluginOrigin, state: RegistryState): InstalledPlugin? {
        val bytesOf = { file: String ->
            when (origin) {
                PluginOrigin.BUNDLED -> assets.read(id, file)
                PluginOrigin.INSTALLED -> File(pluginDir(id), file).takeIf { it.isFile }?.readBytes()
            }
        }
        val manifest = runCatching {
            PluginManifest.parse(bytesOf(PluginManifest.FILE_NAME)?.decodeToString() ?: return null)
        }.getOrElse { return null }
        val wasm = bytesOf(manifest.wasm)
        val loaded = runCatching {
            if (manifest.id != id) throw PluginException.InvalidManifest("directory $id holds manifest ${manifest.id}")
            host.load(manifest, wasm ?: throw PluginException.Install("$id: ${manifest.wasm} missing"))
        }
        return InstalledPlugin(
            manifest = manifest,
            origin = origin,
            sha256 = wasm?.let(PluginHost::sha256Hex).orEmpty(),
            enabled = id !in state.disabled,
            loaded = loaded.getOrNull(),
            error = loaded.exceptionOrNull()?.message,
            sourceUrl = state.sources[id].takeIf { origin == PluginOrigin.INSTALLED }
        )
    }

    private fun pluginDir(id: String): File {
        if (!ID_RE.matches(id)) throw PluginException.Install("bad plugin id $id")
        return File(root, id)
    }

    private fun requireHttps(url: String) {
        if (!url.startsWith("https://")) throw PluginException.Install("plugins install over https only: $url")
    }

    @Serializable
    private data class RegistryState(
        val disabled: Set<String> = emptySet(),
        val sources: Map<String, String> = emptyMap(),
        /** Bundled plugins the user removed. */
        val removed: Set<String> = emptySet()
    )

    private val trashDir get() = File(root, ".trash")

    private val stateFile get() = File(root, ".state.json")

    private fun readState(): RegistryState = runCatching {
        PluginManifest.json.decodeFromString(RegistryState.serializer(), stateFile.readText())
    }.getOrDefault(RegistryState())

    private fun writeState(state: RegistryState) {
        root.mkdirs()
        val tmp = File(root, ".state.json.tmp")
        tmp.writeText(PluginManifest.json.encodeToString(RegistryState.serializer(), state))
        if (!tmp.renameTo(stateFile)) throw PluginException.Install("cannot write plugin state")
    }

    companion object {
        const val DEFAULT_CATALOG_URL = "https://max-server.tail2415f8.ts.net:8420/index.json"
        const val MAX_CATALOG_BYTES = 1024 * 1024
        const val MAX_MANIFEST_BYTES = 64 * 1024
        const val MAX_WASM_BYTES = 16 * 1024 * 1024
        private val ID_RE = Regex("[a-z0-9][a-z0-9_.-]{1,62}[a-z0-9]")
    }
}
