/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts.narration

import java.util.Locale

/**
 * Guesses whether a character is male or female, on-device and without a model.
 *
 * Three signals, strongest first:
 *
 *  1. **Honorific** — "Mr Holmes" is male, "Mrs/Miss/Lady …" female. Nearly
 *     always right when present.
 *  2. **Pronouns nearby** — the narration around a line (`"…," *she* said`)
 *     usually reveals the speaker's gender, and this generalises to any name.
 *  3. **First-name gazetteer** — a compact list of common English names, as a
 *     fallback when neither of the above fires.
 *
 * Returns [Gender.UNKNOWN] rather than guessing when nothing fires, so voice
 * casting can fall back cleanly. This is the heuristic tier; a small on-device
 * classifier could later replace it behind the same interface for hard cases
 * (unusual names, sparse pronouns) without touching anything downstream.
 */
class GenderInferrer(private val locale: Locale = Locale.ENGLISH) {

    fun infer(name: String, context: String): Gender {
        honorificGender(name)?.let { return it }
        pronounGender(context)?.let { return it }
        gazetteerGender(name)?.let { return it }
        return Gender.UNKNOWN
    }

    private fun honorificGender(name: String): Gender? {
        val first = name.trim().substringBefore(' ').lowercase(locale).trim('.')
        return when (first) {
            "mr", "sir", "lord", "master", "king", "prince", "father", "brother" -> Gender.MALE
            "mrs", "ms", "miss", "lady", "madam", "queen", "princess", "mother",
            "sister", "aunt" -> Gender.FEMALE
            else -> null
        }
    }

    private fun pronounGender(context: String): Gender? {
        if (context.isBlank()) return null
        val words = context.lowercase(locale).split(NON_WORD).filter { it.isNotBlank() }
        var male = 0
        var female = 0
        for (word in words) {
            when (word) {
                "he", "him", "his", "himself" -> male++
                "she", "her", "hers", "herself" -> female++
            }
        }
        return when {
            male > female -> Gender.MALE
            female > male -> Gender.FEMALE
            else -> null
        }
    }

    private fun gazetteerGender(name: String): Gender? {
        val first = name.trim().substringAfterLast(' ').lowercase(locale)
        return when (first) {
            in MALE_NAMES -> Gender.MALE
            in FEMALE_NAMES -> Gender.FEMALE
            else -> null
        }
    }

    private companion object {
        val NON_WORD = Regex("[^a-z]+")

        val MALE_NAMES = setOf(
            "james", "john", "robert", "michael", "william", "david", "richard",
            "joseph", "thomas", "charles", "george", "edward", "henry", "walter",
            "arthur", "harold", "albert", "jack", "peter", "frank", "harry",
            "marcus", "adam", "daniel", "samuel", "benjamin", "lucas", "oliver",
            "jacob", "ethan", "noah", "liam", "aiden", "matthew", "andrew", "paul",
            "mark", "luke", "simon", "tom", "nathan", "victor", "hugo", "leo",
            "max", "alexander", "nicholas", "anthony", "christopher", "gabriel"
        )

        val FEMALE_NAMES = setOf(
            "mary", "patricia", "jennifer", "linda", "elizabeth", "barbara",
            "susan", "jessica", "sarah", "karen", "nancy", "margaret", "lisa",
            "betty", "dorothy", "helen", "ruth", "grace", "rose", "alice",
            "emma", "olivia", "ava", "sophia", "isabella", "mia", "charlotte",
            "amelia", "evelyn", "abigail", "harper", "ella", "elara", "clara",
            "anna", "eleanor", "eliza", "julia", "laura", "diana", "victoria",
            "catherine", "jane", "lucy", "hannah", "chloe", "zoe", "maya", "nora"
        )
    }
}
