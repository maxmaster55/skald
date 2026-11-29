/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.design.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.design.DownloadProgressBar
import com.skald.ui.design.EmptyState
import com.skald.ui.design.ErrorState
import com.skald.ui.theme.SkaldTokens

/**
 * Extra Folio pieces for secondary screens. Lead can lift these into
 * [com.skald.ui.design]. Do not fork the theme from here.
 */

@Composable
fun SettingsNavRow(
    title: String,
    description: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    leading: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = SkaldTokens.space6, vertical = SkaldTokens.space4),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SkaldTokens.space4),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            StyledText(title, style = MaterialTheme.typography.titleMedium)
            if (!description.isNullOrBlank()) {
                StyledText(
                    description,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        }
    }
}

@Composable
fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = SkaldTokens.space6, vertical = SkaldTokens.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            StyledText(title, style = MaterialTheme.typography.titleMedium)
            if (!description.isNullOrBlank()) {
                StyledText(
                    description,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun CatalogCoverCard(
    title: String,
    author: String?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    cover: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(SkaldTokens.coverRadius))
            .clickable(onClick = onClick)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(SkaldTokens.coverRadius))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) { cover() }
        Spacer(Modifier.height(SkaldTokens.space2))
        StyledText(
            title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
        )
        if (!author.isNullOrBlank()) {
            StyledText(
                author,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 1,
            )
        }
    }
}

@Composable
fun DownloadRow(
    title: String,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    status: String? = null,
    error: String? = null,
    onCancel: (() -> Unit)? = null,
    onRetry: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = SkaldTokens.space4, vertical = SkaldTokens.space3)
    ) {
        StyledText(title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        status?.let {
            StyledText(
                it,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
        Spacer(Modifier.height(SkaldTokens.space2))
        if (error != null) {
            ErrorState(message = error, onRetry = onRetry ?: {})
        } else {
            DownloadProgressBar(progress = progress)
        }
        if (onCancel != null) {
            TextButton(onClick = onCancel) {
                StyledText("Cancel", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
fun PluginCard(
    name: String,
    version: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    kind: String? = null,
    statusTint: Color? = null,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            Modifier.padding(SkaldTokens.space4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SourceStatusDot(color = statusTint ?: MaterialTheme.colorScheme.outline)
            Spacer(Modifier.width(SkaldTokens.space3))
            Column(Modifier.weight(1f)) {
                StyledText(name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                StyledText(
                    listOfNotNull(kind, version).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
            Switch(checked = enabled, onCheckedChange = onToggle)
        }
    }
}

@Composable
fun PermissionChip(label: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(SkaldTokens.controlRadius),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        StyledText(
            label,
            modifier = Modifier.padding(horizontal = SkaldTokens.space3, vertical = SkaldTokens.space1),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
fun SourceStatusDot(color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(10.dp)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
fun SourceStatusBanner(message: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = color.copy(alpha = 0.16f),
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            Modifier.padding(horizontal = SkaldTokens.space4, vertical = SkaldTokens.space2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SourceStatusDot(color)
            Spacer(Modifier.width(SkaldTokens.space2))
            StyledText(message, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun RecapCard(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    daysAway: String? = null,
    onContinue: () -> Unit,
    onCharacters: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 2.dp,
    ) {
        Column(Modifier.padding(SkaldTokens.space5)) {
            StyledText(title, style = MaterialTheme.typography.titleLarge)
            daysAway?.let {
                StyledText(
                    it,
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
            Spacer(Modifier.height(SkaldTokens.space3))
            if (loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                StyledText(body, style = MaterialTheme.typography.bodyLarge)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(SkaldTokens.space2)) {
                TextButton(onClick = onContinue) {
                    StyledText("Continue", style = MaterialTheme.typography.labelLarge)
                }
                if (onCharacters != null) {
                    TextButton(onClick = onCharacters) {
                        StyledText("Characters", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
fun CharacterTrackerCard(
    names: List<String>,
    modifier: Modifier = Modifier,
    emptyMessage: String = "No characters yet",
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(SkaldTokens.space4)) {
            StyledText("Characters", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(SkaldTokens.space2))
            if (names.isEmpty()) {
                EmptyState(message = emptyMessage)
            } else {
                names.forEach { name ->
                    StyledText(
                        name,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
fun ReadingStatsCard(
    lines: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(SkaldTokens.space4)) {
            StyledText("Reading", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(SkaldTokens.space3))
            lines.forEach { (label, value) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    StyledText(
                        label,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                    StyledText(value, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}
