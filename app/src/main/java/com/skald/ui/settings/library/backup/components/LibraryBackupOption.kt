/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.library.backup.components

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.skald.R
import com.skald.presentation.settings.backup.BackupOperation
import com.skald.presentation.settings.backup.LibraryBackupModel
import com.skald.presentation.settings.backup.LibraryBackupState
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.common.components.dialog.Dialog
import com.skald.ui.common.helpers.showToast
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val BACKUP_MIME = "application/zip"

@Composable
fun LibraryBackupOption() {
    val model = hiltViewModel<LibraryBackupModel>()
    val state by model.state.collectAsState()
    val context = LocalContext.current

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(BACKUP_MIME)
    ) { uri -> if (uri != null) model.export(uri) }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) model.import(uri) }

    fun launchPicker(launch: () -> Unit) {
        try {
            launch()
        } catch (_: ActivityNotFoundException) {
            context.getString(R.string.library_backup_no_picker).showToast(context, longToast = false)
        }
    }

    val idleOrFinished = state !is LibraryBackupState.Running

    Column(modifier = Modifier.fillMaxWidth()) {
        BackupActionRow(
            icon = Icons.Outlined.FileUpload,
            title = stringResource(R.string.library_backup_export),
            description = stringResource(R.string.library_backup_export_desc),
            enabled = idleOrFinished
        ) {
            val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
            launchPicker { exportLauncher.launch("skald-library-$stamp.zip") }
        }
        BackupActionRow(
            icon = Icons.Outlined.FileDownload,
            title = stringResource(R.string.library_backup_import),
            description = stringResource(R.string.library_backup_import_desc),
            enabled = idleOrFinished
        ) {
            // Some file managers label a zip as octet-stream.
            launchPicker { importLauncher.launch(arrayOf(BACKUP_MIME, "application/octet-stream")) }
        }
        BackupStatus(state = state, onDismiss = model::dismissResult)
    }

    (state as? LibraryBackupState.AwaitingImportConfirmation)?.let { awaiting ->
        val manifest = awaiting.backup.manifest
        Dialog(
            icon = Icons.Outlined.Restore,
            title = stringResource(R.string.library_backup_confirm_title),
            description = stringResource(
                R.string.library_backup_confirm_desc,
                awaiting.backup.rowCount("BookEntity"),
                awaiting.backup.rowCount("HighlightEntity"),
                DateFormat.getDateTimeInstance().format(Date(manifest.createdAtEpochMs)),
                manifest.appVersion
            ),
            actionEnabled = true,
            disableOnClick = false,
            onDismiss = model::cancelImport,
            onAction = model::confirmImport,
            withContent = false
        )
    }
}

@Composable
private fun BackupStatus(state: LibraryBackupState, onDismiss: () -> Unit) {
    val text = when (state) {
        LibraryBackupState.Idle, is LibraryBackupState.AwaitingImportConfirmation -> return
        is LibraryBackupState.Running -> when (state.operation) {
            BackupOperation.EXPORT -> stringResource(R.string.library_backup_exporting)
            BackupOperation.IMPORT -> stringResource(R.string.library_backup_importing)
        }
        is LibraryBackupState.Done -> when (state.operation) {
            BackupOperation.EXPORT -> stringResource(R.string.library_backup_exported, state.books)
            BackupOperation.IMPORT -> stringResource(R.string.library_backup_imported, state.books)
        }
        is LibraryBackupState.Failed -> when (state.operation) {
            BackupOperation.EXPORT -> stringResource(R.string.library_backup_export_failed, state.reason)
            BackupOperation.IMPORT -> stringResource(R.string.library_backup_import_failed, state.reason)
        }
    }
    val color = when (state) {
        is LibraryBackupState.Failed -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    StyledText(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = state !is LibraryBackupState.Running, onClick = onDismiss)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyMedium.copy(color = color)
    )
}

@Composable
private fun BackupActionRow(
    icon: ImageVector,
    title: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = MaterialTheme.colorScheme.secondary
        )
        Column(modifier = Modifier.weight(1f)) {
            StyledText(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)
            )
            StyledText(
                text = description,
                style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
            )
        }
    }
}
