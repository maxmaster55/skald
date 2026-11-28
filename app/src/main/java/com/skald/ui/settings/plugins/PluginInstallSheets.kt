/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.plugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.domain.plugin.PluginInfo
import com.skald.domain.plugin.PluginKind
import com.skald.domain.plugin.PluginManifest
import com.skald.presentation.plugins.InstallFlow
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.plugins.PermissionList
import com.skald.ui.plugins.PluginKindTile

@Composable
fun PluginInstallFlow(
    flow: InstallFlow,
    onUrlChange: (String) -> Unit,
    onFetch: () -> Unit,
    onConfirm: () -> Unit,
    onClose: () -> Unit
) {
    when (flow) {
        InstallFlow.Closed -> Unit
        is InstallFlow.EnterUrl -> InstallUrlDialog(flow, onUrlChange, onFetch, onClose)
        is InstallFlow.Review -> PermissionReviewSheet(flow, onConfirm, onClose)
    }
}

@Composable
private fun InstallUrlDialog(
    flow: InstallFlow.EnterUrl,
    onUrlChange: (String) -> Unit,
    onFetch: () -> Unit,
    onClose: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { StyledText(stringResource(R.string.plugins_install_url)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                StyledText(
                    text = stringResource(R.string.plugins_install_url_desc),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
                OutlinedTextField(
                    value = flow.url,
                    onValueChange = onUrlChange,
                    singleLine = true,
                    enabled = !flow.loading,
                    isError = flow.error != null,
                    placeholder = { StyledText(stringResource(R.string.plugins_install_url_hint)) },
                    // The error has its slot reserved below, so the dialog never jumps.
                    supportingText = { StyledText(flow.error.orEmpty()) },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(onGo = { onFetch() }),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = onFetch, enabled = flow.url.isNotBlank() && !flow.loading) {
                if (flow.loading) {
                    CircularProgressIndicator(
                        Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                }
                StyledText(stringResource(R.string.plugins_install_next))
            }
        },
        dismissButton = {
            TextButton(onClick = onClose) { StyledText(stringResource(android.R.string.cancel)) }
        }
    )
}

/** The permission sheet: what the plugin is, who signed it, what it may touch. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PermissionReviewSheet(
    flow: InstallFlow.Review,
    onConfirm: () -> Unit,
    onClose: () -> Unit
) {
    val manifest = flow.manifest
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            PluginHeader(
                name = manifest.name,
                kind = manifest.kind,
                version = manifest.version,
                author = manifest.author
            )
            Spacer(Modifier.height(12.dp))
            StyledText(text = manifest.description, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(16.dp))
            TrustLine(manifest)
            Spacer(Modifier.height(20.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(20.dp))
            StyledText(
                text = stringResource(R.string.plugins_can_access),
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(Modifier.height(12.dp))
            PermissionList(manifest.permissions)
            Spacer(Modifier.height(16.dp))
            StyledText(
                text = stringResource(R.string.plugins_sandbox_note),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
            Spacer(Modifier.height(24.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
            ) {
                TextButton(onClick = onClose, enabled = !flow.installing) {
                    StyledText(stringResource(android.R.string.cancel))
                }
                Button(onClick = onConfirm, enabled = !flow.installing) {
                    if (flow.installing) {
                        CircularProgressIndicator(
                            Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        StyledText(stringResource(R.string.plugins_installing))
                    } else {
                        StyledText(stringResource(R.string.plugins_install_named, manifest.name))
                    }
                }
            }
        }
    }
}

@Composable
private fun TrustLine(manifest: PluginManifest) {
    val color = if (manifest.verified) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.tertiary
    }
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            if (manifest.verified) Icons.Outlined.VerifiedUser else Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        StyledText(
            text = stringResource(
                if (manifest.verified) R.string.plugins_verified else R.string.plugins_unverified
            ),
            style = MaterialTheme.typography.bodyMedium.copy(color = color)
        )
    }
}

@Composable
private fun PluginHeader(name: String, kind: PluginKind, version: String, author: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        PluginKindTile(kind = kind, size = 48.dp)
        Spacer(Modifier.width(16.dp))
        Column {
            StyledText(text = name, style = MaterialTheme.typography.titleLarge)
            StyledText(
                text = stringResource(R.string.plugins_version_author, version, author),
                style = MaterialTheme.typography.labelMedium.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginDetailsSheet(plugin: PluginInfo, onDismiss: () -> Unit, onUninstall: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            PluginHeader(plugin.name, plugin.kind, plugin.version, plugin.author)
            Spacer(Modifier.height(24.dp))
            StyledText(
                text = stringResource(R.string.plugins_has_access),
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(Modifier.height(12.dp))
            PermissionList(plugin.permissions)
            Spacer(Modifier.height(24.dp))
            OutlinedButton(onClick = onUninstall, modifier = Modifier.fillMaxWidth()) {
                Icon(
                    Icons.Outlined.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                StyledText(
                    text = stringResource(R.string.plugins_uninstall),
                    style = MaterialTheme.typography.labelLarge.copy(color = MaterialTheme.colorScheme.error)
                )
            }
        }
    }
}
