/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.main

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.R
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.ui.MaterialBot
import com.skald.presentation.mascot.MascotStatus
import com.skald.presentation.mascot.MascotOperation
import com.skald.presentation.mascot.MascotStatusController
import com.skald.presentation.mascot.mascotExpression
import com.skald.presentation.widget.NarrationPlaybackBridge
import com.maxmaster.materialmascot.live.BotStage
import com.maxmaster.materialmascot.live.DIZZY_FACE_THRESHOLD
import com.maxmaster.materialmascot.live.LocalShakeDizzy
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.settings.general.components.currentMascotConfig
import kotlinx.coroutines.delay
import com.skald.presentation.mascot.LocalMascotActionSink
import com.skald.presentation.mascot.mascotColor
import com.skald.presentation.mascot.eyeColorFor
import com.skald.presentation.mascot.MascotPaletteEasing
import com.skald.presentation.mascot.MascotAction
import com.skald.data.analysis.service.NovelAnalysisService
import com.skald.data.audiobook.AudiobookGenerationService
import com.skald.data.tts.TtsInstallState
import com.skald.data.tts.service.ModelDownloadService
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import kotlin.math.abs

/**
 * Keeps the companion visible throughout the app and turns real background
 * operations into an eye-only status language. The compact idle state stays
 * out of the way; active states expand briefly so their meaning is obvious.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MascotStatusHost(
    controller: MascotStatusController,
    modifier: Modifier = Modifier,
    defaultAction: MascotAction? = null
) {
    val state = controller.state.collectAsStateWithLifecycle().value
    val settings = LocalSettings.current
    if (!settings.mascotEnabled.value) return
    // A screen showing its own big companion (empty library, start screen)
    // takes the stage; the pill steps aside instead of doubling the bot.
    if (BotStage.bigCompanionOnStage) return

    val configured = currentMascotConfig()
    val reactsToStatus = settings.mascotReactToStatus.value
    // The shared action-to-expression table drives the face; without it the
    // bot simply rests in its configured state.
    val botState =
        if (reactsToStatus) mascotExpression(state.status, state.operation) ?: configured.state
        else configured.state

    // App awareness: greet a theme flip with a wink once the new coat lands.
    val surfaceLuminance = MaterialTheme.colorScheme.surface.luminance()
    var celebrating by remember { mutableStateOf(false) }
    var firstComposition by remember { mutableStateOf(true) }
    LaunchedEffect(surfaceLuminance) {
        if (firstComposition) {
            firstComposition = false
            return@LaunchedEffect
        }
        celebrating = true
        delay(1600)
        celebrating = false
    }
    // Precedence: dizzy Silly > greeting Greet > theme-celebrate Happy >
    // narration Narrating > the status expression above.
    val awareState = when {
        // Fresh app open or return: an actual hello — lean in, hop, wave.
        // This used to borrow Love, which reads as adoration, not greeting.
        state.greeting && state.status == MascotStatus.IDLE -> BotState.Greet
        // App awareness: greet a theme flip with a wink once the new coat lands.
        celebrating && state.status == MascotStatus.IDLE -> BotState.Happy
        // Reads along while an audiobook is playing.
        reactsToStatus && state.status == MascotStatus.IDLE &&
            !state.greeting && NarrationPlaybackBridge.isPlaying -> BotState.Narrating
        else -> botState
    }
    // Shaken too hard: the wobble takes over the face until it sobers up.
    // Reading the level here subscribes the host for the dizzy spell only —
    // the decay ticks a couple of seconds, then this stops recomposing.
    // Tint follows whoever is speaking, easing between voices on the same
    // curve the player uses so the two surfaces agree.
    val speaker = NarrationPlaybackBridge.speaker
    val speakingColor = if (speaker != null) {
        animateColorAsState(
            targetValue = speaker.mascotColor(),
            animationSpec = tween(durationMillis = 550, easing = MascotPaletteEasing),
            label = "pillSpeakerColor"
        ).value
    } else {
        null
    }

    val dizzy = LocalShakeDizzy.current
    val shownState =
        if (dizzy != null && dizzy.level.floatValue > DIZZY_FACE_THRESHOLD) BotState.Silly
        else awareState
    val description = when (state.status) {
        MascotStatus.IDLE -> R.string.mascot_status_idle
        MascotStatus.WORKING -> R.string.mascot_status_working
        MascotStatus.SLOW -> R.string.mascot_status_slow_cute
        MascotStatus.SUCCESS -> R.string.mascot_status_success
        MascotStatus.ERROR -> R.string.mascot_status_error
    }
    val action = LocalMascotActionSink.current?.value ?: defaultAction
    val active = reactsToStatus && state.status != MascotStatus.IDLE
    val analysisProgress = NovelAnalysisService.active.collectAsStateWithLifecycle().value
    val audiobookProgress = AudiobookGenerationService.active.collectAsStateWithLifecycle().value
    val voiceDownload = ModelDownloadService.state.collectAsStateWithLifecycle().value?.install
    val modelDownload = ModelDownloadService.deepScanState.collectAsStateWithLifecycle().value?.second
    val searchDownload = ModelDownloadService.searchModelState.collectAsStateWithLifecycle().value
    val installProgress = sequenceOf(voiceDownload, modelDownload, searchDownload)
        .filterIsInstance<TtsInstallState.Downloading>()
        .firstOrNull()
        ?.fraction
    val progress = when (state.operation) {
        MascotOperation.ANALYSIS -> analysisProgress?.fraction
        MascotOperation.AUDIOBOOK -> audiobookProgress?.fraction
        MascotOperation.MODEL_DOWNLOAD -> installProgress
        else -> null
    }?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
    val isBusy = state.status == MascotStatus.WORKING || state.status == MascotStatus.SLOW
    val taskLabel = when (state.operation) {
        MascotOperation.ANALYSIS -> R.string.mascot_task_analysis
        MascotOperation.AUDIOBOOK -> R.string.mascot_task_audiobook
        MascotOperation.MODEL_DOWNLOAD -> R.string.mascot_task_download
        MascotOperation.NARRATION -> R.string.mascot_task_narration
        MascotOperation.CHAT -> R.string.mascot_task_chat
        MascotOperation.HARDWARE_TEST -> R.string.mascot_task_hardware
        MascotOperation.IMPORT, MascotOperation.SCAN -> R.string.mascot_task_library
        null -> description
    }
    val taskProgressLabel = when (state.operation) {
        MascotOperation.ANALYSIS -> R.string.mascot_progress_analysis
        MascotOperation.AUDIOBOOK -> R.string.mascot_progress_audiobook
        MascotOperation.MODEL_DOWNLOAD -> R.string.mascot_progress_download
        else -> R.string.mascot_status_progress
    }
    // A running task's status pill is useful until it happens to sit above the
    // exact button somebody needs. A side-swipe tucks it back into the compact
    // companion; the next task expands it again, so it never feels "lost".
    var compactStatus by remember { mutableStateOf(false) }
    LaunchedEffect(state.operation) {
        if (state.operation != null) compactStatus = false
    }
    val showStatusPill = active && !compactStatus

    Box(
        modifier = modifier
            .animateContentSize()
            .then(
                if (showStatusPill) {
                    // Only the states that carry text need a surface to read
                    // against; clip = false so the bot may overflow the pill.
                    Modifier
                        .shadow(5.dp, MaterialTheme.shapes.extraLarge, clip = false)
                        .background(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f),
                            MaterialTheme.shapes.extraLarge
                        )
                } else {
                    // Idle is the bot alone over whatever is behind it: no
                    // pill, no clip. The box reserves the silhouette's real
                    // footprint — the library draws the bot 1.27x `size`, ears
                    // included — so nothing crops the ears.
                    Modifier.size(BOT_FOOTPRINT)
                }
            )
            .pointerInput(showStatusPill) {
                var dragged = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dragged = 0f },
                    onHorizontalDrag = { change, amount ->
                        dragged += amount
                        change.consume()
                    },
                    onDragEnd = {
                        if (abs(dragged) >= 32f) compactStatus = true
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier.padding(if (showStatusPill) 12.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // On a screen that published an action the bot IS that button, so
            // it announces the verb rather than its own status.
            CompanionBot(
                size = BOT_SIZE,
                state = shownState,
                // Every bot in the app wears the voice that is speaking, not
                // just the one inside the player.
                color = speakingColor,
                eyeColor = speakingColor?.let { eyeColorFor(it) },
                contentDescription = stringResource(action?.label ?: description),
                onClick = action?.onClick
            )
            if (showStatusPill) {
                Column(Modifier.widthIn(min = 118.dp, max = 220.dp)) {
                    Text(
                        text = when {
                            isBusy && progress != null -> stringResource(
                                taskProgressLabel,
                                (progress * 100).toInt()
                            )
                            isBusy -> stringResource(taskLabel)
                            else -> stringResource(description)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    if (isBusy) {
                        Spacer(Modifier.height(6.dp))
                        if (progress != null) {
                            LinearWavyProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth().height(5.dp),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.18f)
                            )
                        } else {
                            LinearWavyProgressIndicator(
                                modifier = Modifier.fillMaxWidth().height(5.dp),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.18f)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The bot's own size, and the box reserved around it.
 *
 * [animateContentSize] clips to whatever size it is animating — there is no
 * way to opt out of that in this Compose version — so this footprint has to
 * fit everything the bot ever paints outside [BOT_SIZE] itself: the library
 * draws the ball, cat ears included, at `size * 100/158` radius (~53.3dp for
 * a 42dp bot), and a shake reaction on top of that wobbles the whole thing by
 * up to 7dp of translation and 14° of rotation (see `ShakeDizzy.kt`). Sized
 * tight to just the ears, that wobble painted past this box's edge and the
 * clip cut it off flat. The margin below is for the wobble, not the ears.
 */
private val BOT_SIZE = 42.dp
private val BOT_FOOTPRINT = 74.dp
