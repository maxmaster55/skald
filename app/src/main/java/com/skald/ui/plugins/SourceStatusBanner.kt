/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.plugins

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.domain.plugin.SourceHealth
import com.skald.domain.plugin.SourceStatus
import com.skald.ui.common.components.common.StyledText
import kotlinx.coroutines.delay

/**
 * Tells the catalog screen why a plugin source is not loading, and offers the
 * fix right there when an update has one. After the fix it confirms once,
 * briefly, then leaves.
 */
@Composable
fun SourceStatusBanner(
    status: SourceStatus?,
    updating: Boolean,
    onUpdate: () -> Unit,
    onPickOther: () -> Unit,
    modifier: Modifier = Modifier
) {
    var fixedSeen by remember(status?.pluginId) { mutableStateOf(false) }
    LaunchedEffect(status?.justFixed) {
        if (status?.justFixed == true) {
            delay(4_000)
            fixedSeen = true
        }
    }
    val show = status != null && (status.health == SourceHealth.BROKEN || (status.justFixed && !fixedSeen))
    // Keep the last thing shown so the exit animation has content to fade.
    var last by remember { mutableStateOf(status) }
    if (show) last = status

    AnimatedVisibility(
        visible = show,
        modifier = modifier,
        enter = fadeIn(tween(220)) + expandVertically(tween(260), expandFrom = Alignment.Top),
        exit = fadeOut(tween(120)) + shrinkVertically(tween(180), shrinkTowards = Alignment.Top)
    ) {
        last?.let { BannerBody(it, updating, onUpdate, onPickOther) }
    }
}

@Composable
private fun BannerBody(
    status: SourceStatus,
    updating: Boolean,
    onUpdate: () -> Unit,
    onPickOther: () -> Unit
) {
    val fixed = status.health == SourceHealth.HEALTHY
    val fixable = status.fixedInVersion != null
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.large,
        color = when {
            fixed -> colors.primaryContainer
            fixable -> colors.tertiaryContainer
            else -> colors.errorContainer
        },
        contentColor = when {
            fixed -> colors.onPrimaryContainer
            fixable -> colors.onTertiaryContainer
            else -> colors.onErrorContainer
        }
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (fixed) Icons.Outlined.CheckCircle else Icons.Outlined.CloudOff,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                StyledText(
                    text = if (fixed) {
                        stringResource(R.string.source_banner_fixed, status.pluginName)
                    } else {
                        stringResource(R.string.source_banner_broken, status.pluginName)
                    },
                    style = MaterialTheme.typography.titleSmall
                )
                if (!fixed) {
                    StyledText(
                        text = if (fixable) {
                            stringResource(R.string.source_banner_fix_available, status.fixedInVersion.orEmpty())
                        } else {
                            stringResource(R.string.source_banner_no_fix)
                        },
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = LocalContentColor.current.copy(alpha = 0.8f)
                        )
                    )
                }
            }
            when {
                fixed -> Unit
                fixable -> FilledTonalButton(
                    onClick = onUpdate,
                    enabled = !updating,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    // Same footprint busy or idle: the label stays (invisible) under
                    // the spinner so the banner's text never reflows.
                    Box(contentAlignment = Alignment.Center) {
                        StyledText(
                            stringResource(R.string.source_banner_update),
                            modifier = Modifier.alpha(if (updating) 0f else 1f)
                        )
                        if (updating) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        }
                    }
                }
                else -> TextButton(onClick = onPickOther) {
                    StyledText(stringResource(R.string.source_banner_pick_other))
                }
            }
        }
    }
}
