/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.common.components.listening

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.data.tts.playback.NarrationState
import com.skald.data.tts.playback.NarrationStatus
import com.skald.ui.common.components.common.AsyncCoverImage
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.theme.SkaldSpacing

/** Persistent compact player shown above primary navigation. */
@Composable
fun NowListeningDock(
    state: NarrationState,
    onOpenPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!state.isActive && state.status != NarrationStatus.ERROR) return

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = SkaldSpacing.medium, vertical = SkaldSpacing.small)
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onOpenPlayer),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp
    ) {
        Row(
            modifier = Modifier.padding(SkaldSpacing.small),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(width = 46.dp, height = 58.dp)) {
                state.coverUri?.let {
                    AsyncCoverImage(
                        uri = it,
                        modifier = Modifier
                            .matchParentSize()
                            .clip(MaterialTheme.shapes.small)
                    )
                }
                LivingBookmark(
                    progress = state.progress,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .height(46.dp)
                )
            }

            Spacer(Modifier.width(SkaldSpacing.medium))
            Column(Modifier.weight(1f)) {
                StyledText(
                    text = state.bookTitle.ifBlank { stringResource(R.string.tts_now_playing) },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1
                )
                StyledText(
                    text = state.chapterTitle.ifBlank {
                        when (state.status) {
                            NarrationStatus.PREPARING -> stringResource(R.string.tts_voices_loading)
                            NarrationStatus.ERROR -> state.errorMessage ?: stringResource(R.string.tts_narration_error)
                            else -> stringResource(R.string.tts_playing)
                        }
                    },
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    maxLines = 1
                )
            }

            FilledIconButton(onClick = onTogglePlayPause) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = stringResource(
                        if (state.isPlaying) R.string.tts_pause else R.string.tts_play
                    )
                )
            }
        }
    }
}
