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
 *
 * Comments, KDoc and imports are ignored.
 */
class SourceGuardTest {

    private val allowedRunBlocking = mapOf(
        "src/main/java/com/skald/data/llm/IsolatedVulkanGenerator.kt" to 2,
        "src/main/java/com/skald/data/llm/OnDeviceLlm.kt" to 1,
        "src/main/java/com/skald/data/analysis/EmbeddingEngineProvider.kt" to 2,
        "src/main/java/com/skald/data/tts/CharacterAnalyzerProvider.kt" to 6,
        "src/main/java/com/skald/domain/tts/narration/analysis/LlamaCharacterAnalyzer.kt" to 1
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

    /**
     * UI state is a sealed phase reduced by a pure machine, not a pile of
     * Booleans. Existing flags are frozen per file; a count may only go down
     * (lower its line in guard/boolean-flags.txt when it does).
     */
    @Test
    fun `no new Boolean UI flags`() {
        val token = Regex("""mutableStateOf\((?:true|false)\)|\bval \w+: Boolean = (?:true|false)\b""")
        val frozen = javaClass.getResource("/guard/boolean-flags.txt")!!.readText().lines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .associate { line -> line.substringBeforeLast(' ') to line.substringAfterLast(' ').toInt() }
        val found = appSources()
            .filter { "/com/skald/ui/" in it.key() || "/com/skald/presentation/" in it.key() }
            .associate { it.key() to count(it, token) }
            .filterValues { it > 0 }
        val over = found.filter { (path, n) -> n > (frozen[path] ?: 0) }
        assertEquals(
            "Boolean UI flag added. Model the state as a sealed phase with a pure reduce instead.",
            emptyMap<String, Int>(),
            over
        )
    }
}
