/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.history

import com.skald.presentation.core.LoadPhase
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.pullrefresh.PullRefreshState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.skald.ui.common.components.modal_bottom_sheet.ModalBottomSheet
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.core.Dialog
import com.skald.presentation.history.HistoryEvent
import com.skald.presentation.history.model.GroupedHistory
import com.skald.presentation.mascot.SetMascotAction
import com.skald.presentation.settings.SettingsScreen
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.navigator.LocalNavigator

@OptIn(ExperimentalMaterialApi::class, ExperimentalMaterial3Api::class)
@Composable
fun HistoryContent(
    refreshState: PullRefreshState,
    snackbarState: SnackbarHostState,
    history: List<GroupedHistory>,
    dialog: Dialog?,
    listState: LazyListState,
    canScrollBackward: Boolean,
    showSearch: Boolean,
    phase: LoadPhase,
    isRefreshing: Boolean,
    historyIsEmpty: Boolean,
    focusRequester: FocusRequester,
    searchQuery: String,
    searchVisibility: (HistoryEvent.OnSearchVisibility) -> Unit,
    requestFocus: (HistoryEvent.OnRequestFocus) -> Unit,
    searchQueryChange: (HistoryEvent.OnSearchQueryChange) -> Unit,
    search: (HistoryEvent.OnSearch) -> Unit,
    deleteHistoryEntry: (HistoryEvent.OnDeleteHistoryEntry) -> Unit,
    showDeleteWholeHistoryDialog: (HistoryEvent.OnShowDeleteWholeHistoryDialog) -> Unit,
    actionDeleteWholeHistoryDialog: (HistoryEvent.OnActionDeleteWholeHistoryDialog) -> Unit,
    dismissDialog: (HistoryEvent.OnDismissDialog) -> Unit,
    navigateToLibrary: (HistoryEvent.OnNavigateToLibrary) -> Unit,
    navigateToBookInfo: (HistoryEvent.OnNavigateToBookInfo) -> Unit,
    navigateToReader: (HistoryEvent.OnNavigateToReader) -> Unit,
    refreshList: (HistoryEvent.OnRefreshList) -> Unit
) {
    var showActionMenu by remember { mutableStateOf(false) }
    SetMascotAction(R.string.mascot_action_history_menu) { showActionMenu = true }

    HistoryDialog(
        dialog = dialog,
        actionDeleteWholeHistoryDialog = actionDeleteWholeHistoryDialog,
        dismissDialog = dismissDialog
    )

    if (showActionMenu) {
        HistoryActionMenuSheet(
            historyIsEmpty = historyIsEmpty,
            onDismiss = { showActionMenu = false },
            onSearch = { searchVisibility(HistoryEvent.OnSearchVisibility(true)) },
            onClear = { showDeleteWholeHistoryDialog(HistoryEvent.OnShowDeleteWholeHistoryDialog) }
        )
    }

    HistoryScaffold(
        refreshState = refreshState,
        snackbarState = snackbarState,
        history = history,
        listState = listState,
        canScrollBackward = canScrollBackward,
        showSearch = showSearch,
        phase = phase,
        isRefreshing = isRefreshing,
        historyIsEmpty = historyIsEmpty,
        focusRequester = focusRequester,
        searchQuery = searchQuery,
        searchVisibility = searchVisibility,
        requestFocus = requestFocus,
        searchQueryChange = searchQueryChange,
        search = search,
        deleteHistoryEntry = deleteHistoryEntry,
        showDeleteWholeHistoryDialog = showDeleteWholeHistoryDialog,
        navigateToBookInfo = navigateToBookInfo,
        navigateToReader = navigateToReader,
        refreshList = refreshList,
        navigateToLibrary = navigateToLibrary
    )

    HistoryBackHandler(
        showSearch = showSearch,
        searchVisibility = searchVisibility,
        navigateToLibrary = navigateToLibrary
    )
}

/** What tapping the companion offers on this screen: its most-used actions, in one place. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryActionMenuSheet(
    historyIsEmpty: Boolean,
    onDismiss: () -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit
) {
    val navigator = LocalNavigator.current
    // The app's own wrapper, not the raw Material one: it is what every other
    // sheet in the app uses, so it carries the shared container color and the
    // bottom-inset fix that keeps the last row clear of the gesture bar.
    ModalBottomSheet(onDismissRequest = onDismiss, sheetGesturesEnabled = true) {
        HistoryActionMenuRow(
            icon = Icons.Default.Search,
            label = stringResource(R.string.history_action_search),
            onClick = { onSearch(); onDismiss() }
        )
        HistoryActionMenuRow(
            icon = Icons.Outlined.DeleteSweep,
            label = stringResource(R.string.history_action_clear),
            enabled = !historyIsEmpty,
            onClick = { onClear(); onDismiss() }
        )
        HistoryActionMenuRow(
            icon = Icons.Default.Settings,
            label = stringResource(R.string.settings_screen),
            onClick = { navigator?.push(SettingsScreen); onDismiss() }
        )
    }
}

@Composable
private fun HistoryActionMenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val contentColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = contentColor)
        Spacer(Modifier.width(16.dp))
        StyledText(text = label, style = MaterialTheme.typography.bodyLarge.copy(color = contentColor))
    }
}