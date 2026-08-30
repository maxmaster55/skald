/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.analysis

/**
 * Finds chapter headings in prose that arrived without any structure.
 *
 * EPUB and FB2 carry their own table of contents and the parsers already turn it
 * into [com.skald.domain.model.reader.ReaderText.Chapter] entries — for those
 * formats this class is never consulted. Plain TXT is the case it exists for:
 * the TXT parser emits exactly one chapter (the first line), so a 40-chapter
 * novel imported as .txt has no navigation at all until something reads the
 * headings out of the text.
 *
 * Everything here is pattern matching, on purpose. Chapter headings are one of
 * the most conventional things in publishing, a regex catches the overwhelming
 * majority, and running a language model over every line of every book to find
 * the word "Chapter" would cost minutes of battery to do worse.
 */
object ChapterDetector {

    /** A line that looks like a heading, and how confident we are. */
    data class Heading(val lineIndex: Int, val title: String)

    private const val MAX_HEADING_CHARS = 90

    /** "Chapter 4", "Prologue", "Part Two", "Book III" and their common kin. */
    private val KEYWORD = Regex(
        "^\\s*(chapter|ch|chapitre|kapitel|capitolo|capítulo|глава|part|book|volume|prologue|" +
            "prolog|epilogue|epilog|interlude|afterword|foreword|preface|introduction)\\b" +
            "[\\s.:—–-]*(.{0,60})$",
        RegexOption.IGNORE_CASE
    )

    /**
     * The unambiguous chapter labels used by online sources and most TXT
     * novels. Kept stricter than [detect] so prose such as "Chapter in his
     * life" cannot turn into a reader navigation stop.
     */
    private val EXPLICIT_CHAPTER = Regex(
        "^\\s*(?:chapter|chap\\.?|ch\\.?)\\s*" +
            "(?:\\d+(?:\\.\\d+)?|[ivxlcdm]+)\\b.*$",
        RegexOption.IGNORE_CASE
    )

    fun isExplicitChapterHeading(line: String): Boolean =
        line.length <= MAX_HEADING_CHARS && EXPLICIT_CHAPTER.matches(line.trim())

    /** A bare roman numeral on its own line: "IV", "XVII." */
    private val ROMAN = Regex("^\\s*([IVXLCDM]{1,7})\\.?\\s*$")

    /** A bare arabic numeral, or a number followed by a short title. */
    private val NUMBERED = Regex("^\\s*(\\d{1,3})\\s*[.:)]?\\s*(.{0,60})$")

    /** Sentence-ending punctuation: a heading almost never has it. */
    private val SENTENCE_END = Regex("[.!?…,;:\"'’”]\\s*$")

    /**
     * Scan [lines] and return the ones that head a chapter.
     *
     * A heading only counts if it also *starts* something: a keyword match on a
     * 400-character paragraph is a sentence that happens to begin with "Part",
     * not a heading, so length and the absence of sentence punctuation do most
     * of the filtering.
     */
    fun detect(lines: List<String>): List<Heading> {
        val headings = mutableListOf<Heading>()

        lines.forEachIndexed { index, raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.length > MAX_HEADING_CHARS) return@forEachIndexed
            if (SENTENCE_END.containsMatchIn(line) && !KEYWORD.containsMatchIn(line)) {
                return@forEachIndexed
            }

            val title = when {
                KEYWORD.matches(line) -> line
                ROMAN.matches(line) && line.length <= 8 -> line
                // A bare number is a heading; a number with a title after it is
                // one too, but "1 of the men turned" is not — hence the cap on
                // what may follow and the sentence-punctuation check above.
                NUMBERED.matches(line) && line.wordCount() <= 8 -> line
                isTitleCase(line) -> line
                else -> null
            } ?: return@forEachIndexed

            // Two headings in a row are a heading and its subtitle ("Chapter 4" /
            // "In which nothing happens"). Merge rather than emit an empty chapter.
            val previous = headings.lastOrNull()
            if (previous != null && previous.lineIndex == index - 1) {
                headings[headings.lastIndex] = previous.copy(
                    title = "${previous.title} — $title"
                )
            } else {
                headings.add(Heading(lineIndex = index, title = title))
            }
        }

        return headings
    }

    /** ALL CAPS or Title Case, short, no trailing punctuation: a display heading. */
    private fun isTitleCase(line: String): Boolean {
        if (line.length > 60) return false
        val words = line.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty() || words.size > 8) return false
        val letters = line.count { it.isLetter() }
        if (letters < 3) return false

        val upper = line.count { it.isUpperCase() }
        if (upper.toFloat() / letters > 0.8f) return true

        // Title Case: every word of four or more letters starts capitalised.
        return words.all { word ->
            val first = word.firstOrNull { it.isLetter() } ?: return@all true
            word.length < 4 || first.isUpperCase()
        } && words.size >= 2
    }

    private fun String.wordCount(): Int =
        split(Regex("\\s+")).count { it.isNotBlank() }
}
