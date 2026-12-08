/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:Suppress("FunctionName")

package com.skald.ui.start

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.maxmaster.materialmascot.config.MascotFinish
import com.maxmaster.materialmascot.engine.EyeStyle
import com.skald.R
import com.skald.presentation.mascot.MascotColorOption
import com.skald.presentation.mascot.MascotEnergyOption
import com.skald.presentation.mascot.storedEnergy
import com.skald.presentation.mascot.storedFinish
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.common.helpers.LocalSettings
import kotlin.math.absoluteValue

/**
 * The companion's wardrobe, as a stack of dials you spin.
 *
 * Every axis uses the same gesture — swipe the reel, the value under the
 * marker wins — so there is one thing to learn rather than a screenful of
 * chips to read. Nothing here previews the bot: the scaffold above already
 * renders the live companion, and it re-reads these settings as they change,
 * so the hero IS the preview. A second bot on this page would be two bots.
 */
fun LazyListScope.StartMascotStyleDeck() {
    item {
        Spacer(Modifier.height(4.dp))
        StyledText(
            text = stringResource(R.string.start_style_deck_hint),
            style = MaterialTheme.typography.bodySmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        )
        Spacer(Modifier.height(8.dp))
    }

    item {
        val settings = LocalSettings.current
        StyleDial(
            title = stringResource(R.string.mascot_shape_option),
            values = SHAPES,
            selected = SHAPES.firstOrNull {
                it.equals(settings.mascotShape.value, ignoreCase = true)
            } ?: SHAPES.first(),
            label = { it.lowercase().replaceFirstChar { c -> c.uppercase() } },
            onSelect = { settings.mascotShape.update(it) }
        )
    }

    item {
        val settings = LocalSettings.current
        StyleDial(
            title = stringResource(R.string.mascot_eye_style_option),
            values = EyeStyle.entries,
            selected = EyeStyle.entries.firstOrNull {
                it.name == settings.mascotEyeStyle.value
            } ?: EyeStyle.CLASSIC,
            label = { stringResource(eyeStyleLabel(it)) },
            onSelect = { settings.mascotEyeStyle.update(it.name) }
        )
    }

    item {
        val settings = LocalSettings.current
        StyleDial(
            title = stringResource(R.string.mascot_color_option),
            values = MascotColorOption.entries,
            selected = runCatching {
                MascotColorOption.valueOf(settings.mascotColor.value)
            }.getOrDefault(MascotColorOption.THEME),
            label = { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } },
            onSelect = { settings.mascotColor.update(it.name) }
        )
    }

    item {
        val settings = LocalSettings.current
        StyleDial(
            title = stringResource(R.string.mascot_finish_option),
            values = MascotFinish.entries,
            selected = storedFinish(settings.mascotFinish.value),
            label = { stringResource(finishLabel(it)) },
            onSelect = { settings.mascotFinish.update(it.name) }
        )
    }

    item {
        val settings = LocalSettings.current
        StyleDial(
            title = stringResource(R.string.mascot_cat_option),
            values = listOf(false, true),
            selected = settings.mascotCatEars.value,
            label = {
                stringResource(if (it) R.string.mascot_cat_on else R.string.mascot_cat_off)
            },
            onSelect = { settings.mascotCatEars.update(it) }
        )
    }

    item {
        val settings = LocalSettings.current
        StyleDial(
            title = stringResource(R.string.mascot_motion_intensity_option),
            values = MascotEnergyOption.entries,
            selected = storedEnergy(settings.mascotMotionIntensity.value),
            label = { stringResource(energyLabel(it)) },
            onSelect = { settings.mascotMotionIntensity.update(it.name) }
        )
        Spacer(Modifier.height(12.dp))
    }
}

/** Body shapes the engine draws, in the order they read as a family. */
private val SHAPES = listOf("BALL", "EGG", "HEXAGON", "PLAY", "BURST", "COMET")

private fun eyeStyleLabel(style: EyeStyle) = when (style) {
    EyeStyle.CLASSIC -> R.string.mascot_eye_style_classic
    EyeStyle.BIG -> R.string.mascot_eye_style_big
    EyeStyle.ROUND -> R.string.mascot_eye_style_round
    EyeStyle.DOT -> R.string.mascot_eye_style_dot
    EyeStyle.VIZOR -> R.string.mascot_eye_style_vizor
    else -> R.string.mascot_eye_style_classic
}

private fun finishLabel(finish: MascotFinish) = when (finish) {
    MascotFinish.FLAT -> R.string.mascot_finish_flat
    MascotFinish.CHROME -> R.string.mascot_finish_chrome
    MascotFinish.OUTLINE -> R.string.mascot_finish_outline
    else -> R.string.mascot_finish_flat
}

private fun energyLabel(energy: MascotEnergyOption) = when (energy) {
    MascotEnergyOption.CALM -> R.string.mascot_motion_intensity_calm
    MascotEnergyOption.LIVELY -> R.string.mascot_motion_intensity_lively
    MascotEnergyOption.WILD -> R.string.mascot_motion_intensity_wild
}

/**
 * One axis as a spinnable reel: the centred value is the chosen one, its
 * neighbours sit dimmed and shrunk to either side so the reel reads as a
 * continuous strip rather than a row of equal buttons.
 *
 * Writes on `settledPage`, not `currentPage` — mid-fling the pager reports
 * every page it passes over, and persisting those would fire a haptic per
 * frame of the fling and thrash the settings store.
 */
@Composable
private fun <T> StyleDial(
    title: String,
    values: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit
) {
    val settings = LocalSettings.current
    val haptics = LocalHapticFeedback.current
    val hapticsEnabled = settings.hapticFeedback.value
    // The same switch that stops the bot bobbing stops the reel easing.
    val motion = settings.mascotMotion.value

    val startIndex = values.indexOf(selected).coerceAtLeast(0)
    val pagerState = rememberPagerState(initialPage = startIndex) { values.size }

    // Read through a live ref, not the captured parameter: this effect is not
    // keyed on `selected` and never restarts, so comparing against the value
    // captured at first composition left the dial permanently out of sync the
    // moment you swiped away and back (BALL -> EGG -> BALL wrote EGG, then
    // saw "BALL != BALL" and skipped the write home).
    val current by rememberUpdatedState(selected)
    LaunchedEffect(pagerState, values) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            val value = values.getOrNull(page) ?: return@collect
            if (value != current) {
                onSelect(value)
                if (hapticsEnabled) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                }
            }
        }
    }

    Column(Modifier.padding(vertical = 6.dp)) {
        StyledText(
            text = title,
            style = MaterialTheme.typography.labelMedium.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            modifier = Modifier.padding(start = 20.dp, bottom = 2.dp)
        )
        HorizontalPager(
            state = pagerState,
            // Wide side padding is what makes the neighbours peek; without it
            // each page fills the width and the reel looks like a single label.
            contentPadding = PaddingValues(horizontal = 104.dp),
            pageSpacing = 4.dp,
            modifier = Modifier
                .fillMaxWidth()
                // Minimum, not fixed: these are titleMedium labels, and a hard
                // height clips them once the system font scale is raised.
                .heightIn(min = 46.dp)
        ) { page ->
            val distance = (
                (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                ).absoluteValue.coerceIn(0f, 1f)
            val settle = 1f - distance

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (motion) {
                            alpha = lerp(0.3f, 1f, settle)
                            scaleX = lerp(0.82f, 1f, settle)
                            scaleY = scaleX
                        } else {
                            alpha = if (settle > 0.5f) 1f else 0.3f
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                StyledText(
                    text = label(values[page]),
                    style = MaterialTheme.typography.titleMedium.copy(
                        color = if (settle > 0.5f) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    ),
                    maxLines = 1
                )
            }
        }
    }
}
