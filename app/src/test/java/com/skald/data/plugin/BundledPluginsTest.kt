/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import androidx.compose.ui.text.AnnotatedString
import com.skald.domain.model.reader.ReaderText
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Every plugin shipped in `src/main/assets/plugins` loads in the host and its
 * offline entry points work (sources need the network and are only loaded).
 * Skipped when no plugins are bundled.
 */
class BundledPluginsTest {

    private val assetsDir = File("src/main/assets/plugins")

    private val book = PluginBook(
        id = 1, title = "Sword", author = "Er Gen",
        chapters = listOf(PluginChapterInfo(0, "Chapter 1"), PluginChapterInfo(1, "Chapter 2")),
        progress = 0.6f
    )
    private val chapters = listOf(
        "Chen Ping'an walked down the alley. Chen Ping'an looked at the old locust tree.\n\"Senior Brother Ning,\" he said.",
        "Ning Yao drew her sword. Chen Ping'an stepped back. Ning Yao smiled at Chen Ping'an."
    )

    @Test fun `bundled plugins load and run offline`(): Unit = runBlocking {
        assumeTrue("no bundled plugins", assetsDir.isDirectory && !assetsDir.list().isNullOrEmpty())
        val root = Files.createTempDirectory("bundled").toFile()
        try {
            val books = object : PluginBookAccess {
                override fun book(bookId: Int) = book.takeIf { bookId == 1 }
                override fun chapterText(bookId: Int, chapter: Int) = chapters.getOrNull(chapter).takeIf { bookId == 1 }
            }
            val host = PluginHost(PluginServices({ _, _, _, _, _ -> error("offline") }, InMemoryKv(), books))
            val assets = object : PluginAssets {
                override fun ids() = assetsDir.list()!!.toList()
                override fun read(id: String, file: String) = File(assetsDir, "$id/$file").takeIf { it.isFile }?.readBytes()
            }
            val registry = PluginRegistry(host, assets, root, { _, _ -> error("offline") }, Dispatchers.Unconfined)
            registry.refresh()

            val all = registry.plugins.value
            assertEquals(assets.ids().size, all.size)
            all.forEach { assertNotNull("${it.id}: ${it.error}", it.loaded) }

            val filters = PluginTextFilters(registry, host)
            val raw = listOf<ReaderText>(ReaderText.Chapter(title = "Chapter 1", nested = false)) +
                "Hello\u200B  world.\nRead more at evil-novel-site.com".split('\n').map { ReaderText.Text(AnnotatedString(it)) }
            val shown = filters.forDisplay(1, raw)
            assertEquals(raw.size, shown.size)
            println("display: " + shown.drop(1).map { (it as ReaderText.Text).line.text })
            println("speech: " + filters.forSpeech(1, "Chen Ping'an met Ning Yao.", includeDisplay = true))

            for (widget in registry.usable(PluginKind.WIDGET)) {
                val card = PluginWidget(widget, host).render(1, 1)
                val type = PluginWidget.typeOf(card)
                println("${widget.manifest.id}: $type")
                when (type) {
                    RealPluginRepository.CARD_CHARACTERS ->
                        assertTrue(RealPluginRepository.toCharacters(1, card).characters.any { it.name.startsWith("Chen") })
                    RealPluginRepository.CARD_STATS -> RealPluginRepository.toStats(card)
                }
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
