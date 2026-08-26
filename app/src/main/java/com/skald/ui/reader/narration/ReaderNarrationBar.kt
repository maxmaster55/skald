/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.reader.narration

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.R
import com.skald.data.tts.playback.NarrationStatus
import com.skald.domain.model.library.Book
import com.skald.domain.model.reader.ReaderText
import com.skald.domain.tts.narration.Gender
import com.skald.domain.tts.narration.Speaker
import androidx.compose.foundation.clickable
import com.skald.presentation.player.PlayerScreen
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.navigator.LocalNavigator

/**
 * The in-reader mini player.
 *
 * Idle, it is a single "Listen" affordance. Playing, it becomes a compact
 * transport — the current sentence, who is speaking it, and the controls — plus
 * entries into the sleep timer and the cast list. It keeps every narration
 * control in one place so the rest of the reader is untouched.
 */
@Composable
fun ReaderNarrationBar(
    book: Book,
    text: List<ReaderText>,
    /**
     * Block the reader is currently showing, resolved by the scaffold for the
     * active reading mode. Read from the outer LazyListState before, which is
     * never scrolled in PAGINATED mode — so "Listen" always restarted the book
     * from block 0 there instead of reading from the open page.
     *
     * A lambda so the position is sampled on tap: taking it as a value made
     * every caller of this bar recompose on each scroll boundary.
     */
    startBlockIndex: () -> Int,
    modifier: Modifier = Modifier,
    model: NarrationBarModel = hiltViewModel()
) {
    val navigator = LocalNavigator.current
    val state by model.state.collectAsStateWithLifecycle()
    val cast by model.cast.collectAsStateWithLifecycle()

    var showCast by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            when (state.status) {
                NarrationStatus.IDLE, NarrationStatus.ENDED -> {
                    TextButton(
                        onClick = {
                            val start = startBlockIndex()
                                .coerceIn(0, (text.size - 1).coerceAtLeast(0))
                            model.listen(book, text, start)
                        }
                    ) {
                        Icon(Icons.Outlined.RecordVoiceOver, contentDescription = null)
                        StyledText(
                            text = "  " + stringResource(id = R.string.tts_listen),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                NarrationStatus.ERROR -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StyledText(
                            text = state.errorMessage
                                ?: stringResource(id = R.string.tts_narration_error),
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 8.dp),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.error
                            ),
                            maxLines = 2
                        )
                        IconButton(onClick = { model.stop() }) {
                            Icon(
                                Icons.Outlined.Close,
                                contentDescription = stringResource(id = R.string.stop)
                            )
                        }
                    }
                }

                else -> {
                    val playing = state.status == NarrationStatus.PLAYING
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Tapping what is playing opens the full player, the way
                        // every other media app on the device behaves.
                        Column(
                            Modifier
                                .weight(1f)
                                .clickable { navigator.push(PlayerScreen) }
                                .padding(start = 8.dp)
                        ) {
                            StyledText(
                                text = state.text.ifBlank {
                                    stringResource(id = R.string.tts_playing)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .basicMarquee(),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1
                            )
                            state.speaker?.let { speaker ->
                                StyledText(
                                    text = speakerLabel(speaker),
                                    style = MaterialTheme.typography.labelSmall
                                        .copy(color = MaterialTheme.colorScheme.primary),
                                    maxLines = 1
                                )
                            }
                        }

                        IconButton(onClick = { model.previous() }) {
                            Icon(Icons.Filled.SkipPrevious, contentDescription =
                                stringResource(id = R.string.tts_previous))
                        }
                        IconButton(onClick = { model.togglePlayPause() }) {
                            Icon(
                                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = stringResource(
                                    if (playing) R.string.tts_pause else R.string.tts_play
                                )
                            )
                        }
                        IconButton(onClick = { model.next() }) {
                            Icon(Icons.Filled.SkipNext, contentDescription =
                                stringResource(id = R.string.tts_next))
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (cast.isNotEmpty()) {
                            IconButton(onClick = { showCast = true }) {
                                Icon(Icons.Outlined.Groups, contentDescription =
                                    stringResource(id = R.string.tts_cast))
                            }
                        }
                        IconButton(onClick = { showSleep = true }) {
                            Icon(Icons.Outlined.Bedtime, contentDescription =
                                stringResource(id = R.string.tts_sleep_timer))
                        }
                        IconButton(onClick = { model.stop() }) {
                            Icon(
                                Icons.Outlined.Close,
                                contentDescription = stringResource(id = R.string.stop)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCast) {
        CastDialog(
            cast = cast,
            onDismiss = { showCast = false }
        )
    }

    if (showSleep) {
        SleepTimerDialog(
            onPick = { minutes ->
                model.setSleepTimer(minutes)
                showSleep = false
            },
            onDismiss = { showSleep = false }
        )
    }
}

@Composable
private fun CastDialog(
    cast: List<com.skald.data.tts.playback.CastMember>,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) {
                StyledText(stringResource(id = android.R.string.ok))
            }
        },
        title = { StyledText(stringResource(id = R.string.tts_cast)) },
        text = {
            Column {
                if (cast.isEmpty()) {
                    StyledText(stringResource(id = R.string.tts_no_cast))
                }
                cast.forEach { member ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StyledText(
                            text = member.name,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        StyledText(
                            text = "${genderMark(member.gender)} ${member.displayVoiceName}",
                            style = MaterialTheme.typography.bodySmall
                                .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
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

private fun speakerLabel(speaker: Speaker): String = when (speaker) {
    is Speaker.Narrator -> "Narrator"
    is Speaker.UnknownSpeaker -> "Dialogue"
    is Speaker.Character -> speaker.name
}

private fun genderMark(gender: Gender): String = when (gender) {
    Gender.MALE -> "♂"
    Gender.FEMALE -> "♀"
    Gender.UNKNOWN -> "•"
}
