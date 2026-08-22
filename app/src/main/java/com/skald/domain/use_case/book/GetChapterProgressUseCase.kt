/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.use_case.book

import com.skald.core.helpers.coerceAndPreventNaN
import com.skald.domain.model.reader.ReaderText
import com.skald.domain.model.reader.ReaderText.Chapter
import javax.inject.Inject

class GetChapterProgressUseCase @Inject constructor() {

    operator fun invoke(index: Int, text: List<ReaderText>): Pair<Chapter?, Float> {
        fun getCurrentChapter(index: Int): Chapter? {
            for (textIndex in index downTo 0) {
                val readerText = text.getOrNull(textIndex) ?: break
                if (readerText is Chapter) {
                    return readerText
                }
            }
            return null
        }

        fun getCurrentChapterProgress(currentChapter: Chapter?): Float {
            return currentChapter?.let { currentChapter ->
                val startIndex = text.indexOf(currentChapter).coerceIn(0, text.lastIndex)
                // Single forward scan for the next chapter — the previous
                // indexOfFirst { ... indexOf(it) ... } was O(items × chapters).
                var endIndex = text.size
                for (i in startIndex + 1 until text.size) {
                    if (text[i] is Chapter) {
                        endIndex = i
                        break
                    }
                }

                val currentIndexInChapter = (index - startIndex).coerceAtLeast(1)
                val chapterLength = endIndex - (startIndex + 1)
                (currentIndexInChapter / chapterLength.toFloat())
            }.coerceAndPreventNaN()
        }

        val currentChapter = getCurrentChapter(index)
        val currentChapterProgress = getCurrentChapterProgress(currentChapter)

        return currentChapter to currentChapterProgress
    }
}