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

        // Pass one: who is explicitly attributed anywhere in this text.
        //
        // This is what separates a name from a capitalised word, and no stopword
        // list can do it. Every sentence begins with a capital, so the action-beat
        // rule proposes the first word of each one as a character — in
        // first-person present-tense prose that yields "See", "Turned", "Found",
        // "Check", "Swallowed". Requiring that a name also appear next to an
        // attribution verb somewhere ("...", said Soleum) rules all of them out
        // at once, because ordinary verbs never appear in that position.
        //
        // Real prose always attributes a speaking character explicitly at least
        // once, so nothing genuine is lost.
        val confident = confidentNames(blocks)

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
                    lastNarrationSubject = leadingSubject(sentence)
                        ?.takeIf { it in confident }
                        ?.let { Speaker.Character(it) }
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
     * Names seen next to an attribution verb, which is the only position an
     * ordinary word cannot reach.
     */
    private fun confidentNames(blocks: List<NarrationBlock>): Set<String> {
        val names = mutableSetOf<String>()
        for (block in blocks) {
            for ((start, end) in sentenceRanges(block.text)) {
                val sentence = block.text.substring(start, end)
                if (!containsQuote(sentence)) continue
                nameFromTag(outsideQuotes(sentence))?.let { names.add(it) }
            }
        }
        return names
    }

    /**
     * Sentence [start, end) ranges within [text].
     *
     * [BreakIterator] gets the hard cases like decimals right but breaks after a
     * trailing "Dr." or an initial "J.", treating the abbreviation as a full
     * stop. A merge pass re-joins any fragment that ends in one, so "Dr. Smith
     * went home." stays a single utterance instead of speaking "Dr." alone.
     *
     * It also breaks after a question or exclamation that closes a quote —
     * "“Where is everyone?” asked Mrs. Bennet." became the bare quote plus a
     * narration line "asked Mrs. Bennet.", so the speaker was lost on every
     * questioned or exclaimed line. A fragment that continues in lowercase
     * after a closing quote is that line's attribution, and is re-joined.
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
            if (previous != null && (
                    endsWithAbbreviation(text.substring(previous.first, previous.second)) ||
                        continuesAfterQuote(text.substring(previous.first, previous.second), text.substring(s, e))
                    )
            ) {
                merged[merged.lastIndex] = previous.first to e
            } else {
                merged += s to e
            }
        }
        return merged
    }

    /** Does [next] read as the attribution of a quote that [fragment] closed? */
    private fun continuesAfterQuote(fragment: String, next: String): Boolean {
        val closed = fragment.trimEnd()
        if (closed.isEmpty() || closed.last() !in CLOSING_QUOTES) return false
        val first = next.trimStart().firstOrNull() ?: return false
        return first.isLowerCase()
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

    /**
     * Normalise, then reject the words that only look like names.
     *
     * Every word is checked, not just the first. `Name verb` attribution happily
     * captures a trailing adverb — "Chen coldly said" yielded the character
     * "Chen Coldly" — so a trailing non-name is trimmed off rather than
     * condemning the whole match, which keeps the real first name.
     */
    private fun realName(raw: String): String? {
        val words = normaliseName(raw).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return null
        if (words.first().lowercase(locale) in NON_NAMES) return null

        val kept = words.takeWhile { word ->
            val lower = word.lowercase(locale)
            // "You’ve" and "It’s" survive a plain stopword check because the
            // contraction is not the pronoun; test the stem before the apostrophe.
            val stem = lower.substringBefore('’').substringBefore('\'')
            lower !in NON_NAMES &&
                stem !in NON_NAMES &&
                !lower.isContraction() &&
                !lower.isMannerAdverb() &&
                lower !in GERUNDS
        }
        if (kept.isEmpty()) return null

        // A bare title is a form of address, not a person: "Uncle" alone is
        // nobody, while "Uncle Fang" is somebody.
        if (kept.size == 1 && kept.first().lowercase(locale) in STANDALONE_TITLES) return null

        // A single letter is an initial or an artefact, never a usable name.
        if (kept.size == 1 && kept.first().length < 2) return null

        return kept.joinToString(" ")
    }

    /**
     * "Don’t", "You’ve", "It’s" — capitalised at the start of a sentence and
     * otherwise shaped exactly like a name. Checking the stem against the
     * stopword list catches most, but not "Don’t", because Don is a real name;
     * the giveaway is the contraction suffix, which no name has.
     */
    private fun String.isContraction(): Boolean {
        val at = indexOfFirst { it == '’' || it == '\'' }
        if (at < 0 || at == lastIndex) return false
        return substring(at + 1) in CONTRACTION_SUFFIXES
    }

    /**
     * Whether a word is an "-ly" manner adverb rather than part of a name.
     *
     * Attribution regularly captures one — "Chen coldly said" produced the
     * character "Chen Coldly", and a real book yielded "Wu Nervously" and "Tu
     * Regretfully" too. The suffix is the signal, with an allowlist for the
     * given names that happen to share it, since dropping Emily or Holly from a
     * cast would be a worse bug than keeping an adverb.
     */
    private fun String.isMannerAdverb(): Boolean =
        length > 4 && endsWith("ly") && this !in NAME_LIKE_LY

    /**
     * Trim, strip possessives, and title-case.
     *
     * The possessive matters more than it looks: "Fang Yuan’s" and "Fang Yuan"
     * were being stored as two different characters, splitting one protagonist's
     * mentions across two rows and two voices.
     */
    private fun normaliseName(raw: String): String = raw
        .trim()
        .split(WHITESPACE)
        .map { it.trim('.').removeSuffix("’s").removeSuffix("'s").removeSuffix("s’") }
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

        /** Characters that end a quotation: curly, straight and guillemets. */
        val CLOSING_QUOTES = setOf('\u201D', '"', '\u2019', '\'', '\u00BB')

        /** Abbreviations after which a period does not end a sentence. */
        val ABBREVIATIONS = setOf(
            "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "mt", "lt", "sgt",
            "capt", "gen", "rev", "hon", "col", "maj", "vs", "etc", "e.g", "i.e",
            "no", "vol", "fig", "inc", "ltd"
        )

        /**
         * Words that look like names once capitalised but never are.
         *
         * Sentence-initial capitalisation is the reason this list has to be
         * broad rather than just pronouns and articles: "Even though he left."
         * and "Would you mind?" both present a capitalised first word followed
         * by a lowercase one, which is structurally identical to the action beat
         * "Marcus shook his head." Auxiliaries, modals, quantifiers and common
         * adverbs are therefore all in here — every one of them was observed
         * being cast as a character in a real book.
         */
        val NON_NAMES = setOf(
            // pronouns and possessives
            "he", "she", "it", "they", "we", "you", "i", "him", "her", "them",
            "us", "me", "his", "hers", "their", "our", "your", "my", "its",
            "himself", "herself", "itself", "themselves", "someone", "everyone",
            "anyone", "nobody", "somebody", "everybody", "anybody",
            // Collective nouns reach attribution position ("people said...")
            // and so survive the corroboration rule that removes plain verbs.
            "people", "everyone", "men", "women", "children", "others",
            "crowd", "voice", "voices", "system", "world", "god", "gods",
            // articles, conjunctions, connectives
            "the", "a", "an", "but", "and", "then", "when", "after", "before",
            "while", "though", "although", "because", "so", "yet", "nor", "for",
            "this", "that", "these", "those", "there", "here", "what", "who",
            "how", "why", "if", "as", "at", "in", "on", "or", "of", "to", "with",
            "from", "into", "onto", "upon", "over", "under", "between", "within",
            "without", "through", "during", "against", "about", "above", "below",
            "by", "off", "out", "up", "down", "near", "since", "until", "unless",
            // auxiliaries and modals — the biggest source of false casting
            "is", "am", "are", "was", "were", "be", "been", "being", "do", "does",
            "did", "done", "have", "has", "had", "having", "will", "would",
            "shall", "should", "can", "could", "may", "might", "must", "let",
            "get", "got", "go", "going", "went", "come", "came", "make", "made",
            "take", "took", "use", "used", "seeing", "looking", "thinking",
            // quantifiers, determiners and common adverbs
            "all", "any", "both", "each", "every", "few", "many", "most", "much",
            "no", "none", "not", "one", "two", "three", "other", "another",
            "same", "such", "some", "several", "enough", "just", "only", "even",
            "still", "already", "always", "never", "often", "sometimes", "soon",
            "now", "later", "again", "once", "twice", "also", "too", "very",
            "quite", "rather", "perhaps", "maybe", "indeed", "however",
            "therefore", "meanwhile", "suddenly", "finally", "instead",
            "yes", "oh", "well", "okay", "ok", "hey", "ah", "eh", "hmm",
            // observed casting themselves as characters in a real book
            "ever", "true", "false", "hope", "walk", "talk", "look", "seem",
            "feel", "know", "want", "need", "give", "keep", "find", "leave",
            "turn", "call", "help", "work", "play", "stop", "start", "wait",
            "otherwise", "almost", "among", "amongst", "furthermore", "moreover",
            "whoever", "whatever", "whenever", "wherever", "nevermind",
            "everytime", "outside", "inside", "beyond", "behind", "beside",
            "besides", "despite", "either", "neither", "whether", "matched",
            "right", "left", "next", "last", "first", "second", "third", "half",
            "full", "real", "sure", "best", "worst", "better", "worse", "more",
            "less", "least", "afterwards", "actually", "obviously", "certainly",
            "probably", "possibly", "apparently", "unfortunately", "fortunately",
            "eventually", "immediately", "originally", "currently"
        )

        /**
         * Sentence-opening participles.
         *
         * Listed explicitly rather than caught by an "-ing" rule: transliterated
         * Chinese and Korean given names ending in -ing are extremely common
         * (Ming, Jing, Ling, Qing, Xing, Ying), and a blanket suffix rule would
         * delete half the cast of the very book this was found on.
         */
        val GERUNDS = setOf(
            "using", "following", "leaning", "getting", "saying", "seeing",
            "looking", "thinking", "holding", "standing", "sitting", "walking",
            "taking", "making", "having", "being", "going", "coming", "turning",
            "hearing", "feeling", "knowing", "trying", "keeping", "putting",
            "moving", "watching", "waiting", "speaking", "wanting", "staring",
            "smiling", "nodding", "shaking", "opening", "closing", "reaching",
            "pulling", "pushing", "running", "falling", "rising", "entering",
            "leaving", "returning", "facing", "hoping", "wondering", "realizing",
            "realising", "considering", "adding", "continuing", "beginning",
            "hearing", "pondering", "glancing", "gazing", "listening", "asking"
        )

        /** Forms of address that are only a name when something follows them. */
        val STANDALONE_TITLES = setOf(
            "uncle", "aunt", "auntie", "brother", "sister", "elder", "master",
            "mister", "madam", "madame", "lady", "lord", "sir", "father",
            "mother", "grandfather", "grandmother", "son", "daughter", "boy",
            "girl", "man", "woman", "child", "academy", "clan", "sect", "village",
            "city", "tribe", "family", "hall", "mountain", "old", "young",
            // Only nobody on their own: "Little Fang" is still a person.
            "little", "big", "great", "senior", "junior", "great-uncle"
        )

        val CONTRACTION_SUFFIXES = setOf("t", "s", "ve", "re", "ll", "d", "m")

        /** Given names ending in "-ly", which the adverb rule must not eat. */
        val NAME_LIKE_LY = setOf(
            "emily", "lily", "holly", "molly", "billy", "sally", "kelly",
            "beverly", "wally", "milly", "tilly", "polly", "dolly", "carly",
            "marly", "everly", "kimberly", "waverly", "charly", "hally"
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
        /**
         * A capitalised name at the very start of a sentence, then a lowercase
         * word — an action beat like `Marcus shook his head.`
         *
         * Every sentence starts with a capital, so this pattern alone proposes
         * the first word of *every* narration sentence as a character. What
         * makes it usable is [NON_NAMES] below, which has to know the ordinary
         * words English sentences begin with; without them the cast fills up
         * with "Even", "All", "Would" and "Not".
         */
        val LEADING_SUBJECT = Regex("^($NAME)\\s+[a-z]")

        /**
         * Case-sensitive, and that is the whole point.
         *
         * This carried RegexOption.IGNORE_CASE so the verb list would match
         * whatever case the prose used — but the flag applies to the entire
         * pattern, including the `[A-Z]` that makes [NAME] a *name*. With it on,
         * "wanted to say" attributed a character called "To", and a novel came
         * out with a cast of 1,108 including "Is", "Or", "Of" and "Was". The
         * verbs get their own inline `(?i:…)` instead, so they stay
         * case-insensitive while names must still start with a capital.
         */
        val ATTRIBUTION = Regex(
            "\\b(?i:$VERBS)\\b\\s+(?<nameAfter>$NAME)" +
                "|(?<nameBefore>$NAME)\\s+\\b(?i:$VERBS)\\b"
        )
    }
}
