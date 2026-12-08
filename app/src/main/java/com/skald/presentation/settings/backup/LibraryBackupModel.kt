/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.settings.backup

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.data.backup.LibraryBackup
import com.skald.data.backup.LibraryBackupContents
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class BackupOperation { EXPORT, IMPORT }

/**
 * Idle -> Running(EXPORT) -> Done | Failed
 * Idle -> Running(IMPORT) -> AwaitingImportConfirmation -> Running(IMPORT) -> Done | Failed
 *                                                       -> Idle (cancelled)
 * Done and Failed accept a new start or a dismissal back to Idle.
 */
sealed interface LibraryBackupState {
    data object Idle : LibraryBackupState
    data class Running(val operation: BackupOperation) : LibraryBackupState
    data class AwaitingImportConfirmation(val backup: LibraryBackupContents) : LibraryBackupState
    data class Done(val operation: BackupOperation, val books: Int) : LibraryBackupState
    data class Failed(val operation: BackupOperation, val reason: String) : LibraryBackupState
}

@HiltViewModel
class LibraryBackupModel @Inject constructor(
    private val libraryBackup: LibraryBackup
) : ViewModel() {

    private val _state = MutableStateFlow<LibraryBackupState>(LibraryBackupState.Idle)
    val state: StateFlow<LibraryBackupState> = _state.asStateFlow()

    private val canStart: Boolean
        get() = when (_state.value) {
            LibraryBackupState.Idle, is LibraryBackupState.Done, is LibraryBackupState.Failed -> true
            is LibraryBackupState.Running, is LibraryBackupState.AwaitingImportConfirmation -> false
        }

    fun export(uri: Uri) {
        if (!canStart) return
        run(BackupOperation.EXPORT) {
            val contents = libraryBackup.export(uri)
            LibraryBackupState.Done(BackupOperation.EXPORT, contents.bookCount())
        }
    }

    fun import(uri: Uri) {
        if (!canStart) return
        run(BackupOperation.IMPORT) {
            LibraryBackupState.AwaitingImportConfirmation(libraryBackup.read(uri))
        }
    }

    fun confirmImport() {
        val awaiting = _state.value as? LibraryBackupState.AwaitingImportConfirmation ?: return
        run(BackupOperation.IMPORT) {
            libraryBackup.restore(awaiting.backup)
            LibraryBackupState.Done(BackupOperation.IMPORT, awaiting.backup.bookCount())
        }
    }

    fun cancelImport() {
        if (_state.value is LibraryBackupState.AwaitingImportConfirmation) _state.value = LibraryBackupState.Idle
    }

    fun dismissResult() {
        when (_state.value) {
            is LibraryBackupState.Done, is LibraryBackupState.Failed -> _state.value = LibraryBackupState.Idle
            else -> Unit
        }
    }

    private fun run(operation: BackupOperation, work: suspend () -> LibraryBackupState) {
        _state.value = LibraryBackupState.Running(operation)
        viewModelScope.launch {
            _state.value = try {
                work()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                LibraryBackupState.Failed(operation, e.message ?: e::class.java.simpleName)
            }
        }
    }

    private fun LibraryBackupContents.bookCount() = rowCount("BookEntity")
}
