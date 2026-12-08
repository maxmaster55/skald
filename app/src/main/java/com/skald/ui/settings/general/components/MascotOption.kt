package com.skald.ui.settings.general.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.maxmaster.materialmascot.config.MascotConfig
import com.maxmaster.materialmascot.config.MascotFinish
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.engine.EyeStyle
import com.skald.ui.main.CompanionBot
import com.skald.ui.main.MascotSurroundings
import com.skald.R
import com.skald.presentation.mascot.MascotColorOption
import com.skald.presentation.mascot.MascotEnergyOption
import com.skald.presentation.mascot.MascotPaletteEasing
import com.skald.presentation.mascot.colorFor
import com.skald.presentation.mascot.eyeColorFor
import com.skald.presentation.mascot.storedBotState
import com.skald.presentation.mascot.storedEnergy
import com.skald.presentation.mascot.storedFinish
import com.skald.ui.common.components.settings.ChipsWithTitle
import com.skald.ui.common.components.settings.SwitchWithTitle
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.common.model.ListItem
import com.skald.ui.settings.components.SettingsSubcategoryNote

@Composable
fun currentMascotConfig(size: Dp = 64.dp): MascotConfig {
    val settings = LocalSettings.current
    val option = runCatching { MascotColorOption.valueOf(settings.mascotColor.value) }
        .getOrDefault(MascotColorOption.THEME)
    // Theme reaction: when the palette changes (dark/light flip, dynamic
    // color, user picking another option) the bot glides into its new coat
    // with an ease-out instead of snapping.
    val finish = storedFinish(settings.mascotFinish.value)
    // The chrome finish shades whatever body color the theme picks; it does
    // not override it. The eye bloom already switches itself off when the
    // eyes are not brighter than the body, so a light bot stays correct.
    val targetBody = option.colorFor(MaterialTheme.colorScheme)
    val targetEye = eyeColorFor(targetBody)
    val body by animateColorAsState(
        targetValue = targetBody,
        animationSpec = tween(durationMillis = 550, easing = MascotPaletteEasing),
        label = "mascotBody"
    )
    val eye by animateColorAsState(
        targetValue = targetEye,
        animationSpec = tween(durationMillis = 550, easing = MascotPaletteEasing),
        label = "mascotEye"
    )
    return MascotConfig(
        enabled = settings.mascotEnabled.value,
        color = body,
        eyeColor = eye,
        size = size,
        motion = settings.mascotMotion.value,
        energy = storedEnergy(settings.mascotMotionIntensity.value).energy,
        eyeStyle = runCatching {
            EyeStyle.valueOf(settings.mascotEyeStyle.value)
        }.getOrDefault(EyeStyle.CLASSIC),
        finish = finish,
        cat = settings.mascotCatEars.value,
        state = shapeState(settings) ?: storedBotState(settings.mascotExpression.value)
    )
}

@Composable
fun MascotOption() {
    val settings = LocalSettings.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier.fillMaxWidth().size(132.dp),
            contentAlignment = Alignment.Center
        ) {
            // The preview rides the shared CompanionBot, so it wobbles and
            // pulls a Silly face when the phone is shaken like every other
            // instance. The state comes from currentMascotConfig so the shape
            // picker (EGG/BURST/COMET...) shows up here too, while still being
            // pinned as an explicit override the status bus can't hijack.
            CompanionBot(
                size = 104.dp,
                // A preview has to show the chosen state as it is.
                surroundings = MascotSurroundings.Open,
                state = currentMascotConfig(104.dp).state
            )
        }
        SettingsSubcategoryNote(
            text = stringResource(R.string.mascot_preview_note),
            verticalPadding = 0.dp
        )
        SwitchWithTitle(
            selected = settings.mascotEnabled.value,
            title = stringResource(R.string.mascot_enabled_option),
            description = stringResource(R.string.mascot_enabled_option_desc)
        ) { settings.mascotEnabled.update(!settings.mascotEnabled.lastValue) }
        ChipsWithTitle(
            title = stringResource(R.string.mascot_placement_option),
            chips = listOf("FLOATING" to R.string.mascot_placement_floating,
                "NAV_BAR" to R.string.mascot_placement_nav_bar).map { (raw, label) ->
                ListItem(
                    item = raw,
                    title = stringResource(label),
                    selected = settings.mascotPlacement.value == raw
                )
            },
            onClick = { settings.mascotPlacement.update(it) }
        )
        ChipsWithTitle(
            title = stringResource(R.string.mascot_color_option),
            chips = MascotColorOption.entries.map {
                ListItem(
                    item = it,
                    title = it.name.lowercase().replaceFirstChar { c -> c.uppercase() },
                    selected = it.name == settings.mascotColor.value
                )
            },
            onClick = { settings.mascotColor.update(it.name) }
        )
        ChipsWithTitle(
            title = stringResource(R.string.mascot_expression_option),
            chips = BotState.all.map {
                ListItem(
                    item = it,
                    title = it.name.replaceFirstChar { c -> c.uppercase() },
                    // Resolve through storedBotState so legacy values
                    // (CURIOUS, EXCITED...) still highlight the right chip.
                    selected = storedBotState(settings.mascotExpression.value) == it
                )
            },
            onClick = { settings.mascotExpression.update(it.name) }
        )
        ChipsWithTitle(
            title = stringResource(R.string.mascot_finish_option),
            chips = MascotFinish.entries.map {
                ListItem(
                    item = it,
                    title = stringResource(
                        when (it) {
                            MascotFinish.FLAT -> R.string.mascot_finish_flat
                            MascotFinish.CHROME -> R.string.mascot_finish_chrome
                            MascotFinish.OUTLINE -> R.string.mascot_finish_outline
                            else -> R.string.mascot_finish_flat
                        }
                    ),
                    selected = it == storedFinish(settings.mascotFinish.value)
                )
            },
            onClick = { settings.mascotFinish.update(it.name) }
        )
        ChipsWithTitle(
            title = stringResource(R.string.mascot_eye_style_option),
            chips = EyeStyle.entries.map {
                ListItem(
                    item = it,
                    title = stringResource(
                        when (it) {
                            EyeStyle.CLASSIC -> R.string.mascot_eye_style_classic
                            EyeStyle.BIG -> R.string.mascot_eye_style_big
                            EyeStyle.ROUND -> R.string.mascot_eye_style_round
                            EyeStyle.DOT -> R.string.mascot_eye_style_dot
                            EyeStyle.VIZOR -> R.string.mascot_eye_style_vizor
                            else -> R.string.mascot_eye_style_classic
                        }
                    ),
                    selected = it.name == settings.mascotEyeStyle.value
                )
            },
            onClick = { settings.mascotEyeStyle.update(it.name) }
        )
        SwitchWithTitle(
            selected = settings.mascotCatEars.value,
            title = stringResource(R.string.mascot_cat_option),
            description = stringResource(R.string.mascot_cat_option_desc)
        ) { settings.mascotCatEars.update(!settings.mascotCatEars.lastValue) }
        SwitchWithTitle(
            selected = settings.mascotShakeBuzz.value,
            title = stringResource(R.string.mascot_shake_buzz_option),
            description = stringResource(R.string.mascot_shake_buzz_option_desc)
        ) { settings.mascotShakeBuzz.update(!settings.mascotShakeBuzz.lastValue) }
        SwitchWithTitle(
            selected = settings.mascotMotion.value,
            title = stringResource(R.string.mascot_motion_option),
            description = stringResource(R.string.mascot_motion_option_desc)
        ) { settings.mascotMotion.update(!settings.mascotMotion.lastValue) }
        ChipsWithTitle(
            title = stringResource(R.string.mascot_motion_intensity_option),
            chips = MascotEnergyOption.entries.map {
                ListItem(
                    item = it,
                    title = stringResource(
                        when (it) {
                            MascotEnergyOption.CALM -> R.string.mascot_motion_intensity_calm
                            MascotEnergyOption.LIVELY -> R.string.mascot_motion_intensity_lively
                            MascotEnergyOption.WILD -> R.string.mascot_motion_intensity_wild
                        }
                    ),
                    // Resolve through storedEnergy so legacy stored values
                    // (anything unknown falls back to LIVELY) highlight right.
                    selected = storedEnergy(settings.mascotMotionIntensity.value) == it
                )
            },
            onClick = { settings.mascotMotionIntensity.update(it.name) }
        )
        SwitchWithTitle(
            selected = settings.mascotReactToStatus.value,
            title = stringResource(R.string.mascot_react_to_status_option),
            description = stringResource(R.string.mascot_react_to_status_option_desc)
        ) { settings.mascotReactToStatus.update(!settings.mascotReactToStatus.lastValue) }
    }
}


/** Shape picker override; null = follow the expression chips. */
@Composable
private fun shapeState(
    settings: com.skald.data.settings.SettingsManager
): BotState? = when (settings.mascotShape.value.uppercase()) {
    "EGG" -> BotState.Egg
    "HEXAGON" -> BotState.Hexagon
    "PLAY" -> BotState.Play
    "BURST" -> BotState.Burst
    "COMET" -> BotState.Comet
    else -> null
}
