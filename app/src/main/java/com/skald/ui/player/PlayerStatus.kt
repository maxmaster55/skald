/*
 * Skald — the player's status zone: the one card under the title that says what
 * narration is doing right now (warming up, between chapters, reading, or why
 * it switched voices).
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsModel
import com.skald.presentation.player.PlayerUiState
import com.skald.ui.common.components.orb.ThinkingOrb
import com.skald.ui.common.components.pill.PillSize
import com.skald.ui.common.components.pill.PillTone
import com.skald.ui.common.components.pill.SkaldPill
import com.skald.ui.theme.LiterataFamily

/** Short voice name for chips and notices: "Kokoro", "System voice". */
@Composable
internal fun voiceLabel(id: TtsEngineId, installed: List<TtsModel>): String =
    if (id == TtsEngineId.SYSTEM) {
        stringResource(R.string.player_system_voice)
    } else {
        installed.firstOrNull { it.engineId == id }?.displayName?.substringBefore(" (")
            ?: id.name.lowercase().replaceFirstChar { it.uppercase() }
    }

/** "Listening · Ch. 412", "Paused · Ch. 412", "Up next · Ch. 413". */
@Composable
internal fun playerHeader(phase: PlayerUiState): String {
    val chapter = phase.narration.chapterIndex + 1
    if (chapter <= 0) return ""
    return when (phase) {
        is PlayerUiState.Paused -> stringResource(R.string.player_header_paused, chapter)
        is PlayerUiState.Buffering -> stringResource(R.string.player_header_up_next, chapter)
        else -> stringResource(R.string.player_header_listening, chapter)
    }
}

@Composable
internal fun PlayerStatusZone(
    phase: PlayerUiState,
    voice: String,
    failedVoice: String?,
    onRetryVoice: () -> Unit
) {
    val narration = phase.narration
    AnimatedContent(
        targetState = phase::class,
        transitionSpec = { fadeIn(spring(stiffness = 700f)) togetherWith fadeOut(spring(stiffness = 700f)) },
        label = "playerStatus"
    ) { kind ->
        when (kind) {
            PlayerUiState.Preparing::class -> OrbCard(
                title = stringResource(R.string.player_preparing_voice, voice),
                subtitle = stringResource(R.string.player_preparing_voice_sub)
            )
            PlayerUiState.Buffering::class -> OrbCard(
                title = stringResource(R.string.player_buffering_title, narration.chapterIndex + 1),
                subtitle = if (narration.chapterIndex > 0) {
                    stringResource(R.string.player_buffering_sub, narration.chapterIndex)
                } else {
                    stringResource(R.string.player_preparing_voice_sub)
                }
            )
            PlayerUiState.VoiceFallback::class -> Column {
                Notice(
                    title = stringResource(R.string.player_voice_stopped, failedVoice.orEmpty()),
                    body = stringResource(R.string.player_voice_switched, voice),
                    detail = narration.fallback?.detail,
                    action = {
                        SkaldPill(
                            text = stringResource(R.string.player_retry_voice, failedVoice.orEmpty()),
                            onClick = onRetryVoice,
                            tone = PillTone.Filled,
                            size = PillSize.Compact
                        )
                    }
                )
                if (narration.text.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    ReadingCard(narration.text)
                }
            }
            PlayerUiState.Error::class -> Notice(
                title = stringResource(R.string.tts_narration_error),
                body = stringResource(R.string.player_error_body),
                detail = narration.errorMessage,
                action = null
            )
            else -> if (narration.text.isNotBlank()) ReadingCard(narration.text)
        }
    }
}

/** The sentence being read, in the reading face on the soft peach tint. */
@Composable
private fun ReadingCard(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = LiterataFamily),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 4
        )
    }
}

@Composable
private fun OrbCard(title: String, subtitle: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ThinkingOrb(size = 48.dp)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * A calm notice: what happened in plain words, then the raw engine text folded
 * away behind "Details" for anyone who wants to report it.
 */
@Composable
private fun Notice(
    title: String,
    body: String,
    detail: String?,
    action: (@Composable () -> Unit)?
) {
    var showDetail by rememberSaveable { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.height(4.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            if (action != null || !detail.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    action?.invoke()
                    if (!detail.isNullOrBlank()) {
                        SkaldPill(
                            text = stringResource(if (showDetail) R.string.player_hide_details else R.string.player_details),
                            onClick = { showDetail = !showDetail },
                            tone = PillTone.Outline,
                            size = PillSize.Compact
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = showDetail && !detail.isNullOrBlank(),
                enter = fadeIn(spring(stiffness = 700f)) + expandVertically(spring(stiffness = 700f)),
                exit = fadeOut(spring(stiffness = 700f)) + shrinkVertically(spring(stiffness = 700f))
            ) {
                Text(
                    text = detail.orEmpty(),
                    modifier = Modifier.padding(top = 10.dp),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
            }
        }
    }
}
