/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.analysis

/**
 * Splits a chapter into retrievable passages.
 *
 * Chunking on a fixed character count is the obvious approach and the wrong one
 * for fiction: it cuts through the middle of an exchange, so the chunk that
 * matches "argument between the main characters" contains one half of the
 * argument and neither speaker's name. This chunker works in whole paragraphs,
 * refuses to end while a quotation mark is still open, and repeats the last
 * paragraph of one chunk at the head of the next so a line of dialogue is never
 * separated from the sentence that attributes it.
 *
 * Offsets are carried through untouched, so a hit found here can be turned
 * straight back into a position in the novel.
 */
object TextChunker {

    /** One paragraph as it exists in the reader, with where it sits in the book. */
    data class Paragraph(
        val readerIndex: Int,
        val startOffset: Int,
        val endOffset: Int,
        val text: String
    )

    data class Chunk(
        val startOffset: Int,
        val endOffset: Int,
        /** Reader index of the chunk's first paragraph — the jump target. */
        val readerIndex: Int,
        val text: String
    ) {
        val wordCount: Int get() = text.split(WHITESPACE).count { it.isNotBlank() }
    }

    /** Comfortable for a sentence-embedding model and readable as a result card. */
    private const val TARGET_CHARS = 900
    private const val MAX_CHARS = 1600
    private val WHITESPACE = Regex("\\s+")

    fun chunk(
        paragraphs: List<Paragraph>,
        targetChars: Int = TARGET_CHARS,
        maxChars: Int = MAX_CHARS
    ): List<Chunk> {
        if (paragraphs.isEmpty()) return emptyList()

        val chunks = mutableListOf<Chunk>()
        var current = mutableListOf<Paragraph>()
        var size = 0

        fun flush(carryOver: Boolean) {
            if (current.isEmpty()) return
            chunks.add(
                Chunk(
                    startOffset = current.first().startOffset,
                    endOffset = current.last().endOffset,
                    readerIndex = current.first().readerIndex,
                    text = current.joinToString("\n") { it.text }
                )
            )
            // Overlap: carry the closing paragraph into the next chunk so an
            // exchange split across the boundary is retrievable from either side.
            val tail = current.last()
            current = if (carryOver && current.size > 1 && tail.text.length < targetChars / 2) {
                mutableListOf(tail)
            } else {
                mutableListOf()
            }
            size = current.sumOf { it.text.length }
        }

        paragraphs.forEach { paragraph ->
            // A single paragraph longer than the hard cap is prose that has to be
            // cut somewhere; cut it on sentence boundaries rather than mid-word.
            if (paragraph.text.length > maxChars) {
                flush(carryOver = false)
                chunks += splitLongParagraph(paragraph, targetChars)
                return@forEach
            }

            current.add(paragraph)
            size += paragraph.text.length + 1

            if (size >= targetChars && !hasOpenQuote(current)) flush(carryOver = true)
            else if (size >= maxChars) flush(carryOver = true)
        }

        flush(carryOver = false)
        return chunks.filter { it.text.isNotBlank() }
    }

    /**
     * True while an odd number of quotation marks has been seen — i.e. someone is
     * still speaking. Curly and straight quotes both count; an unmatched
     * apostrophe would false-positive, so only double quotes are considered.
     */
    private fun hasOpenQuote(paragraphs: List<Paragraph>): Boolean {
        val text = paragraphs.lastOrNull()?.text ?: return false
        val opens = text.count { it == '“' }
        val closes = text.count { it == '”' }
        if (opens != closes) return true
        return text.count { it == '"' } % 2 == 1
    }

    private fun splitLongParagraph(paragraph: Paragraph, targetChars: Int): List<Chunk> {
        val out = mutableListOf<Chunk>()
        val sentences = SENTENCE.findAll(paragraph.text).map { it.range }.toList()
        if (sentences.isEmpty()) return listOf(paragraph.toChunk())

        var start = 0
        var end = 0
        sentences.forEach { range ->
            end = range.last + 1
            if (end - start >= targetChars) {
                out.add(paragraph.slice(start, end))
                start = end
            }
        }
        if (start < paragraph.text.length) {
            out.add(paragraph.slice(start, paragraph.text.length))
        }
        return out
    }

    private val SENTENCE = Regex("[^.!?…]*[.!?…]+[\"”')\\]]*\\s*")

    private fun Paragraph.toChunk() = Chunk(startOffset, endOffset, readerIndex, text)

    private fun Paragraph.slice(from: Int, to: Int) = Chunk(
        startOffset = startOffset + from,
        endOffset = startOffset + to,
        readerIndex = readerIndex,
        text = text.substring(from, to).trim()
    )
}
