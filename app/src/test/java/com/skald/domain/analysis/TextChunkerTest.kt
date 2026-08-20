/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextChunkerTest {

    private fun paragraphs(vararg texts: String): List<TextChunker.Paragraph> {
        var offset = 0
        return texts.mapIndexed { index, text ->
            TextChunker.Paragraph(
                readerIndex = index,
                startOffset = offset,
                endOffset = (offset + text.length).also { offset = it + 1 },
                text = text
            )
        }
    }

    @Test
    fun `offsets survive chunking`() {
        val input = paragraphs("A".repeat(400), "B".repeat(400), "C".repeat(400))

        val chunks = TextChunker.chunk(input, targetChars = 500, maxChars = 900)

        assertTrue(chunks.isNotEmpty())
        assertEquals(0, chunks.first().startOffset)
        // The last chunk must reach the end of the last paragraph, or a search
        // hit there would jump the reader to the wrong place.
        assertEquals(input.last().endOffset, chunks.last().endOffset)
    }

    @Test
    fun `does not end a chunk while a quotation is still open`() {
        val input = paragraphs(
            "X".repeat(300),
            "\"I told you it would rain,",
            "and it did,\" she said.",
            "Y".repeat(100)
        )

        val chunks = TextChunker.chunk(input, targetChars = 320, maxChars = 2000)

        // The opening quote is unmatched at paragraph 2, so the chunk carries on
        // to paragraph 3 where it closes.
        val withOpening = chunks.first { it.text.contains("I told you") }
        assertTrue(withOpening.text.contains("she said"))
    }

    @Test
    fun `splits a paragraph longer than the hard cap on sentence boundaries`() {
        val sentence = "The house stood on the hill above the village. "
        val input = paragraphs(sentence.repeat(60))

        val chunks = TextChunker.chunk(input, targetChars = 400, maxChars = 800)

        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.text.isNotBlank() })
        // Splitting mid-word would leave a fragment that ends in a letter run;
        // every chunk here should end at a full stop.
        assertTrue(chunks.dropLast(1).all { it.text.trimEnd().endsWith(".") })
    }

    @Test
    fun `empty input produces no chunks`() {
        assertTrue(TextChunker.chunk(emptyList()).isEmpty())
    }

    @Test
    fun `overlap carries the closing paragraph into the next chunk`() {
        // Short paragraphs so the chunk's last paragraph (150 < target/2) is
        // small enough to carry into the next chunk: the boundary paragraph
        // must be retrievable from either side of the split.
        val input = paragraphs("A".repeat(150), "B".repeat(150), "C".repeat(150), "D".repeat(150))

        val chunks = TextChunker.chunk(input, targetChars = 400, maxChars = 900)

        assertTrue(chunks.size > 1)
        // Chunk 1 ends on "C"; chunk 2 opens with the same "C".
        val boundary = "C".repeat(50)
        assertTrue(chunks[0].text.endsWith(boundary))
        assertTrue(chunks[1].text.startsWith(boundary))
    }
}
