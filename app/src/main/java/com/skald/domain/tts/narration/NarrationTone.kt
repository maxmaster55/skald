package com.skald.domain.tts.narration

/** A small, stable tone vocabulary that can be rendered by every TTS backend. */
enum class NarrationTone(val speedMultiplier: Float, val pitchMultiplier: Float) {
    NEUTRAL(1f, 1f),
    CHEERFUL(1.04f, 1.08f),
    TENDER(0.92f, 0.96f),
    OMINOUS(0.86f, 0.82f),
    TENSE(1.07f, 1.03f),
    SAD(0.88f, 0.90f),
    ANGRY(1.10f, 1.06f)
}

/** How much of a book is prepared ahead of narration. */
enum class ToneAnalysisScope { CURRENT_CHAPTER, CHAPTER_BUFFER, WHOLE_BOOK }

/**
 * Fast, private fallback while the optional deep model is unavailable. The
 * vocabulary is deliberately conservative: a false dramatic cue is worse than
 * a neutral line, and a later model pass can replace this result.
 */
object HeuristicToneAnalyzer {
    fun classify(text: String): NarrationTone {
        val line = text.lowercase()
        return when {
            listOf("screamed", "roared", "furious", "rage", "slammed").any(line::contains) -> NarrationTone.ANGRY
            listOf("shadow", "darkness", "whispered", "dread", "terror", "blood").any(line::contains) -> NarrationTone.OMINOUS
            listOf("suddenly", "alarm", "run!", "danger", "exploded").any(line::contains) -> NarrationTone.TENSE
            listOf("smiled", "laughed", "joy", "wonderful", "delighted").any(line::contains) -> NarrationTone.CHEERFUL
            listOf("softly", "gently", "kiss", "beloved", "warmth").any(line::contains) -> NarrationTone.TENDER
            listOf("wept", "cried", "alone", "grief", "sorrow").any(line::contains) -> NarrationTone.SAD
            else -> NarrationTone.NEUTRAL
        }
    }
}
