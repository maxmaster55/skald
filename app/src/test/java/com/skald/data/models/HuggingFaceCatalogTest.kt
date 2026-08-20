/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HuggingFaceCatalogParseTest {

    @Test
    fun `parseRepos reads id downloads and likes`() {
        val body = """
            [
              {"id": "Qwen/Qwen2.5-0.5B-Instruct-GGUF", "downloads": 157075, "likes": 123},
              {"id": "bartowski/Qwen2.5-1.5B-Instruct-GGUF", "downloads": 35803, "likes": 45}
            ]
        """.trimIndent()

        val repos = parseRepos(body)

        assertEquals(2, repos.size)
        assertEquals("Qwen/Qwen2.5-0.5B-Instruct-GGUF", repos[0].id)
        assertEquals(157075, repos[0].downloads)
        assertEquals(123, repos[0].likes)
        assertEquals("Qwen2.5-1.5B-Instruct-GGUF", repos[1].name)
        assertEquals("bartowski", repos[1].owner)
    }

    @Test
    fun `parseRepos drops rows with missing or null id`() {
        val body = """
            [
              {"downloads": 5},
              {"id": null, "downloads": 2},
              {"id": "valid/repo", "downloads": 9}
            ]
        """.trimIndent()

        val repos = parseRepos(body)

        assertEquals(1, repos.size)
        assertEquals("valid/repo", repos[0].id)
    }

    @Test
    fun `parseRepos tolerates absent or non-numeric counts`() {
        val body = """
            [
              {"id": "a/b", "downloads": "not-a-number", "likes": null},
              {"id": "c/d"},
              {"id": "e/f", "downloads": 12}
            ]
        """.trimIndent()

        val repos = parseRepos(body)

        assertEquals(3, repos.size)
        assertEquals(0, repos[0].downloads)
        assertEquals(0, repos[0].likes)
        assertEquals(0, repos[1].downloads)
        assertEquals(12, repos[2].downloads)
    }

    @Test
    fun `parseFiles keeps only gguf and sorts smallest first`() {
        val body = """
            {
              "id": "Qwen/Qwen2.5-3B-Instruct-GGUF",
              "siblings": [
                {"rfilename": ".gitattributes", "blobId": "a", "size": 1561},
                {"rfilename": "qwen2.5-3b-instruct-q4_k_m.gguf", "blobId": "b", "size": 2104932768},
                {"rfilename": "qwen2.5-3b-instruct-q2_k.gguf", "blobId": "c", "size": 1376856480},
                {"rfilename": "README.md", "blobId": "d", "size": 4856}
              ]
            }
        """.trimIndent()

        val files = parseFiles("Qwen/Qwen2.5-3B-Instruct-GGUF", body)

        assertEquals(2, files.size)
        assertEquals("qwen2.5-3b-instruct-q2_k.gguf", files[0].fileName)
        assertEquals(1_376_856_480, files[0].bytes)
        assertEquals("qwen2.5-3b-instruct-q4_k_m.gguf", files[1].fileName)
    }

    @Test
    fun `parseFiles drops split shards`() {
        val body = """
            {
              "id": "Qwen/Qwen2.5-3B-Instruct-GGUF",
              "siblings": [
                {"rfilename": "qwen2.5-3b-instruct-fp16-00001-of-00002.gguf", "size": 3980517664},
                {"rfilename": "qwen2.5-3b-instruct-fp16-00002-of-00002.gguf", "size": 2820129120},
                {"rfilename": "qwen2.5-3b-instruct-q4_k_m.gguf", "size": 2104932768}
              ]
            }
        """.trimIndent()

        val files = parseFiles("Qwen/Qwen2.5-3B-Instruct-GGUF", body)

        assertEquals(1, files.size)
        assertEquals("qwen2.5-3b-instruct-q4_k_m.gguf", files[0].fileName)
    }

    @Test
    fun `parseFiles survives missing null or string sizes`() {
        val body = """
            {
              "siblings": [
                {"rfilename": "missing.gguf"},
                {"rfilename": "string.gguf", "size": "12345"},
                {"rfilename": null, "size": 1},
                {"rfilename": "zero.gguf", "size": 0}
              ]
            }
        """.trimIndent()

        val files = parseFiles("r/o", body)

        assertEquals(3, files.size)
        // Missing size -> 0 -> sorted last; 0-size is 0 too, so both trail.
        val byName = files.associateBy { it.fileName }
        assertEquals(0L, byName["missing.gguf"]?.bytes)
        // 12_345 is an Int and `bytes` is a Long, so the boxed comparison fails.
        assertEquals(12_345L, byName["string.gguf"]?.bytes)
        assertEquals(0L, byName["zero.gguf"]?.bytes)
        assertEquals("string.gguf", files.first().fileName)
    }

    @Test
    fun `parseFiles with no siblings yields empty list`() {
        assertTrue(parseFiles("a/b", """{"id":"a/b"}""").isEmpty())
        assertTrue(parseFiles("a/b", """{}""").isEmpty())
    }
}

class HuggingFaceSuggestionTest {

    @Test
    fun `curated list has a single recommended entry`() {
        val suggestions = curatedSuggestions()

        assertTrue(suggestions.size >= 3)
        assertEquals(1, suggestions.count { it.recommended })
    }

    @Test
    fun `recommended entry is the app's own 0 point 5 billion file`() {
        val recommended = curatedSuggestions().first { it.recommended }

        assertEquals("Qwen/Qwen2.5-0.5B-Instruct-GGUF", recommended.repoId)
        assertEquals("qwen2.5-0.5b-instruct-q4_k_m.gguf", recommended.fileName)
        assertTrue(recommended.bytes in 400_000_000..600_000_000)
    }

    @Test
    fun `every suggestion is a single file GGUF within phone range`() {
        for (suggestion in curatedSuggestions()) {
            val name = suggestion.fileName
            assertTrue("$name must be GGUF", name.endsWith(".gguf", ignoreCase = true))
            assertFalse(
                "$name must not be a split shard",
                name.contains(Regex("-\\d{5}-of-\\d{5}\\.gguf$", RegexOption.IGNORE_CASE))
            )
            // 0.5B-3B quantised: a few hundred MB up to just over 2 GB.
            assertTrue("$name too small: ${suggestion.bytes}", suggestion.bytes >= 200_000_000)
            assertTrue("$name too large: ${suggestion.bytes}", suggestion.bytes <= 2_200_000_000)
            assertTrue(suggestion.repoId.isNotBlank())
            assertNotNull(suggestion.whyRes)
        }
    }

    @Test
    fun `every suggestion carries a readable quantisation`() {
        for (suggestion in curatedSuggestions()) {
            assertNotNull("no quant for ${suggestion.fileName}", suggestion.file.quant)
        }
    }
}

class HuggingFaceFileTest {

    @Test
    fun `quantisation is read from the file name`() {
        assertEquals("Q4_K_M", "qwen2.5-0.5b-instruct-q4_k_m.gguf".ggufQuantization())
        assertEquals("IQ4_XS", "Qwen2.5-0.5B-Instruct-IQ4_XS.gguf".ggufQuantization())
        assertEquals("Q4_0", "Qwen2.5-1.5B-Instruct-Q4_0.gguf".ggufQuantization())
        assertNull("model.gguf".ggufQuantization())
        assertNull("README.md".ggufQuantization())
    }

    @Test
    fun `download url resolves through main and encodes odd file names`() {
        val file = HuggingFaceFile(
            repoId = "Qwen/Qwen2.5-0.5B-Instruct-GGUF",
            fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
            bytes = 491_400_032
        )
        assertEquals(
            "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/" +
                "qwen2.5-0.5b-instruct-q4_k_m.gguf",
            file.downloadUrl
        )

        val spaced = HuggingFaceFile("a/b", "my model.gguf", 10)
        assertEquals(
            "https://huggingface.co/a/b/resolve/main/my%20model.gguf",
            spaced.downloadUrl
        )
    }
}
