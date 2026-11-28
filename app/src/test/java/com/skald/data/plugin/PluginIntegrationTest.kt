/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import androidx.compose.ui.text.AnnotatedString
import com.skald.domain.model.reader.ReaderText
import com.skald.domain.plugin.PluginKind as UiKind
import com.skald.domain.plugin.PluginPermission as UiPermission
import com.skald.domain.plugin.SourceHealth
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Text filters, the UI repository and widget cards over real (WAT) plugins. */
class PluginIntegrationTest {

    private val root: File = Files.createTempDirectory("plugins").toFile()
    private val host = PluginHost(PluginServices({ _, _, _, _, _ -> error("no http") }, InMemoryKv(), PluginBookAccess.NONE))

    @After fun cleanup() { root.deleteRecursively() }

    private class Bundle(val manifest: String, val wasm: ByteArray)

    private fun registry(vararg plugins: Pair<String, Bundle>): PluginRegistry {
        val byId = plugins.toMap()
        val assets = object : PluginAssets {
            override fun ids() = byId.keys.toList()
            override fun read(id: String, file: String) = when (file) {
                "plugin.json" -> byId[id]?.manifest?.encodeToByteArray()
                "plugin.wasm" -> byId[id]?.wasm
                else -> null
            }
        }
        return PluginRegistry(host, assets, root, { url, _ -> throw java.io.IOException("offline $url") }, Dispatchers.Unconfined)
            .also { runBlocking { it.refresh() } }
    }

    private fun bundle(id: String, kind: String, wasm: ByteArray, extra: String = "") =
        id to Bundle("""{"id":"$id","name":"$id","version":"1.0.0","kind":"$kind"$extra}""", wasm)

    private fun constFilter(id: String, out: String, stage: String? = null) =
        bundle(id, "filter", WatPlugins.constant("""{"ok":${Json.encodeToString(String.serializer(), out)}}"""),
            stage?.let { ""","stage":"$it"""" } ?: "")

    private fun text(vararg lines: String) = lines.map { ReaderText.Text(AnnotatedString(it)) }

    @Test fun `display filters keep item count and leave chapters alone`() = runBlocking {
        val filters = PluginTextFilters(registry(constFilter("a.filter", "X\nY")), host)
        val chapter = ReaderText.Chapter(title = "One", nested = false)
        val input = listOf<ReaderText>(chapter) + text("a", "b", "c") + ReaderText.Separator + text("d")
        val out = filters.forDisplay(1, input)
        assertEquals(input.size, out.size)
        assertSame(chapter, out[0])
        assertEquals(listOf("X", "Y", ""), out.subList(1, 4).map { (it as ReaderText.Text).line.text })
        assertSame(ReaderText.Separator, out[4])
        assertEquals("X\nY", (out[5] as ReaderText.Text).line.text)
    }

    @Test fun `filters run in id order, by stage, and failures keep the text`() = runBlocking {
        val reg = registry(
            constFilter("b.second", "second"),
            constFilter("a.first", "first"),
            constFilter("c.speech", "spoken", stage = "speech"),
            bundle("d.broken", "filter", WatPlugins.trap)
        )
        val filters = PluginTextFilters(reg, host)
        assertEquals("second", (filters.forDisplay(1, text("x"))[0] as ReaderText.Text).line.text)
        assertEquals("spoken", filters.forSpeech(1, "hello"))
        assertEquals("spoken", filters.forSpeech(1, "hello", includeDisplay = true)) // display first, then speech

        // The reader's progressive flow: one emission per change, nearest the focus first, same size.
        val updates = filters.forDisplayUpdates(1, text("p", "q"), focusIndex = 1).toList()
        assertEquals(1, updates.size)
        assertEquals(listOf("second", ""), updates.last().map { (it as ReaderText.Text).line.text })
        // Cached now: an identical request is answered at once.
        assertEquals(updates.last().map { (it as ReaderText.Text).line.text },
            filters.forDisplay(1, text("p", "q")).map { (it as ReaderText.Text).line.text })

        val blanking = PluginTextFilters(registry(constFilter("e.blank", "", stage = "speech")), host)
        assertEquals("never silent", blanking.forSpeech(1, "never silent"))

        val onlyBroken = PluginTextFilters(registry(bundle("d.broken", "filter", WatPlugins.trap)), host)
        val input = text("keep me")
        assertSame(input[0], onlyBroken.forDisplay(1, input)[0])
        assertEquals("unchanged", onlyBroken.forSpeech(1, "unchanged"))
    }

    @Test fun `no filters means the same list back`() = runBlocking {
        val input = text("a")
        assertSame(input, PluginTextFilters(registry(), host).forDisplay(1, input))
        assertTrue(PluginTextFilters(registry(), host).forDisplayUpdates(1, input, 0).toList().isEmpty())
    }

    @Test fun `fit pads and merges`() {
        assertEquals(listOf("a", "", ""), PluginTextFilters.fit(listOf("a"), 3))
        assertEquals(listOf("a", "b\nc"), PluginTextFilters.fit(listOf("a", "b", "c"), 2))
        assertEquals(listOf("a", "b"), PluginTextFilters.fit(listOf("a", "", "b"), 2)) // extra blank paragraph dropped
        assertEquals(listOf("", ""), PluginTextFilters.fit(listOf("", "", ""), 2))
    }

    @Test fun `repository maps plugins, health and soft uninstall`() = runBlocking {
        val reg = registry(
            bundle("dev.src", "source", WatPlugins.trap, ""","permissions":["http"],"allowedHosts":["api.x.com"]"""),
            bundle("dev.wid", "widget", WatPlugins.constant("""{"ok":{"type":"stats","minutesThisWeek":5,"streakDays":2}}"""),
                ""","permissions":["book","activity"]""")
        )
        val repo = RealPluginRepository(reg, host, PluginBookAccess.NONE, lastOpenedBook = { 7 })
        val list = withTimeout(5_000) { repo.plugins.first { it.size == 2 } }
        val src = list.first { it.id == "dev.src" }
        assertEquals(UiKind.SOURCE, src.kind)
        assertEquals(listOf("plugin:dev.src"), src.sourceIds)
        assertEquals(listOf<UiPermission>(UiPermission.Network(listOf("api.x.com"))), src.permissions)
        assertEquals(SourceHealth.HEALTHY, src.health)

        // Three failed calls in a row: the source shows as broken.
        repeat(3) { runCatching { host.invoke(reg.get("dev.src")!!.loaded!!, "search") } }
        val status = withTimeout(5_000) { repo.sourceHealth("plugin:dev.src").first { it?.health == SourceHealth.BROKEN } }
        assertEquals("dev.src", status!!.pluginId)
        assertNull(repo.sourceHealth("gutenberg").first())

        val stats = withTimeout(5_000) { repo.readingStats().first { it != null } }!!
        assertEquals(5, stats.minutesThisWeek)
        assertEquals(2, stats.streakDays)
        assertNull(repo.characters(7).first()) // no widget makes character cards

        val widget = list.first { it.id == "dev.wid" }
        repo.uninstall("dev.wid")
        withTimeout(5_000) { repo.plugins.first { l -> l.none { it.id == "dev.wid" } } }
        repo.restore(widget)
        withTimeout(5_000) { repo.plugins.first { l -> l.any { it.id == "dev.wid" } } }
        Unit
    }

    @Test fun `character cards map numbers and titles`() {
        val card = Json.parseToJsonElement(
            """{"type":"characters","characters":[
               {"name":"Paul","note":"heir","mentions":4,"firstSeenChapter":1,"inThisChapter":true},
               {"name":"Jessica","firstSeenChapter":"Prologue"},{"note":"no name"}]}"""
        ).jsonObject
        val w = RealPluginRepository.toCharacters(3, card)
        assertEquals(listOf("Paul", "Jessica"), w.characters.map { it.name })
        assertEquals("Ch. 1", w.characters[0].firstSeenChapter)
        assertEquals("Prologue", w.characters[1].firstSeenChapter)
        assertTrue(w.characters[0].inThisChapter)
        assertEquals(0, w.characters[1].mentions)
    }
}
