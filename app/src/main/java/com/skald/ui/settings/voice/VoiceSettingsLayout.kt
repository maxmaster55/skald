/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.voice

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.domain.tts.TtsEngineId
import com.skald.ui.common.components.common.LazyColumnWithScrollbar
import com.skald.ui.common.components.common.StyledText

/**
 * Narration settings: which model, which voice, how fast, and when to stop.
 *
 * Models are listed with their real cost — download size and whether they can
 * actually keep ahead of playback — because that trade-off is the whole
 * decision, and hiding it behind a name would leave people picking the
 * best-sounding option and wondering why audio stalls.
 */
@Composable
fun VoiceSettingsLayout(
    listState: LazyListState,
    paddingValues: PaddingValues,
    state: VoiceSettingsState,
    onSelectVoice: (Int) -> Unit,
    onOpenVoicePicker: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onSleepTimerChange: (Int) -> Unit,
    onSkipIntervalChange: (Int) -> Unit,
    onToneBufferChaptersChange: (Int) -> Unit,
    onCharacterVoicesChange: (Boolean) -> Unit,
    onImportPocketVoice: () -> Unit,
    /** Character voices need on-device rendering — irrelevant while a remote server converts. */
    serverModeEnabled: Boolean = false
) {
    LazyColumnWithScrollbar(
        Modifier
            .fillMaxSize()
            .padding(top = paddingValues.calculateTopPadding()),
        state = listState,
        contentPadding = PaddingValues(vertical = 16.dp)
    ) {
        if (state.voices.size > 1 || state.loadingVoices) {
            item {
                SectionHeader(stringResource(id = R.string.tts_voice))

                // One row, not one row per speaker. Piper ships 904 of them, and
                // listing them here buried every setting below this point under a
                // wall the user had to scroll past to reach speed or the sleep
                // timer. The sheet behind this row does the choosing.
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !state.loadingVoices) { onOpenVoicePicker() }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        StyledText(
                            text = state.voices
                                .firstOrNull { it.id == state.selectedVoiceId }
                                ?.displayName
                                ?: stringResource(id = R.string.tts_voice_default),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1
                        )
                        StyledText(
                            text = if (state.loadingVoices) {
                                stringResource(id = R.string.tts_voices_loading)
                            } else {
                                stringResource(
                                    id = R.string.tts_voices_available,
                                    state.voices.size
                                )
                            },
                            style = MaterialTheme.typography.bodySmall
                                .copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                            maxLines = 1
                        )
                    }

                    if (state.loadingVoices) {
                        CircularProgressIndicator(Modifier.size(20.dp))
                    } else {
                        TextButton(onClick = onOpenVoicePicker) {
                            StyledText(stringResource(id = R.string.tts_change_voice))
                        }
                    }
                }
            }
        }

        if (state.models.firstOrNull { it.selected }?.model?.engineId == TtsEngineId.POCKET) {
            item {
                SectionHeader("Your cloned voices")
                Column(Modifier.padding(horizontal = 20.dp)) {
                    StyledText(
                        "Add a clear 1–15 second WAV clip. Pocket TTS copies the speaker’s voice; it does not upload the file.",
                        style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                    )
                    Button(onClick = onImportPocketVoice, modifier = Modifier.padding(top = 8.dp)) {
                        StyledText("Add voice sample")
                    }
                    state.pocketImportError?.let { error ->
                        StyledText(
                            error,
                            modifier = Modifier.padding(top = 8.dp),
                            style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.error)
                        )
                    }
                }
            }
        }

        item {
            SectionHeader(stringResource(id = R.string.tts_speed))
            Column(Modifier.padding(horizontal = 20.dp)) {
                StyledText(
                    text = "%.2fx".format(state.speed),
                    style = MaterialTheme.typography.bodyMedium
                        .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                )
                Slider(
                    value = state.speed,
                    onValueChange = onSpeedChange,
                    valueRange = 0.5f..3.0f,
                    // Quarter-step increments: finer than that is fiddly on a
                    // touch target and nobody can hear the difference.
                    steps = 9
                )
            }
        }

        // Only the system engine can actually shift pitch (it wraps Android's
        // own TextToSpeech, which supports it natively); the neural engines
        // render a fixed voice timbre per model, so the slider would silently
        // do nothing there and is hidden instead of lying about it.
        if (state.models.firstOrNull { it.selected }?.model?.engineId == TtsEngineId.SYSTEM) {
            item {
                SectionHeader(stringResource(id = R.string.tts_pitch))
                Column(Modifier.padding(horizontal = 20.dp)) {
                    StyledText(
                        text = "%.2fx".format(state.pitch),
                        style = MaterialTheme.typography.bodyMedium
                            .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                    )
                    Slider(
                        value = state.pitch,
                        onValueChange = onPitchChange,
                        valueRange = 0.5f..2.0f,
                        steps = 5
                    )
                }
            }
        }

        item {
            SectionHeader(stringResource(id = R.string.tts_character_voices))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !serverModeEnabled) {
                        onCharacterVoicesChange(!state.characterVoices)
                    }
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    StyledText(
                        text = stringResource(id = R.string.tts_character_voices),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    StyledText(
                        text = if (serverModeEnabled) {
                            stringResource(id = R.string.conversion_server_character_voices_disabled)
                        } else {
                            stringResource(id = R.string.tts_character_voices_desc)
                        },
                        style = MaterialTheme.typography.bodySmall
                            .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                    )
                }
                androidx.compose.material3.Switch(
                    checked = state.characterVoices && !serverModeEnabled,
                    enabled = !serverModeEnabled,
                    onCheckedChange = onCharacterVoicesChange
                )
            }
        }

        // The deep character scan and its model live in AI settings now: they
        // are model-management concerns shared with search and image discovery,
        // not narration ones, and they made this screen the odd home for them.
        // The NNAPI/compute switch moved to the Advanced tab for the same reason.

        item {
            SectionHeader(stringResource(id = R.string.tts_sleep_timer))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SLEEP_TIMER_OPTIONS.forEach { minutes ->
                    FilterChip(
                        selected = state.sleepTimerMinutes == minutes,
                        onClick = { onSleepTimerChange(minutes) },
                        label = {
                            StyledText(
                                if (minutes == 0) stringResource(id = R.string.off)
                                else "${minutes}m"
                            )
                        }
                    )
                }
            }
        }

        item {
            SectionHeader(stringResource(id = R.string.skip_interval_option))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SKIP_INTERVAL_OPTIONS.forEach { seconds ->
                    FilterChip(
                        selected = state.skipIntervalSeconds == seconds,
                        onClick = { onSkipIntervalChange(seconds) },
                        label = {
                            StyledText("${seconds}s")
                        }
                    )
                }
            }
        }

        item {
            SectionHeader(stringResource(id = R.string.tone_buffer_chapters))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { onToneBufferChaptersChange((state.toneBufferChapters - 1).coerceAtLeast(0)) },
                    enabled = state.toneBufferChapters > 0
                ) { StyledText("−") }
                StyledText(
                    stringResource(R.string.tone_buffer_chapters_value, state.toneBufferChapters),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium
                )
                TextButton(onClick = { onToneBufferChaptersChange(state.toneBufferChapters + 1) }) {
                    StyledText("+")
                }
            }
        }

    }
}


@Composable
private fun SectionHeader(text: String) {
    StyledText(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
        style = MaterialTheme.typography.titleSmall
            .copy(color = MaterialTheme.colorScheme.primary)
    )
}

private val SLEEP_TIMER_OPTIONS = listOf(0, 15, 30, 45, 60)
private val SKIP_INTERVAL_OPTIONS = listOf(5, 10, 15, 30, 60)
