/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source-level ratchets (audit permanent guard 3), plain JVM, no Android.
 *
 * - `runBlocking` in app code blocks whatever thread calls it, usually main or a
 *   Hilt provider during cold start. The existing uses are frozen per file at
 *   today's count: a new one fails here. Lower a number when you remove one.
 * - `allowMainThreadQueries()` turned Room's main-thread check off app-wide;
 *   it is banned outside tests.
 * - Boolean fields on `*State` data classes under `presentation/` are UI flags;
 *   screens model their modes as sealed state machines (docs/state-machines.md).
 *   Existing ones are frozen per file like `runBlocking`.
 * - TODO/FIXME/HACK must link the issue that tracks it (`#123` or an issues URL).
 *
 * Comments, KDoc and imports are ignored, except by the TODO check.
 */
class SourceGuardTest {

    private val allowedRunBlocking = mapOf(
        "src/main/java/com/skald/data/llm/IsolatedVulkanGenerator.kt" to 2,
        "src/main/java/com/skald/data/llm/OnDeviceLlm.kt" to 1,
        "src/main/java/com/skald/data/analysis/EmbeddingEngineProvider.kt" to 2,
        "src/main/java/com/skald/data/tts/CharacterAnalyzerProvider.kt" to 6,
        "src/main/java/com/skald/domain/tts/narration/analysis/LlamaCharacterAnalyzer.kt" to 1
    )

    private val allowedStateBooleans = mapOf(
        "src/main/java/com/skald/presentation/book_info/BookInfoState.kt" to 1,
        "src/main/java/com/skald/presentation/browse/BrowseState.kt" to 6,
        "src/main/java/com/skald/presentation/chapters/ChaptersState.kt" to 1,
        "src/main/java/com/skald/presentation/character/CharacterModel.kt" to 2,
        "src/main/java/com/skald/presentation/chat/ChatModel.kt" to 2,
        "src/main/java/com/skald/presentation/hardware_ranking/HardwareRankingModel.kt" to 1,
        "src/main/java/com/skald/presentation/history/HistoryState.kt" to 4,
        "src/main/java/com/skald/presentation/library/LibraryState.kt" to 3,
        "src/main/java/com/skald/presentation/mascot/MascotStatusController.kt" to 1,
        "src/main/java/com/skald/presentation/model_browser/ModelBrowserModel.kt" to 3,
        "src/main/java/com/skald/presentation/novel_search/NovelSearchState.kt" to 4,
        "src/main/java/com/skald/presentation/online/OnlineModel.kt" to 6,
        "src/main/java/com/skald/presentation/online/OnlineSearchModel.kt" to 2,
        "src/main/java/com/skald/presentation/reader/ReaderState.kt" to 4,
        "src/main/java/com/skald/presentation/settings/SettingsState.kt" to 1
    )

    /** Unit tests run with the module directory as working directory. */
    private val moduleDir: File = File("src").absoluteFile.takeIf { it.isDirectory }?.parentFile
        ?: File("app").absoluteFile

    private fun appSources(): List<File> = listOf("main", "full", "fdroid")
        .map { File(moduleDir, "src/$it") }
        .filter { it.isDirectory }
        .flatMap { root -> root.walkTopDown().filter { it.isFile && it.extension in setOf("kt", "java") }.toList() }

    private fun codeLines(file: File): List<String> = file.readLines()
        .map { it.trim() }
        .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") || it.startsWith("import ") }

    private fun File.key() = relativeTo(moduleDir).invariantSeparatorsPath

    private fun count(file: File, token: Regex) = codeLines(file).sumOf { token.findAll(it).count() }

    @Test
    fun `sources are found`() {
        assertTrue("no sources under ${moduleDir.absolutePath}", appSources().size > 100)
    }

    @Test
    fun `no new runBlocking in app code`() {
        val token = Regex("""\brunBlocking\b""")
        val found = appSources().associate { it.key() to count(it, token) }.filterValues { it > 0 }
        val over = found.filter { (path, n) -> n > (allowedRunBlocking[path] ?: 0) }
        assertEquals(
            "runBlocking added. Make the caller suspend, or seed from a flow, instead.",
            emptyMap<String, Int>(),
            over
        )
    }

    @Test
    fun `allowMainThreadQueries stays out of app code`() {
        val token = Regex("""\ballowMainThreadQueries\b""")
        val offenders = appSources().filter { count(it, token) > 0 }.map { it.key() }
        assertEquals(emptyList<String>(), offenders)
    }

    @Test
    fun `no new Boolean flags on presentation state classes`() {
        val found = appSources()
            .filter { "/presentation/" in it.invariantSeparatorsPath }
            .associate { it.key() to stateBooleans(it.readText()) }
            .filterValues { it > 0 }
        val over = found.filter { (path, n) -> n > (allowedStateBooleans[path] ?: 0) }
        assertEquals(
            "Boolean added to a *State data class. Model the mode as a sealed state instead.",
            emptyMap<String, Int>(),
            over
        )
    }

    @Test
    fun `state Boolean counter sees constructor params only`() {
        val src = """
            data class FooState(
                val loading: Boolean = false,
                val error: Boolean?,
                val items: List<Pair<Int, Int>> = emptyList()
            ) { val derived: Boolean get() = true }
            data class Foo(val flag: Boolean)
        """
        assertEquals(2, stateBooleans(src))
    }

    @Test
    fun `TODO FIXME HACK link an issue`() {
        val marker = Regex("""\b(TODO|FIXME|HACK)\b""")
        val link = Regex("""#\d+|github\.com/[^\s]+/issues/\d+""")
        val offenders = appSources().flatMap { file ->
            file.readLines().mapIndexedNotNull { i, line ->
                "${file.key()}:${i + 1}".takeIf { marker.containsMatchIn(line) && !link.containsMatchIn(line) }
            }
        }
        assertEquals("File an issue and link it on the same line, e.g. // TODO see #12", emptyList<String>(), offenders)
    }

    /** Boolean-typed constructor params of every `data class *State(...)` in [source]. */
    private fun stateBooleans(source: String): Int {
        val header = Regex("""data class \w*State\s*(?:<[^>]*>)?\s*(?:\w+\s+)*\(""")
        val boolean = Regex(""":\s*Boolean\b""")
        return header.findAll(source).sumOf { match ->
            var depth = 1
            var end = match.range.last + 1
            while (depth > 0) {
                when (source[end]) {
                    '(' -> depth++
                    ')' -> depth--
                }
                end++
            }
            boolean.findAll(source.substring(match.range.last + 1, end)).count()
        }
    }
}
