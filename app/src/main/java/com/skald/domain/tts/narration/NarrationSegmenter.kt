/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts.narration

import java.text.BreakIterator
import java.util.Locale

/** One block of source text to be spoken, tagged with its position in the book. */
data class NarrationBlock(val index: Int, val text: String)

/**
 * Turns book text into a flat list of [Utterance]s: one sentence each, tagged
 * with who is speaking.
 *
 * Two jobs, both heuristic and both deliberately conservative:
 *
 *  1. **Segmentation** — split blocks into sentences with [BreakIterator], which
 *     handles the "Mr. Smith" and "e.g." cases a naive split on '.' gets wrong.
 *
 *  2. **Attribution** — decide who says each line. Prose outside quotation marks
 *     is the [Speaker.Narrator]. A quoted line is attributed to a character only
 *     when the surrounding text names one through an attribution verb
 *     (`"...", said Elara`); otherwise it is left [Speaker.UnknownSpeaker] rather
 *     than guessed. On clean prose this lands the large majority of dialogue and
 *     never invents a speaker, which matters when a wrong guess means a jarring
 *     voice switch mid-conversation.
 *
 * Pure logic with no Android dependencies, so it is exercised by a fast JVM test.
 */
class NarrationSegmenter(private val locale: Locale = Locale.ENGLISH) {

    fun segment(blocks: List<NarrationBlock>): List<Utterance> {
        val out = mutableListOf<Utterance>()
        // Carried across sentences and blocks so attribution can use context:
        // the last character who spoke, and the subject of the last narration
        // sentence (an "action beat" like `Marcus shook his head.`).
        var lastCharacter: Speaker.Character? = null
        var lastNarrationSubject: Speaker.Character? = null

        for (block in blocks) {
            for ((start, end) in sentenceRanges(block.text)) {
                val sentence = block.text.substring(start, end).trim()
                if (sentence.isEmpty()) continue

                val speaker = attribute(sentence, lastCharacter, lastNarrationSubject)
                when (speaker) {
                    is Speaker.Character -> lastCharacter = speaker
                    else -> Unit
                }
                // A narration sentence that opens with a name sets the actor a
                // following bare quote most likely belongs to.
                if (containsQuote(sentence)) {
                    lastNarrationSubject = null
                } else {
                    lastNarrationSubject = leadingSubject(sentence)?.let { Speaker.Character(it) }
                }

                out += Utterance(
                    text = sentence,
                    speaker = speaker,
                    blockIndex = block.index,
                    startInBlock = start,
                    endInBlock = end
                )
            }
        }
        return out
    }

    /**
     * Sentence [start, end) ranges within [text].
     *
     * [BreakIterator] gets the hard cases like decimals right but breaks after a
     * trailing "Dr." or an initial "J.", treating the abbreviation as a full
     * stop. A merge pass re-joins any fragment that ends in one, so "Dr. Smith
     * went home." stays a single utterance instead of speaking "Dr." alone.
     */
    private fun sentenceRanges(text: String): List<Pair<Int, Int>> {
        val iterator = BreakIterator.getSentenceInstance(locale).apply { setText(text) }
        val raw = mutableListOf<Pair<Int, Int>>()
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            raw += start to end
            start = end
            end = iterator.next()
        }

        val merged = mutableListOf<Pair<Int, Int>>()
        for ((s, e) in raw) {
            val previous = merged.lastOrNull()
            if (previous != null && endsWithAbbreviation(text.substring(previous.first, previous.second))) {
                merged[merged.lastIndex] = previous.first to e
            } else {
                merged += s to e
            }
        }
        return merged
    }

    /** Does this fragment end in a title, an initial, or another common abbreviation? */
    private fun endsWithAbbreviation(fragment: String): Boolean {
        val trimmed = fragment.trimEnd()
        if (!trimmed.endsWith('.')) return false
        val lastWord = trimmed.substringAfterLast(' ').ifEmpty { trimmed }
        if (lastWord.trimEnd('.').lowercase(locale) in ABBREVIATIONS) return true
        // A single capital letter plus a period is an initial, e.g. "J." in
        // "J. R. R. Tolkien".
        return lastWord.length == 2 && lastWord[0].isUpperCase() && lastWord[1] == '.'
    }

    /**
     * Decide the speaker of one sentence.
     *
     * No quote → narration. A quote with a nameable attribution → that
     * character. A quote with none → the last known character if this looks like
     * a continued exchange, else unknown.
     */
    private fun attribute(
        sentence: String,
        lastCharacter: Speaker.Character?,
        lastNarrationSubject: Speaker.Character?
    ): Speaker {
        if (!containsQuote(sentence)) return Speaker.Narrator

        val tag = outsideQuotes(sentence)
        val name = nameFromTag(tag)
        if (name != null) return Speaker.Character(name)

        // An action beat immediately before the quote (`Marcus shook his head.`
        // then `"Not yet."`) is the speaker even though the name is elsewhere.
        if (lastNarrationSubject != null) return lastNarrationSubject

        return rememberSpeaker(tag, lastCharacter)
    }

    /**
     * The name a narration sentence opens with, i.e. its grammatical subject:
     * `Marcus shook his head` -> "Marcus". Only a leading capitalised name
     * directly followed by a lowercase word counts, which keeps it to the
     * subject and away from names merely mentioned mid-sentence.
     */
    private fun leadingSubject(sentence: String): String? {
        val match = LEADING_SUBJECT.find(sentence.trimStart()) ?: return null
        return realName(match.groupValues[1])
    }

    /**
     * An unattributed quote. If there is essentially no narration around it —
     * a bare line of dialogue — it most likely continues the exchange, so reuse
     * the last speaker. If it is wrapped in unfamiliar narration, stay unknown.
     */
    private fun rememberSpeaker(tag: String, last: Speaker.Character?): Speaker {
        if (last != null && tag.isBlank()) return last
        return Speaker.UnknownSpeaker
    }

    private fun containsQuote(text: String): Boolean =
        QUOTE_CHARS.any { it in text }

    /** The parts of [sentence] that sit outside any quotation marks. */
    private fun outsideQuotes(sentence: String): String {
        val builder = StringBuilder()
        var inQuote = false
        for (char in sentence) {
            when {
                // A straight quote is both opener and closer, so it toggles.
                char == STRAIGHT_QUOTE -> inQuote = !inQuote
                char in OPEN_ONLY_QUOTES -> inQuote = true
                char in CLOSE_ONLY_QUOTES -> inQuote = false
                !inQuote -> builder.append(char)
            }
        }
        return builder.toString().trim()
    }

    /**
     * Pull a character name out of an attribution tag like `, said Elara` or
     * `Mr. Holmes replied`. Returns the normalised name, or null if the tag
     * carries no attribution verb next to a capitalised name.
     */
    private fun nameFromTag(tag: String): String? {
        if (tag.isBlank()) return null
        val match = ATTRIBUTION.find(tag) ?: return null
        val raw = (match.groups["nameBefore"] ?: match.groups["nameAfter"])?.value
            ?: return null
        return realName(raw)
    }

    /** Normalise, then reject pronouns and other words that only look like names. */
    private fun realName(raw: String): String? {
        val name = normaliseName(raw)
        val firstWord = name.substringBefore(' ').lowercase(locale)
        if (firstWord in NON_NAMES) return null
        return name.ifBlank { null }
    }

    private fun normaliseName(raw: String): String = raw
        .trim()
        .split(WHITESPACE)
        .map { it.trim('.') }
        .filter { it.isNotBlank() }
        .joinToString(" ") { part ->
            part.lowercase(locale).replaceFirstChar { it.titlecase(locale) }
        }

    private companion object {
        const val STRAIGHT_QUOTE = '"'
        val OPEN_ONLY_QUOTES = charArrayOf('“', '«', '‹')
        val CLOSE_ONLY_QUOTES = charArrayOf('”', '»', '›')
        val QUOTE_CHARS = charArrayOf(STRAIGHT_QUOTE) + OPEN_ONLY_QUOTES + CLOSE_ONLY_QUOTES
        val WHITESPACE = Regex("\\s+")

        /** Abbreviations after which a period does not end a sentence. */
        val ABBREVIATIONS = setOf(
            "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "mt", "lt", "sgt",
            "capt", "gen", "rev", "hon", "col", "maj", "vs", "etc", "e.g", "i.e",
            "no", "vol", "fig", "inc", "ltd"
        )

        /** Capitalised words that are not names: pronouns, articles, connectives. */
        val NON_NAMES = setOf(
            "he", "she", "it", "they", "we", "you", "i", "him", "her", "them",
            "us", "me", "his", "hers", "their", "our", "your", "my", "its",
            "the", "a", "an", "but", "and", "then", "when", "after", "before",
            "while", "though", "because", "so", "yet", "nor", "for", "this",
            "that", "these", "those", "there", "here", "what", "who", "how",
            "why", "if", "as", "at", "in", "on", "no", "yes", "oh", "well"
        )

        /** Verbs that mark the words around a quote as attribution. */
        const val VERBS = "said|asked|replied|answered|whispered|shouted|cried|" +
            "exclaimed|muttered|murmured|added|continued|called|breathed|growled|" +
            "snapped|sighed|laughed|yelled|screamed|demanded|insisted|offered|" +
            "wondered|thought|remarked|declared|announced|responded|stated|told|" +
            "began|repeated|agreed|admitted|warned|explained|noted|observed"

        /** Optional honorific, then a one- or two-word capitalised name. */
        const val NAME = "(?:Mr|Mrs|Ms|Miss|Dr|Sir|Lady|Lord|Captain|Professor)?\\.?\\s*" +
            "[A-Z][a-zA-Z'’-]+(?:\\s+[A-Z][a-zA-Z'’-]+)?"

        /**
         * `verb Name` (`said Elara`) or `Name verb` (`Elara said`). The name
         * groups are named so either branch can be read back.
         */
        /** A capitalised name at the very start of a sentence, then a lowercase verb. */
        val LEADING_SUBJECT = Regex("^($NAME)\\s+[a-z]")

        val ATTRIBUTION = Regex(
            "\\b(?:$VERBS)\\b\\s+(?<nameAfter>$NAME)" +
                "|(?<nameBefore>$NAME)\\s+\\b(?:$VERBS)\\b",
            RegexOption.IGNORE_CASE
        )
    }
}
