package com.skald.presentation.mascot

import androidx.annotation.StringRes
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.maxmaster.materialmascot.config.MascotFinish
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.engine.EyeStyle
import com.skald.R
import com.skald.domain.tts.narration.Speaker
import kotlin.math.abs

enum class MascotColorOption { AUTO, THEME, COMPLEMENTARY, MINT, SUNSET, LAVENDER }

/** bloub's resting palette: near-black ink body on paper, inverted for dark surfaces. */
private val INK = Color(0xFF0A0A0C)
private val CREME = Color(0xFFF1EFE9)

/** Same curve family as the mascot's own morphs: fast settle, no overshoot. */
internal val MascotPaletteEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

fun MascotColorOption.colorFor(scheme: ColorScheme): Color = when (this) {
    MascotColorOption.AUTO -> if (scheme.surface.luminance() < 0.5f) CREME else INK
    MascotColorOption.THEME -> scheme.primary
    MascotColorOption.COMPLEMENTARY -> scheme.primary.complementary()
    MascotColorOption.MINT -> Color(0xFF2F8F83)
    MascotColorOption.SUNSET -> Color(0xFFC66A3D)
    MascotColorOption.LAVENDER -> Color(0xFF8064B8)
}

/**
 * 180° round the hue wheel from the theme's primary — the bot reads as
 * "belongs to this theme" without ever being the same color as the chrome
 * around it, on every one of the app's ~18 palettes and both light/dark.
 */
private fun Color.complementary(): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV(
        (red * 255f).toInt().coerceIn(0, 255),
        (green * 255f).toInt().coerceIn(0, 255),
        (blue * 255f).toInt().coerceIn(0, 255),
        hsv
    )
    hsv[0] = (hsv[0] + 180f) % 360f
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/**
 * Eye color that keeps the face readable against any chosen body color:
 * white capsules on dark bodies, ink capsules on light ones.
 */
fun eyeColorFor(body: Color): Color = if (body.luminance() < 0.5f) Color.White else INK

/**
 * The narrator bot wears its speaker: a stable, distinct body color per voice.
 * Narrator is the storyteller blue; every named character hashes into the
 * bloub palette; unattributed dialogue gets gray.
 */
fun Speaker.mascotColor(): Color = when (this) {
    Speaker.Narrator -> Color(0xFF3B93F0)
    Speaker.UnknownSpeaker -> Color(0xFFA3A3A3)
    is Speaker.Character -> {
        val palette = arrayOf(
            Color(0xFFE8483F), // rouge
            Color(0xFFF08A24), // orange
            Color(0xFFF0B429), // ambre
            Color(0xFF3ECF8E), // vert
            Color(0xFF2FBFA0), // turquoise
            Color(0xFF8B5CF6), // violet
            Color(0xFFE152B0), // rose
            Color(0xFF2F8F83)  // menthe
        )
        palette[abs(name.hashCode()) % palette.size]
    }
}

fun storedBotState(raw: String): BotState = when (raw.uppercase()) {
    "CURIOUS" -> BotState.Listening
    "FOCUSED", "THINKING" -> BotState.Thinking
    "EXCITED", "SUCCESS", "HAPPY" -> BotState.Happy
    "SAD" -> BotState.Sad
    "LOVE" -> BotState.Love
    "SILLY" -> BotState.Silly
    "ERROR", "ALERT" -> BotState.Alert
    else -> BotState.fromName(raw)
}

/**
 * The mascot's energy dial, exposed as three named levels and passed on as
 * `MascotConfig.energy`. The home-screen widget flips its frames faster with
 * more energy; the in-app bots ignore it while material-mascot's Rust core has
 * one fixed liveliness (the library keeps the field for compatibility).
 */
enum class MascotEnergyOption(val energy: Float) {
    CALM(1f),
    LIVELY(1.9f),
    WILD(2.4f)
}

/** Resolve a stored finish string, tolerating legacy or unknown values. */
fun storedFinish(raw: String): MascotFinish =
    MascotFinish.entries.firstOrNull { it.name == raw.uppercase() } ?: MascotFinish.CHROME

/** Resolve a stored intensity string, tolerating legacy or unknown values. */
fun storedEnergy(raw: String): MascotEnergyOption =
    MascotEnergyOption.entries.firstOrNull { it.name == raw.uppercase() } ?: MascotEnergyOption.LIVELY

/** User-facing name of a finish, shared by settings and onboarding. */
@StringRes
fun MascotFinish.labelRes(): Int = when (this) {
    MascotFinish.FLAT -> R.string.mascot_finish_flat
    MascotFinish.CHROME -> R.string.mascot_finish_chrome
    MascotFinish.OUTLINE -> R.string.mascot_finish_outline
    MascotFinish.CLAY -> R.string.mascot_finish_clay
    MascotFinish.NEON -> R.string.mascot_finish_neon
    MascotFinish.PIXEL -> R.string.mascot_finish_pixel
    MascotFinish.LED -> R.string.mascot_finish_led
}

/** User-facing name of an eye style, shared by settings and onboarding. */
@StringRes
fun EyeStyle.labelRes(): Int = when (this) {
    EyeStyle.GROK -> R.string.mascot_eye_style_grok
    EyeStyle.CLASSIC -> R.string.mascot_eye_style_classic
    EyeStyle.BIG -> R.string.mascot_eye_style_big
    EyeStyle.ROUND -> R.string.mascot_eye_style_round
    EyeStyle.PUPIL -> R.string.mascot_eye_style_pupil
    EyeStyle.BLOCK -> R.string.mascot_eye_style_block
    EyeStyle.VIZOR -> R.string.mascot_eye_style_vizor
    EyeStyle.DOT -> R.string.mascot_eye_style_dot
}
