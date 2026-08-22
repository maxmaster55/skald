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
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.ui.MaterialBot
import com.skald.R
import com.skald.presentation.mascot.MascotColorOption
import com.skald.presentation.mascot.MascotEnergyOption
import com.skald.presentation.mascot.MascotPaletteEasing
import com.skald.presentation.mascot.colorFor
import com.skald.presentation.mascot.eyeColorFor
import com.skald.presentation.mascot.storedBotState
import com.skald.presentation.mascot.storedEnergy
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
        state = storedBotState(settings.mascotExpression.value),
        color = body,
        eyeColor = eye,
        size = size,
        motion = settings.mascotMotion.value,
        energy = storedEnergy(settings.mascotMotionIntensity.value).energy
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
            MaterialBot(config = currentMascotConfig(104.dp))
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
