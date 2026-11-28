/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.genre

import com.skald.core.log.logD
import com.skald.core.log.logE
import com.skald.data.decision.EmbeddingDecisionEngine
import com.skald.data.decision.LlmDecisionEngine
import com.skald.data.llm.OnDeviceLlm
import com.skald.data.tts.TtsPreferences
import com.skald.domain.decision.DecisionEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "GenreDetect"

/**
 * Decides which genres a book belongs to, from its prose alone.
 *
 * Two tiers. The heuristic tier always runs: keyword profiles per genre are
 * counted over the sample and normalised into confidences, which costs nothing
 * and works for every book regardless of what models are installed. The LLM
 * tier refines that when the on-device model happens to be available, because
 * a model reads tone and setting where keywords only read vocabulary.
 *
 * The LLM never narrows the answer below what heuristics found: if it fails —
 * no model downloaded, malformed output, anything at all — the heuristic list
 * stands as-is. A genre label is a nice-to-have; it must never cost an
 * analysis run.
 */
@Singleton
class GenreDetector @Inject constructor(
    private val llm: OnDeviceLlm,
    private val preferences: TtsPreferences,
    private val llmDecisions: LlmDecisionEngine,
    private val embeddingDecisions: EmbeddingDecisionEngine
) {

    /**
     * Up to [MAX_GENRES] genres for [sampleText] — the opening slice of the
     * extracted text, not the whole novel.
     */
    suspend fun detect(sampleText: String): List<String> {
        if (sampleText.isBlank()) return emptyList()

        val heuristic = detectHeuristically(sampleText)
        return try {
            if (preferences.fastDecisions.first()) {
                // Fast on: decisions, then heuristics. Never also the slow generation.
                refineWithDecisions(sampleText, heuristic) ?: heuristic
            } else {
                refineWithLlm(sampleText, heuristic) ?: heuristic
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            logE(TAG, "LLM refinement failed; keeping heuristics: ${error.message}")
            heuristic
        }
    }

    /** Keyword-profile scoring over the sample, best matches first. */
    private fun detectHeuristically(sampleText: String): List<String> {
        val wordCount = sampleText.split(WHITESPACE).count { it.isNotBlank() }
        if (wordCount == 0) return emptyList()
        val perThousand = 1000.0 / wordCount

        return PROFILES.map { (genre, patterns) ->
            val hits = patterns.sumOf { pattern -> pattern.findAll(sampleText).count() }
            // Normalised density: SATURATION_HITS_PER_THOUSAND hits per thousand
            // words reads as full confidence, anything above saturates at 1.
            genre to (hits * perThousand / SATURATION_HITS_PER_THOUSAND)
                .coerceIn(0.0, 1.0)
        }
            .filter { (_, confidence) -> confidence >= HEURISTIC_THRESHOLD }
            .sortedByDescending { (_, confidence) -> confidence }
            .take(MAX_GENRES)
            .map { it.first }
            .also {
                if (it.isNotEmpty()) logD(TAG, "Heuristic genres: $it")
            }
    }

    /**
     * Asks the model to name genres from a short excerpt and merges its answer
     * in front of the heuristic ones — where both tiers disagree, the model's
     * reading takes the slot.
     *
     * Returns null when there is nothing to merge: no model, failed generation,
     * or a reply without a parsable JSON array.
     */
    private suspend fun refineWithLlm(
        sampleText: String,
        heuristic: List<String>
    ): List<String>? {
        if (!llm.isAvailable()) return null

        val prompt = llm.chatPrompt(
            system = SYSTEM_PROMPT,
            user = "Which of these genres best fit the excerpt: " +
                KNOWN_GENRES.joinToString(", ") + "?\n\n" +
                "Reply ONLY with a compact JSON array of up to $MAX_GENRES genre " +
                "strings, most fitting first, e.g. [\"Fantasy\", \"Adventure\"].\n\n" +
                "Excerpt:\n" + sampleText.take(LLM_EXCERPT_CHARS)
        )

        val labels = llm.generate(prompt).getOrNull()
            ?.let(::parseJsonArrayOrNull)
            ?.mapNotNull { it.trim().takeIf(String::isNotEmpty) }
            ?.take(MAX_GENRES)
            ?: return null

        val merged = mutableListOf<String>()
        for (label in labels + heuristic) {
            val canonical = canonicalName(label)
            if (merged.none { canonicalName(it) == canonical }) merged.add(canonical)
            if (merged.size == MAX_GENRES) break
        }
        logD(TAG, "Genres after LLM refinement: $merged")
        return merged
    }

    /**
     * One-forward-pass genre choice: the LLM's letter scores if the model is
     * there, else embedding similarity, else null (caller keeps heuristics).
     */
    private suspend fun refineWithDecisions(
        sampleText: String,
        heuristic: List<String>
    ): List<String>? {
        // In order: an engine that is available but fails (an older native
        // library without nativeDecide, a LiteRT-only install) hands over to
        // the next rather than ending the refinement.
        for (engine in listOf<DecisionEngine>(llmDecisions, embeddingDecisions)) {
            if (!engine.isAvailable()) continue
            val decision = engine.choose(
                state = sampleText.take(LLM_EXCERPT_CHARS),
                question = "Which genre best describes this excerpt?",
                options = KNOWN_GENRES
            ) ?: continue
            val merged = selectGenres(decision.ranked(), heuristic, MAX_GENRES, DECISION_THRESHOLD)
            logD(TAG, "Genres after ${engine.id} decision: $merged")
            return merged
        }
        return null
    }

    private fun parseJsonArrayOrNull(answer: String): List<String>? {
        val array = JSON_ARRAY.find(answer)?.value ?: return null
        return runCatching { json.decodeFromString<List<String>>(array) }.getOrNull()
    }

    /** Matches a label against the known set, else title-cases it verbatim. */
    private fun canonicalName(label: String): String {
        val cleaned = label.trim()
        return KNOWN_GENRES.firstOrNull { it.equals(cleaned, ignoreCase = true) }
            ?: cleaned.split(WHITESPACE)
                .filter { it.isNotBlank() }
                .joinToString(" ") { word ->
                    word.lowercase().replaceFirstChar { it.uppercase() }
                }
    }

    private companion object {
        val json = Json { isLenient = true; ignoreUnknownKeys = true }

        val WHITESPACE = Regex("\\s+")

        /** Pulls the first well-formed string array out of a chatty reply. */
        val JSON_ARRAY = Regex(
            "\\[\\s*\"(?:[^\"\\\\]|\\\\.)*\"(?:\\s*,\\s*\"(?:[^\"\\\\]|\\\\.)*\")*\\s*]"
        )

        const val MAX_GENRES = 3

        /** Minimum decision probability for a genre to be kept (the top one always is). */
        const val DECISION_THRESHOLD = 0.15f

        /**
         * Confidence floor for the keyword tier. Roughly half a hit per
         * thousand words — below that a profile is noise, not signal.
         */
        const val HEURISTIC_THRESHOLD = 0.15

        const val SATURATION_HITS_PER_THOUSAND = 3.0

        /** Short excerpt only; the model classifies tone, not plot arcs. */
        const val LLM_EXCERPT_CHARS = 4_000

        const val SYSTEM_PROMPT =
            "You classify novels by genre. Answer with valid JSON only."

        /** One compiled regex list per genre; matched case-insensitively. */
        val PROFILES: List<Pair<String, List<Regex>>> = listOf(
            "Science Fiction" to listOf(
                "\\bspaceships?\\b", "\\bspacecraft\\b", "\\baliens?\\b",
                "\\bextraterrestrial\\b", "\\bhyperspace\\b", "\\bwarp drive\\b",
                "\\bgalactic\\b", "\\bandroids?\\b", "\\bcyborgs?\\b", "\\bnanotech\\b",
                "\\bterraform\\w*\\b", "\\bwormholes?\\b", "\\binterstellar\\b",
                "\\bspace station\\b", "\\btime travel\\w*\\b", "\\bteleport\\w*\\b",
                "\\blight[- ]years?\\b"
            ),
            "Fantasy" to listOf(
                "\\bwizards?\\b", "\\bsorcer(?:er|ess|y)\\b", "\\bmages?\\b",
                "\\bmagic(?:al)?\\b", "\\bdragons?\\b", "\\belves\\b", "\\bdwarves\\b",
                "\\benchanted\\b", "\\bspell(?:book|s|casting)?\\b", "\\bkingdoms?\\b",
                "\\bprophec(?:y|ies)\\b", "\\bgoblins?\\b", "\\borcs?\\b",
                "\\bsword\\w*\\b", "\\bmythical\\b", "\\bwitch(?:es|craft)?\\b",
                "\\bquest(?:ing)?\\b"
            ),
            "Mystery" to listOf(
                "\\bmurder(?:ed)?\\b", "\\bwhodunit\\b", "\\bclues?\\b",
                "\\bsuspects?\\b", "\\balibis?\\b", "\\bforensics?\\b",
                "\\bunsolved\\b", "\\bdisappear(?:ed|ance)\\b", "\\bvanished\\b",
                "\\bcorpse\\b", "\\binvestigat\\w+\\b", "\\binterrogat\\w+\\b",
                "\\bred herring\\b", "\\bmysterious\\b"
            ),
            "Thriller" to listOf(
                "\\bassassin\\w*\\b", "\\bconspirac\\w+\\b", "\\bespionage\\b",
                "\\bterrorists?\\b", "\\bkidnap\\w*\\b", "\\bhostages?\\b",
                "\\bmanhunt\\b", "\\bstalkers?\\b", "\\bsabotage\\b",
                "\\bundercover\\b", "\\boperatives?\\b", "\\bbombs?\\b",
                "\\bsnipers?\\b", "\\bfugitive\\b", "\\brace against time\\b"
            ),
            "Romance" to listOf(
                "\\bromance\\b", "\\blovers?\\b", "\\bkiss(?:ed|ing)?\\b",
                "\\bsoulmates?\\b", "\\bwedding\\b", "\\bbride\\b", "\\bgroom\\b",
                "\\bcourtship\\b", "\\bpassionate\\b", "\\bembrace[d]?\\b",
                "\\bblush(?:ed|ing)?\\b", "\\bheartbroken\\b", "\\bin love with\\b"
            ),
            "Horror" to listOf(
                "\\bghosts?\\b", "\\bhaunted\\b", "\\bdemons?\\b", "\\bdemonic\\b",
                "\\bvampires?\\b", "\\bzombies?\\b", "\\bnightmares?\\b",
                "\\bcreepy\\b", "\\bpossessed\\b", "\\bexorcism\\b",
                "\\bslasher\\b", "\\bmacabre\\b", "\\bsinister\\b", "\\bcursed\\b",
                "\\bhorrif\\w+\\b"
            ),
            "Historical" to listOf(
                "\\bemperor\\b", "\\bempress\\b", "\\bdynasty\\b", "\\bempires?\\b",
                "\\brevolutionary\\b", "\\bmonarchy\\b", "\\bmedieval\\b",
                "\\bvictorian\\b", "\\brenaissance\\b", "\\bcolonial\\b",
                "\\bwartime\\b", "\\bregiment\\b", "\\bcavalry\\b", "\\bmuskets?\\b",
                "\\bcarriages?\\b", "\\bballroom\\b", "\\baristocrats?\\b"
            ),
            "Adventure" to listOf(
                "\\bexpedition\\w*\\b", "\\btreasure\\b", "\\bjungles?\\b",
                "\\bsafari\\b", "\\bvoyages?\\b", "\\bcastaway\\b", "\\bshipwreck\\b",
                "\\bexplorers?\\b", "\\bcompass\\b", "\\braft\\b", "\\bsummit\\b",
                "\\bwilderness\\b", "\\bsurvival\\b", "\\bpirates?\\b",
                "\\bdesert island\\b", "\\bjourney\\w*\\b"
            ),
            "Literary" to listOf(
                "\\bmemories\\b", "\\bgrief\\b", "\\bchildhood\\b", "\\bnostalgia\\b",
                "\\bloneliness\\b", "\\bmelancholy\\b", "\\bpoet(?:ry)?\\b",
                "\\bhometown\\b", "\\bimmigrant\\w*\\b", "\\bmarriage\\b",
                "\\bidentity\\b", "\\bletters from\\b"
            ),
            "Young Adult" to listOf(
                "\\bteenagers?\\b", "\\bteenage\\b", "\\bhigh school\\b",
                "\\bprom\\b", "\\bcrush\\b", "\\bhomework\\b", "\\bsophomore\\b",
                "\\bfreshman\\b", "\\bcheerleader\\b", "\\bquarterback\\b",
                "\\bclassmates?\\b", "\\bbest friend\\b", "\\btexting\\b"
            ),
            "Dystopian" to listOf(
                "\\bdystopi\\w+\\b", "\\btotalitarian\\b", "\\bsurveillance\\b",
                "\\brebellion\\b", "\\brebels\\b", "\\buprising\\b", "\\bregime\\b",
                "\\bpropaganda\\b", "\\brations?\\b", "\\bcurfew\\b",
                "\\bfactions?\\b", "\\boppression\\b", "\\bresistance\\b",
                "\\bdictator\\w*\\b"
            ),
            "Detective" to listOf(
                "\\bdetectives?\\b", "\\binspector\\b", "\\bhomicide\\b",
                "\\bprecinct\\b", "\\bcrime scene\\b", "\\bcoroner\\b",
                "\\bsleuth\\b", "\\bprivate eye\\b", "\\bfingerprints?\\b",
                "\\bwitnesses?\\b", "\\bvictims?\\b", "\\bculprit\\b",
                "\\bevidence\\b", "\\bconstable\\b"
            )
        ).map { (genre, patterns) -> genre to patterns.map { Regex(it, RegexOption.IGNORE_CASE) } }

        /** Title-cased canonical names; also the label set offered to the LLM. */
        val KNOWN_GENRES = PROFILES.map { it.first }
    }
}

/**
 * Merges decision-ranked genres (best first) in front of [heuristic] ones.
 * Ranked genres below [threshold] are dropped, except the top one which is
 * always kept. Names are de-duplicated case-insensitively; at most [max] result.
 * Names are assumed canonical already (they come from the known genre list).
 */
internal fun selectGenres(
    ranked: List<Pair<String, Float>>,
    heuristic: List<String>,
    max: Int,
    threshold: Float
): List<String> {
    val chosen = ranked.filterIndexed { i, (_, p) -> i == 0 || p >= threshold }.map { it.first }
    val merged = mutableListOf<String>()
    for (name in chosen + heuristic) {
        if (merged.none { it.equals(name, ignoreCase = true) }) merged.add(name)
        if (merged.size == max) break
    }
    return merged
}
