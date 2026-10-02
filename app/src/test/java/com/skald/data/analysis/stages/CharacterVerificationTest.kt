/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.stages

import com.skald.domain.tts.narration.Gender
import com.skald.domain.tts.narration.analysis.AnalysisSource
import com.skald.domain.tts.narration.analysis.CharacterProfile
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * This merge decides who survives into the character database, and getting it
 * wrong once already emptied a cast: an unparseable model response made every
 * shortlisted name look rejected.
 */
class CharacterVerificationTest {

    private fun heuristic(name: String, gender: Gender = Gender.UNKNOWN) =
        CharacterProfile(name, gender, AnalysisSource.HEURISTIC)

    private fun model(name: String, gender: Gender = Gender.UNKNOWN) =
        CharacterProfile(name, gender, AnalysisSource.MODEL)

    @Test
    fun `empty verification keeps the heuristic cast`() {
        // The regression: a failed generation must not read as "nobody is real".
        val profiles = listOf(heuristic("Fang Yuan"), heuristic("Mo Yan"))

        val result = applyVerification(
            profiles = profiles,
            judged = setOf("Fang Yuan", "Mo Yan"),
            verified = emptyList()
        )

        assertEquals(profiles, result)
    }

    private fun rejected(name: String) =
        CharacterProfile(name, Gender.UNKNOWN, AnalysisSource.MODEL, isCharacter = false)

    @Test
    fun `a judged name the model rejected is dropped`() {
        val result = applyVerification(
            profiles = listOf(heuristic("Fang Yuan"), heuristic("Gu Master"), heuristic("Mo Yan")),
            judged = setOf("Fang Yuan", "Gu Master", "Mo Yan"),
            verified = listOf(model("Fang Yuan", Gender.MALE), rejected("Gu Master"), model("Mo Yan"))
        )

        assertEquals(listOf("Fang Yuan", "Mo Yan"), result.map { it.name })
    }

    @Test
    fun `a judged name the model gave no answer for is kept`() {
        // The second regression: a skipped or mis-spelled answer used to delete
        // the character — Bingley and Mary vanished from Pride and Prejudice.
        val result = applyVerification(
            profiles = listOf(heuristic("Fang Yuan"), heuristic("Mo Yan", Gender.FEMALE)),
            judged = setOf("Fang Yuan", "Mo Yan"),
            verified = listOf(model("Fang Yuan", Gender.MALE))
        )

        assertEquals(listOf("Fang Yuan", "Mo Yan"), result.map { it.name })
        assertEquals(Gender.FEMALE, result[1].gender)
    }

    @Test
    fun `rejections are ignored when the model rejects most of the shortlist`() {
        val names = listOf("Fang Yuan", "Mo Yan", "Jia Fu", "Bai Ning")
        val result = applyVerification(
            profiles = names.map { heuristic(it) },
            judged = names.toSet(),
            verified = listOf(model("Fang Yuan")) + names.drop(1).map { rejected(it) }
        )

        assertEquals(names, result.map { it.name })
    }

    @Test
    fun `a name outside the shortlist is untouched`() {
        val result = applyVerification(
            profiles = listOf(heuristic("Fang Yuan"), heuristic("Wang Er", Gender.MALE)),
            judged = setOf("Fang Yuan"),
            verified = listOf(model("Fang Yuan", Gender.MALE))
        )

        assertEquals(listOf("Fang Yuan", "Wang Er"), result.map { it.name })
    }

    @Test
    fun `heuristic gender survives when the model has no opinion`() {
        val result = applyVerification(
            profiles = listOf(heuristic("Mo Yan", Gender.FEMALE)),
            judged = setOf("Mo Yan"),
            verified = listOf(model("Mo Yan", Gender.UNKNOWN))
        )

        assertEquals(Gender.FEMALE, result.single().gender)
        assertEquals(AnalysisSource.MODEL, result.single().source)
    }

    @Test
    fun `the model overrides the heuristic when it does have an opinion`() {
        val result = applyVerification(
            profiles = listOf(heuristic("Jia Fu", Gender.FEMALE)),
            judged = setOf("Jia Fu"),
            verified = listOf(model("Jia Fu", Gender.MALE))
        )

        assertEquals(Gender.MALE, result.single().gender)
    }
}
