package com.skald.ui.settings.general.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.materialmascot.MaterialMascot
import com.skald.materialmascot.MascotConfig
import com.skald.materialmascot.MascotExpression
import com.skald.materialmascot.MascotStyle
import com.skald.presentation.mascot.MascotColorOption
import com.skald.presentation.mascot.MascotExpressionOption
import com.skald.presentation.mascot.MascotMotionOption
import com.skald.presentation.mascot.MascotStyleOption
import com.skald.presentation.mascot.colorFor
import com.skald.ui.common.components.settings.ChipsWithTitle
import com.skald.ui.common.components.settings.SwitchWithTitle
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.common.model.ListItem
import com.skald.ui.settings.components.SettingsSubcategoryNote

@Composable
fun currentMascotConfig(): MascotConfig {
    val settings = LocalSettings.current
    return MascotConfig(
        enabled = settings.mascotEnabled.value,
        color = runCatching { MascotColorOption.valueOf(settings.mascotColor.value) }
            .getOrDefault(MascotColorOption.THEME).colorFor(MaterialTheme.colorScheme),
        style = runCatching { MascotStyle.valueOf(settings.mascotStyle.value) }
            .getOrDefault(MascotStyle.BOOK_WISP),
        expression = runCatching { MascotExpression.valueOf(settings.mascotExpression.value) }
            .getOrDefault(MascotExpression.CURIOUS),
        motion = settings.mascotMotion.value,
        motionScale = runCatching {
            MascotMotionOption.valueOf(settings.mascotMotionIntensity.value).scale
        }.getOrDefault(MascotMotionOption.LIVELY.scale)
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
            MaterialMascot(Modifier.size(104.dp), currentMascotConfig(), null)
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
                    title = it.readableName(),
                    selected = it.name == settings.mascotColor.value
                )
            },
            onClick = { settings.mascotColor.update(it.name) }
        )
        ChipsWithTitle(
            title = stringResource(R.string.mascot_style_option),
            chips = MascotStyleOption.entries.map {
                ListItem(item = it, title = it.label(), selected = it.name == settings.mascotStyle.value)
            },
            onClick = { settings.mascotStyle.update(it.name) }
        )
        ChipsWithTitle(
            title = stringResource(R.string.mascot_expression_option),
            chips = MascotExpressionOption.entries.map {
                ListItem(
                    item = it,
                    title = it.readableName(),
                    selected = it.name == settings.mascotExpression.value
                )
            },
            onClick = { settings.mascotExpression.update(it.name) }
        )
        SwitchWithTitle(
            selected = settings.mascotMotion.value,
            title = stringResource(R.string.mascot_motion_option),
            description = stringResource(R.string.mascot_motion_option_desc)
        ) { settings.mascotMotion.update(!settings.mascotMotion.lastValue) }
        SwitchWithTitle(
            selected = settings.mascotReactToStatus.value,
            title = stringResource(R.string.mascot_react_to_status_option),
            description = stringResource(R.string.mascot_react_to_status_option_desc)
        ) { settings.mascotReactToStatus.update(!settings.mascotReactToStatus.lastValue) }
        ChipsWithTitle(
            title = stringResource(R.string.mascot_motion_intensity_option),
            chips = MascotMotionOption.entries.map {
                ListItem(
                    item = it,
                    title = when (it) {
                        MascotMotionOption.CALM -> stringResource(R.string.mascot_motion_intensity_calm)
                        MascotMotionOption.LIVELY -> stringResource(R.string.mascot_motion_intensity_lively)
                        MascotMotionOption.WILD -> stringResource(R.string.mascot_motion_intensity_wild)
                    },
                    selected = it.name == settings.mascotMotionIntensity.value
                )
            },
            onClick = { settings.mascotMotionIntensity.update(it.name) }
        )
    }
}

private fun Enum<*>.readableName(): String =
    name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

@Composable
private fun MascotStyleOption.label(): String = when (this) {
    MascotStyleOption.BOOK_WISP -> stringResource(R.string.mascot_style_book_wisp)
    MascotStyleOption.SPARK -> stringResource(R.string.mascot_style_spark)
    MascotStyleOption.CIRCLE -> stringResource(R.string.mascot_style_circle)
    MascotStyleOption.SOFT_BLOB -> stringResource(R.string.mascot_style_soft_blob)
    MascotStyleOption.HEXAGON -> stringResource(R.string.mascot_style_hexagon)
    MascotStyleOption.TRIANGLE -> stringResource(R.string.mascot_style_triangle)
}
