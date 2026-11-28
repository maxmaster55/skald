/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.plugins

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.domain.plugin.PluginKind
import com.skald.domain.plugin.PluginPermission
import com.skald.domain.plugin.SourceHealth
import com.skald.domain.plugin.SourceStatus
import com.skald.ui.common.components.common.StyledText

fun PluginKind.icon(): ImageVector = when (this) {
    PluginKind.SOURCE -> Icons.Outlined.Public
    PluginKind.TEXT_FILTER -> Icons.Outlined.FilterAlt
    PluginKind.WIDGET -> Icons.Outlined.Widgets
}

/** A plugin's face: its kind's icon on a tonal tile, the same in every list. */
@Composable
fun PluginKindTile(kind: PluginKind, enabled: Boolean = true, size: Dp = 44.dp) {
    // Same circle as the Settings rows' icons, so plugins read as settings.
    Surface(
        shape = CircleShape,
        color = if (enabled) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        contentColor = if (enabled) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = Modifier.size(size)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(kind.icon(), contentDescription = null, modifier = Modifier.size(24.dp))
        }
    }
}

/** What a plugin may do, one row per permission, in plain words. */
@Composable
fun PermissionList(permissions: List<PluginPermission>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (permissions.isEmpty()) {
            PermissionRow(Icons.Outlined.Widgets, stringResource(R.string.plugins_no_permissions))
        }
        permissions.forEach { permission ->
            when (permission) {
                is PluginPermission.Network -> PermissionRow(
                    Icons.Outlined.Language,
                    stringResource(R.string.plugins_perm_network, permission.hosts.joinToString(", "))
                )
                PluginPermission.BookText -> PermissionRow(
                    Icons.Outlined.AutoStories, stringResource(R.string.plugins_perm_book_text)
                )
                PluginPermission.ReadingActivity -> PermissionRow(
                    Icons.Outlined.Timer, stringResource(R.string.plugins_perm_reading)
                )
                PluginPermission.Storage -> PermissionRow(
                    Icons.Outlined.SdStorage, stringResource(R.string.plugins_perm_storage)
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(16.dp))
        StyledText(text = text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Colour and words for a source's health, shared by every place that shows it. */
data class StatusLook(val text: String, val color: Color)

@Composable
fun SourceStatus.look(): StatusLook = when {
    justFixed -> StatusLook(
        stringResource(R.string.plugins_status_fixed), MaterialTheme.colorScheme.primary
    )
    health == SourceHealth.BROKEN && fixedInVersion != null -> StatusLook(
        stringResource(R.string.plugins_status_fix_available, fixedInVersion),
        MaterialTheme.colorScheme.tertiary
    )
    health == SourceHealth.BROKEN -> StatusLook(
        stringResource(R.string.plugins_status_broken), MaterialTheme.colorScheme.error
    )
    else -> StatusLook(
        stringResource(R.string.plugins_status_working), MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** A dot and a word: the catalog's signature status mark. */
@Composable
fun StatusMark(look: StatusLook, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(6.dp)
                .background(look.color, CircleShape)
        )
        Spacer(Modifier.width(6.dp))
        StyledText(
            text = look.text,
            style = MaterialTheme.typography.labelMedium.copy(color = look.color),
            maxLines = 1
        )
    }
}

@Composable
fun SourceStatusMark(status: SourceStatus, modifier: Modifier = Modifier) {
    StatusMark(status.look(), modifier.padding(top = 2.dp))
}
