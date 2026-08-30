/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.skald.ui.common.components.modal_bottom_sheet.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.util.lerp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.live.BotStage
import com.skald.ui.main.CompanionBot
import com.skald.R
import com.skald.data.tts.playback.CastMember
import com.skald.data.tts.playback.NarrationState
import com.skald.data.tts.playback.NarrationStatus
import com.skald.presentation.mascot.MascotPaletteEasing
import com.skald.presentation.mascot.SetMascotAction
import com.skald.presentation.mascot.eyeColorFor
import com.skald.presentation.mascot.mascotColor
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.common.components.listening.LivingBookmark
import com.skald.ui.theme.BookTitleStyle
import com.skald.ui.settings.general.components.currentMascotConfig
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsModel
import com.skald.domain.tts.narration.Speaker
import com.skald.domain.tts.narration.ToneAnalysisScope
import java.util.Locale
import kotlin.math.roundToLong
import kotlin.math.roundToInt
import androidx.compose.runtime.mutableFloatStateOf

/**
 * The full player.
 *
 * A second window onto the one playback session — nothing here owns audio, and
 * every control routes to the same controller the notification and the reader's
 * mini bar use. Laid out the way a listener expects an audiobook player to look:
 * cover, what is playing, where you are, and the transport.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerContent(
    state: NarrationState,
    cast: List<CastMember>,
    engineId: TtsEngineId,
    installedVoices: List<TtsModel>,
    toneEnabled: Boolean,
    toneScope: ToneAnalysisScope,
    toneBufferChapters: Int,
    onEngineChange: (TtsEngineId) -> Unit,
    onToneEnabledChange: (Boolean) -> Unit,
    onToneScopeChange: (ToneAnalysisScope) -> Unit,
    onToneBufferChaptersChange: (Int) -> Unit,
    onTogglePlayPause: () -> Unit,
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onSkipBackward: () -> Unit,
    onSkipForward: () -> Unit,
    onSeekToChapter: (Int) -> Unit,
    onSeek: (Long) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onAssignVoice: (String, Int) -> Unit,
    onStop: () -> Unit,
    onBack: () -> Unit
) {
    var showChapters by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showActionMenu by remember { mutableStateOf(false) }
    var showVoices by remember { mutableStateOf(false) }
    var showTone by remember { mutableStateOf(false) }

    // The floating companion was decoration on this screen until now (the
    // pushed-screen action sink was never wired up) — tapping it opens the
    // same quick actions ExtraActions already exposes as small icon buttons.
    SetMascotAction(R.string.mascot_action_player_menu) { showActionMenu = true }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.go_back_content_desc)
                        )
                    }
                },
                title = {},
                actions = {
                    IconButton(onClick = onStop) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.stop)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Artwork(state)

            Spacer(Modifier.height(28.dp))
            StyledText(
                text = state.bookTitle,
                style = BookTitleStyle.copy(
                    textAlign = TextAlign.Center
                ),
                modifier = Modifier.fillMaxWidth(),
                maxLines = 2
            )
            if (state.chapterTitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                StyledText(
                    text = state.chapterTitle,
                    style = MaterialTheme.typography.titleMedium.copy(
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .basicMarquee(),
                    maxLines = 1
                )
            }
            if (state.author.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                StyledText(
                    text = state.author,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 1
                )
            }

            if (state.status == NarrationStatus.ERROR) {
                Spacer(Modifier.height(20.dp))
                ErrorBanner(state.errorMessage)
            } else if (state.text.isNotBlank()) {
                Spacer(Modifier.height(20.dp))
                NowReading(state)
            }

            // Three zones, not one evenly-spaced stack: identity above,
            // then the transport deck (scrubber + controls) as one surface,
            // then the secondary knobs. The big gaps are what separate them;
            // inside a zone things sit tight so they read as belonging together.
            Spacer(Modifier.height(28.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Progress(state = state, onSeek = onSeek)
                    Spacer(Modifier.height(12.dp))
                    Transport(
                        state = state,
                        onTogglePlayPause = onTogglePlayPause,
                        onPreviousChapter = onPreviousChapter,
                        onNextChapter = onNextChapter,
                        onSkipBackward = onSkipBackward,
                        onSkipForward = onSkipForward
                    )
                }
            }

            Spacer(Modifier.height(28.dp))
            SpeedRow(state.speed, onSpeedChange)

            Spacer(Modifier.height(12.dp))
            ExtraActions(
                chapterCount = state.chapterCount,
                onOpenChapters = { showChapters = true },
                onOpenSleep = { showSleep = true },
                onOpenVoices = { showVoices = true },
                onOpenTone = { showTone = true }
            )

            if (cast.isNotEmpty()) {
                Spacer(Modifier.height(24.dp))
                CastRow(cast, onAssignVoice)
            }

            Spacer(Modifier.height(32.dp))
        }
    }

    if (showChapters) {
        ChapterPickerDialog(
            state = state,
            onPick = { index ->
                onSeekToChapter(index)
                showChapters = false
            },
            onDismiss = { showChapters = false }
        )
    }

    if (showSleep) {
        SleepTimerDialog(
            onPick = { minutes ->
                onSetSleepTimer(minutes)
                showSleep = false
            },
            onDismiss = { showSleep = false }
        )
    }

    if (showActionMenu) {
        PlayerActionMenuSheet(
            chapterCount = state.chapterCount,
            onDismiss = { showActionMenu = false },
            onOpenChapters = { showChapters = true },
            onOpenSleep = { showSleep = true },
            onOpenVoices = { showVoices = true }
        )
    }

    if (showVoices) {
        VoicePickerSheet(
            engineId = engineId,
            voices = installedVoices,
            onPick = { picked ->
                onEngineChange(picked)
                showVoices = false
            },
            onDismiss = { showVoices = false }
        )
    }
    if (showTone) {
        ToneAnalysisSheet(
            enabled = toneEnabled,
            scope = toneScope,
            bufferChapters = toneBufferChapters,
            onEnabledChange = onToneEnabledChange,
            onScopeChange = onToneScopeChange,
            onBufferChange = onToneBufferChaptersChange,
            onDismiss = { showTone = false }
        )
    }
}

/** What tapping the companion offers here: the same shortcuts as [ExtraActions], in one place. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToneAnalysisSheet(
    enabled: Boolean,
    scope: ToneAnalysisScope,
    bufferChapters: Int,
    onEnabledChange: (Boolean) -> Unit,
    onScopeChange: (ToneAnalysisScope) -> Unit,
    onBufferChange: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetGesturesEnabled = true) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    StyledText(stringResource(R.string.tone_analysis), style = MaterialTheme.typography.titleMedium)
                    StyledText(
                        stringResource(R.string.tone_analysis_desc),
                        style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                    )
                }
                androidx.compose.material3.Switch(checked = enabled, onCheckedChange = onEnabledChange)
            }
            if (enabled) {
                Spacer(Modifier.height(16.dp))
                listOf(
                    ToneAnalysisScope.CURRENT_CHAPTER to R.string.tone_scope_current,
                    ToneAnalysisScope.CHAPTER_BUFFER to R.string.tone_scope_buffer,
                    ToneAnalysisScope.WHOLE_BOOK to R.string.tone_scope_whole
                ).forEach { (choice, label) ->
                    FilterChip(
                        selected = scope == choice,
                        onClick = { onScopeChange(choice) },
                        label = { StyledText(stringResource(label)) },
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
                if (scope == ToneAnalysisScope.CHAPTER_BUFFER) {
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StyledText(
                            stringResource(R.string.tone_buffer_chapters_value, bufferChapters),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        IconButton(
                            onClick = { onBufferChange((bufferChapters - 1).coerceAtLeast(0)) },
                            enabled = bufferChapters > 0
                        ) { StyledText("−") }
                        IconButton(onClick = { onBufferChange(bufferChapters + 1) }) { StyledText("+") }
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerActionMenuSheet(
    chapterCount: Int,
    onDismiss: () -> Unit,
    onOpenChapters: () -> Unit,
    onOpenSleep: () -> Unit,
    onOpenVoices: () -> Unit
) {

    ModalBottomSheet(onDismissRequest = onDismiss, sheetGesturesEnabled = true) {
        if (chapterCount > 0) {
            PlayerActionMenuRow(
                icon = Icons.AutoMirrored.Outlined.MenuBook,
                label = stringResource(R.string.tts_chapter_picker),
                onClick = { onOpenChapters(); onDismiss() }
            )
        }
        PlayerActionMenuRow(
            icon = Icons.Outlined.RecordVoiceOver,
            label = stringResource(R.string.tts_voice_picker),
            onClick = { onOpenVoices(); onDismiss() }
        )
        PlayerActionMenuRow(
            icon = Icons.Outlined.Bedtime,
            label = stringResource(R.string.tts_sleep_timer),
            onClick = { onOpenSleep(); onDismiss() }
        )
    }
}

/**
 * The installed voices, with the active one ticked.
 *
 * Changes apply immediately and resume at the current sentence. The new model
 * may need a moment to load.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoicePickerSheet(
    engineId: TtsEngineId,
    voices: List<TtsModel>,
    onPick: (TtsEngineId) -> Unit,
    onDismiss: () -> Unit
) {

    ModalBottomSheet(onDismissRequest = onDismiss, sheetGesturesEnabled = true) {
        StyledText(
            text = stringResource(R.string.tts_voice_picker),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
        StyledText(
            text = stringResource(R.string.tts_voice_picker_note),
            style = MaterialTheme.typography.bodySmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
        )
        Spacer(Modifier.height(8.dp))
        voices.forEach { voice ->
            val selected = voice.engineId == engineId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { onPick(voice.engineId) }
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    StyledText(
                        text = voice.displayName,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface
                        )
                    )
                    StyledText(
                        text = voice.summary,
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        maxLines = 2
                    )
                }
                if (selected) {
                    Spacer(Modifier.width(12.dp))
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun PlayerActionMenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.width(16.dp))
        StyledText(text = label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun NowReading(state: NarrationState) {
    // The companion IS the narrator: it reads along while playing, dozes to
    // idle when paused, and wears each speaker's color as voices change.
    val playing = state.status == NarrationStatus.PLAYING
    val targetBody = (state.speaker ?: Speaker.Narrator).mascotColor()
    val body by animateColorAsState(
        targetValue = targetBody,
        animationSpec = tween(durationMillis = 550, easing = MascotPaletteEasing),
        label = "speakerBody"
    )
    DisposableEffect(Unit) {
        val stageClaim = BotStage.enter()
        onDispose { BotStage.exit(stageClaim) }
    }

    val eye by animateColorAsState(
        targetValue = eyeColorFor(targetBody),
        animationSpec = tween(durationMillis = 550, easing = MascotPaletteEasing),
        label = "speakerEye"
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompanionBot(
                size = 52.dp,
                color = body,
                eyeColor = eye,
                state = if (playing) BotState.Narrating else BotState.Idle,
                modifier = Modifier.padding(end = 12.dp)
            )
            Column {
                StyledText(
                    text = stringResource(R.string.tts_now_playing),
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
                Spacer(Modifier.height(6.dp))
                StyledText(
                    text = state.text,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3
                )
                state.speaker?.let { speaker ->
                    Spacer(Modifier.height(6.dp))
                    StyledText(
                        text = speakerLabel(speaker),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = MaterialTheme.colorScheme.primary
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/** Shown instead of [NowReading] when narration has stopped with an error. */
@Composable
private fun ErrorBanner(message: String?) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            StyledText(
                text = stringResource(R.string.tts_narration_error),
                style = MaterialTheme.typography.labelMedium.copy(
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            )
            if (!message.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                StyledText(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    maxLines = 3
                )
            }
        }
    }
}

@Composable
private fun ExtraActions(
    chapterCount: Int,
    onOpenChapters: () -> Unit,
    onOpenSleep: () -> Unit,
    onOpenVoices: () -> Unit,
    onOpenTone: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        if (chapterCount > 0) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(onClick = onOpenChapters) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                        contentDescription = stringResource(R.string.tts_chapter_picker)
                    )
                }
                StyledText(
                    text = stringResource(R.string.tts_chapter_picker),
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            IconButton(onClick = onOpenVoices) {
                Icon(
                    imageVector = Icons.Outlined.RecordVoiceOver,
                    contentDescription = stringResource(R.string.tts_voice_picker)
                )
            }
            StyledText(
                text = stringResource(R.string.tts_voice_picker),
                style = MaterialTheme.typography.labelSmall
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            IconButton(onClick = onOpenTone) {
                Icon(Icons.Outlined.RecordVoiceOver, contentDescription = stringResource(R.string.tone_analysis))
            }
            StyledText(stringResource(R.string.tone_analysis), style = MaterialTheme.typography.labelSmall)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            IconButton(onClick = onOpenSleep) {
                Icon(
                    imageVector = Icons.Outlined.Bedtime,
                    contentDescription = stringResource(R.string.tts_sleep_timer)
                )
            }
            StyledText(
                text = stringResource(R.string.tts_sleep_timer),
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
private fun ChapterPickerDialog(
    state: NarrationState,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                StyledText(stringResource(id = android.R.string.cancel))
            }
        },
        title = { StyledText(stringResource(id = R.string.tts_chapter_picker)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                state.chapterTitles.forEachIndexed { index, title ->
                    TextButton(
                        onClick = { onPick(index) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        StyledText(
                            text = title,
                            modifier = Modifier
                                .weight(1f)
                                .basicMarquee(),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = if (index == state.chapterIndex)
                                    MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface
                            ),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    )
}

@Composable
private fun SleepTimerDialog(onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                StyledText(stringResource(id = android.R.string.cancel))
            }
        },
        title = { StyledText(stringResource(id = R.string.tts_sleep_timer)) },
        text = {
            Column {
                listOf(0, 5, 15, 30, 45, 60).forEach { minutes ->
                    TextButton(
                        onClick = { onPick(minutes) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        StyledText(
                            text = if (minutes == 0) stringResource(id = R.string.off)
                            else "$minutes min",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    )
}

@Composable
private fun speakerLabel(speaker: com.skald.domain.tts.narration.Speaker): String = when (speaker) {
    is com.skald.domain.tts.narration.Speaker.Narrator -> "Narrator"
    is com.skald.domain.tts.narration.Speaker.UnknownSpeaker -> "Dialogue"
    is com.skald.domain.tts.narration.Speaker.Character -> speaker.name
}

@Composable
private fun Artwork(state: NarrationState) {
    Surface(
        modifier = Modifier
            .fillMaxWidth(0.78f)
            .aspectRatio(2f / 3f),
        shape = MaterialTheme.shapes.large,
        tonalElevation = 4.dp,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Box(Modifier.fillMaxSize()) {
            if (state.coverUri != null) {
                AsyncImage(
                    model = state.coverUri,
                    contentDescription = state.bookTitle,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                // A clean placeholder rather than an empty box: plenty of books have
                // no cover, and a blank rectangle reads as a loading failure.
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                    contentDescription = null,
                    modifier = Modifier.size(72.dp).align(Alignment.Center),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            LivingBookmark(
                progress = state.progress,
                modifier = Modifier.align(Alignment.CenterStart).height(180.dp)
            )
        }
    }
}

@Composable
private fun Progress(state: NarrationState, onSeek: (Long) -> Unit) {
    // While the user is dragging, the slider follows the finger rather than the
    // playhead — otherwise every position update would fight the gesture.
    var scrubbing by remember { mutableStateOf(false) }
    var scrubPosition by remember { mutableStateOf(0f) }

    val fraction = if (scrubbing) scrubPosition else state.progress

    Slider(
        value = fraction,
        onValueChange = {
            scrubbing = true
            scrubPosition = it
        },
        onValueChangeFinished = {
            scrubbing = false
            onSeek((scrubPosition * state.durationMs).roundToLong())
        },
        modifier = Modifier.fillMaxWidth()
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        StyledText(
            text = (fraction * state.durationMs).roundToLong().asClock(),
            style = MaterialTheme.typography.labelMedium.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
        StyledText(
            text = "-" + (state.durationMs - (fraction * state.durationMs).roundToLong())
                .coerceAtLeast(0).asClock(),
            style = MaterialTheme.typography.labelMedium.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Transport(
    state: NarrationState,
    onTogglePlayPause: () -> Unit,
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onSkipBackward: () -> Unit,
    onSkipForward: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onPreviousChapter, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = Icons.Filled.SkipPrevious,
                contentDescription = stringResource(R.string.tts_previous),
                modifier = Modifier.size(30.dp)
            )
        }

        IconButton(onClick = onSkipBackward, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = Icons.Filled.FastRewind,
                contentDescription = stringResource(R.string.tts_skip_backward),
                modifier = Modifier.size(26.dp)
            )
        }

        // The one primary action on the screen, so it is the one thing that
        // is filled, largest, and morphs: a circle at rest, easing toward a
        // squircle while playing on the theme's own expressive spring.
        val playingness by animateFloatAsState(
            targetValue = if (state.isPlaying) 1f else 0f,
            animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
            label = "playPauseMorph"
        )
        Surface(
            modifier = Modifier.size(84.dp),
            shape = RoundedCornerShape(percent = lerp(50, 34, playingness)),
            color = MaterialTheme.colorScheme.primary
        ) {
            IconButton(onClick = onTogglePlayPause) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Filled.Pause
                    else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(
                        if (state.isPlaying) R.string.tts_pause else R.string.tts_play
                    ),
                    modifier = Modifier.size(42.dp),
                    tint = MaterialTheme.colorScheme.onPrimary
                )
            }
        }

        IconButton(onClick = onSkipForward, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = Icons.Filled.FastForward,
                contentDescription = stringResource(R.string.tts_skip_forward),
                modifier = Modifier.size(26.dp)
            )
        }

        IconButton(onClick = onNextChapter, modifier = Modifier.size(48.dp)) {
            Icon(
                imageVector = Icons.Filled.SkipNext,
                contentDescription = stringResource(R.string.tts_next),
                modifier = Modifier.size(30.dp)
            )
        }
    }
}

/**
 * Speed as a continuous slider rather than a handful of chips: the useful
 * value is personal and sits between the presets as often as on them.
 *
 * Only the release commits, because every change re-synthesises the current
 * sentence — dragging across the range would otherwise fire a dozen restarts.
 */
@Composable
private fun SpeedRow(speed: Float, onSpeedChange: (Float) -> Unit) {
    // Local while dragging so the thumb tracks the finger, then re-syncs to
    // whatever the player reports once it settles.
    var dragging by remember { mutableStateOf(false) }
    var draft by remember(speed) { mutableFloatStateOf(speed) }
    val shown = if (dragging) draft else speed

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            StyledText(
                text = stringResource(R.string.tts_speed),
                style = MaterialTheme.typography.labelLarge
            )
            StyledText(
                text = "${trimZero(shown)}x",
                style = MaterialTheme.typography.labelLarge.copy(
                    color = MaterialTheme.colorScheme.primary
                )
            )
        }
        Slider(
            value = shown.coerceIn(SPEED_MIN, SPEED_MAX),
            onValueChange = {
                dragging = true
                // Quarter steps: finer than the old chips, still snappable.
                draft = (it * 20f).roundToInt() / 20f
            },
            onValueChangeFinished = {
                dragging = false
                onSpeedChange(draft)
            },
            valueRange = SPEED_MIN..SPEED_MAX,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun CastRow(cast: List<CastMember>, onAssignVoice: (String, Int) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        StyledText(
            text = stringResource(R.string.tts_cast),
            style = MaterialTheme.typography.labelLarge
        )
        Spacer(Modifier.height(8.dp))
        cast.take(CAST_PREVIEW).forEach { member ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                StyledText(text = member.name, style = MaterialTheme.typography.bodyMedium)
                StyledText(
                    text = member.displayVoiceName,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

/** mm:ss, or h:mm:ss once a book runs past an hour — which they all do. */
private fun Long.asClock(): String {
    val totalSeconds = (this / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

private fun trimZero(value: Float): String =
    if (value == value.toInt().toFloat()) value.toInt().toString()
    else value.toString()

private const val SPEED_MIN = 0.5f
private const val SPEED_MAX = 3f
private const val CAST_PREVIEW = 6
