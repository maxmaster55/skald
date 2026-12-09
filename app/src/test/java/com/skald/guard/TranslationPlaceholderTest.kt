/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.guard

import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Every translated string must use the same format placeholders as the English
 * default, or `getString(id, args)` crashes (or drops an argument) in that locale.
 *
 * - `<string>`: the placeholder multiset (`%1$s`, `%d`, `%%`, ...) must match exactly.
 * - `<plurals>`: the `other` item must carry the default `other` placeholders; other
 *   quantities may omit the number (Arabic "one"/"two") but never add a placeholder.
 */
class TranslationPlaceholderTest {

    private val moduleDir: File = File("src").absoluteFile.takeIf { it.isDirectory }?.parentFile
        ?: File("app").absoluteFile
    private val resDir = File(moduleDir, "src/main/res")
    private val placeholder = Regex("""%(\d+\$)?[-#+ 0,(]*\d*(\.\d+)?[a-zA-Z%]""")

    private class Res(val strings: Map<String, String>, val plurals: Map<String, Map<String, String>>)

    private fun parse(file: File): Res {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val strings = mutableMapOf<String, String>()
        val plurals = mutableMapOf<String, Map<String, String>>()
        val nodes = doc.documentElement.childNodes
        for (i in 0 until nodes.length) {
            val e = nodes.item(i) as? Element ?: continue
            if (e.getAttribute("translatable") == "false") continue
            when (e.tagName) {
                "string" -> strings[e.getAttribute("name")] = e.textContent
                "plurals" -> {
                    val items = e.getElementsByTagName("item")
                    plurals[e.getAttribute("name")] = (0 until items.length)
                        .map { items.item(it) as Element }
                        .associate { it.getAttribute("quantity") to it.textContent }
                }
            }
        }
        return Res(strings, plurals)
    }

    private fun placeholders(text: String): List<String> = placeholder.findAll(text).map { it.value }.sorted().toList()

    @Test
    fun translationsKeepDefaultPlaceholders() {
        val default = parse(File(resDir, "values/strings.xml"))
        val locales = resDir.listFiles { f -> f.name.startsWith("values-") }!!
            .filter { File(it, "strings.xml").isFile }
            .sortedBy { it.name }
        assertTrue("no translated strings.xml found under $resDir", locales.isNotEmpty())

        val problems = mutableListOf<String>()
        for (dir in locales) {
            val locale = dir.name
            val res = parse(File(dir, "strings.xml"))
            for ((name, text) in res.strings) {
                val expected = default.strings[name] ?: continue
                if (placeholders(text) != placeholders(expected)) {
                    problems += "$locale/$name: ${placeholders(text)} != default ${placeholders(expected)}"
                }
            }
            for ((name, items) in res.plurals) {
                val expected = default.plurals[name]?.get("other") ?: continue
                val allowed = placeholders(expected)
                val other = items["other"]
                if (other == null || placeholders(other).toSet() != allowed.toSet()) {
                    problems += "$locale/$name[other]: ${other?.let(::placeholders)} != default $allowed"
                }
                items.filterValues { !allowed.containsAll(placeholders(it)) }.keys.forEach {
                    problems += "$locale/$name[$it]: adds a placeholder not in default $allowed"
                }
            }
        }
        assertTrue(problems.joinToString("\n", "Placeholder mismatches:\n"), problems.isEmpty())
    }
}
