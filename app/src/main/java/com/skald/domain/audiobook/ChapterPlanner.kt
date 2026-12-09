/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.audiobook

import com.skald.domain.model.analysis.BookChapter
import com.skald.domain.model.reader.ReaderText
import com.skald.domain.tts.narration.NarrationBlock
import com.skald.domain.tts.narration.NarrationSegmenter
import com.skald.domain.tts.narration.Utterance

/**
 * Turns parsed book text into per-chapter [ChapterPlan]s, reusing the exact
 * segmentation that live narration uses.
 *
 * This is the whole point of the design: a generated audiobook must sound like
 * the live narration, which means it must be produced by the same sentence
 * splitter and the same speaker attribution. No second, divergent text-to-speech
 * pipeline. Live narration flattens reader blocks into utterances and plays
 * them; generation flattens them the same way and writes the audio to files,
 * chapter by chapter.
 *
 * Pure logic, so it is exercised by a fast JVM test.
 */
class ChapterPlanner(
    private val segmenter: NarrationSegmenter = NarrationSegmenter()
) {

    /**
     * @param analysisChapters The novel-analysis pipeline's own chapter list,
     * when one exists. Preferred over scanning [readerText] for [ReaderText.Chapter]
     * markers: analysis scans the whole book for headers, where the reader's
     * own parse marks only the very first line of a plain-text file — which is
     * what an online-shelved book's assembled chapters get saved as — leaving
     * every other chapter boundary undetected. Falling back to the raw markers
     * keeps this working for a book nothing has analysed yet.
     */
    fun plan(readerText: List<ReaderText>, analysisChapters: List<BookChapter> = emptyList()): List<ChapterPlan> {
        val blocks = readerText.mapIndexedNotNull { index, item ->
            when (item) {
                is ReaderText.Text -> NarrationBlock(index, item.line.text)
                is ReaderText.Chapter -> NarrationBlock(index, item.title)
                else -> null
            }
        }
        val utterances = segmenter.segment(blocks)

        val boundaries: List<Pair<Int, String>> = if (analysisChapters.isNotEmpty()) {
            analysisChapters.sortedBy { it.readerIndex }.map { it.readerIndex to it.title }
        } else {
            readerText.mapIndexedNotNull { index, item ->
                if (item is ReaderText.Chapter) index to item.title else null
            }
        }

        // No chapter markers at all — speak the whole book as one file.
        if (boundaries.isEmpty()) {
            return listOf(ChapterPlan(index = 0, title = "", utterances = utterances))
        }

        val plans = mutableListOf<ChapterPlan>()
        boundaries.forEachIndexed { position, (start, title) ->
            val end = boundaries.getOrNull(position + 1)?.first ?: Int.MAX_VALUE
            val chapter = utterances.filter { it.blockIndex in start until end }
            // Front matter before the first chapter marker reads as the opening
            // of chapter zero rather than being dropped.
            if (position == 0) {
                plans += ChapterPlan(
                    index = position,
                    title = title,
                    utterances = utterances.filter { it.blockIndex < start } + chapter
                )
            } else {
                plans += ChapterPlan(index = position, title = title, utterances = chapter)
            }
        }
        // Index after dropping empties: the generator names files by index and
        // the player resolves them by list position, so the two must agree.
        return plans.filter { it.utterances.isNotEmpty() }
            .mapIndexed { position, plan -> plan.copy(index = position) }
    }
}