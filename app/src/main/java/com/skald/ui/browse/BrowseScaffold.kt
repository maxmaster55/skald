/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.pullrefresh.PullRefreshState
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import com.skald.presentation.browse.BrowseEvent
import com.skald.presentation.core.LoadPhase
import com.skald.presentation.browse.model.BrowseLayout
import com.skald.presentation.browse.model.SelectableFile
import com.skald.ui.common.components.refresh.BotRefreshIndicator

@OptIn(ExperimentalMaterialApi::class)
@Composable
fun BrowseScaffold(
    files: List<SelectableFile>,
    refreshState: PullRefreshState,
    listState: LazyListState,
    gridState: LazyGridState,
    layout: BrowseLayout,
    gridSize: Int,
    autoGridSize: Boolean,
    includedFilterItems: List<String>,
    pinnedPaths: List<String>,
    canScrollBackList: Boolean,
    canScrollBackGrid: Boolean,
    hasSelectedItems: Boolean,
    selectedItemsCount: Int,
    isRefreshing: Boolean,
    phase: LoadPhase,
    showSearch: Boolean,
    searchQuery: String,
    focusRequester: FocusRequester,
    searchVisibility: (BrowseEvent.OnSearchVisibility) -> Unit,
    searchQueryChange: (BrowseEvent.OnSearchQueryChange) -> Unit,
    search: (BrowseEvent.OnSearch) -> Unit,
    requestFocus: (BrowseEvent.OnRequestFocus) -> Unit,
    clearSelectedFiles: (BrowseEvent.OnClearSelectedFiles) -> Unit,
    selectFiles: (BrowseEvent.OnSelectFiles) -> Unit,
    showFilterBottomSheet: (BrowseEvent.OnShowFilterBottomSheet) -> Unit,
    showAddDialog: (BrowseEvent.OnShowAddDialog) -> Unit,
    updatePinnedPaths: (BrowseEvent.OnUpdatePinnedPaths) -> Unit,
    navigateToBrowseSettings: (BrowseEvent.OnNavigateToBrowseSettings) -> Unit,
    refreshList: (BrowseEvent.OnRefreshList) -> Unit
) {
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .pullRefresh(refreshState),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            BrowseTopBar(
                files = files,
                layout = layout,
                includedFilterItems = includedFilterItems,
                canScrollBackList = canScrollBackList,
                canScrollBackGrid = canScrollBackGrid,
                hasSelectedItems = hasSelectedItems,
                selectedItemsCount = selectedItemsCount,
                showSearch = showSearch,
                searchQuery = searchQuery,
                focusRequester = focusRequester,
                searchVisibility = searchVisibility,
                searchQueryChange = searchQueryChange,
                search = search,
                requestFocus = requestFocus,
                clearSelectedFiles = clearSelectedFiles,
                selectFiles = selectFiles,
                showFilterBottomSheet = showFilterBottomSheet,
                showAddDialog = showAddDialog
            )
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
        ) {
            val settings = { navigateToBrowseSettings(BrowseEvent.OnNavigateToBrowseSettings) }
            when (phase) {
                LoadPhase.Loading -> BrowseLoading()
                is LoadPhase.Failed -> BrowseError(
                    detail = phase.detail,
                    onRetry = { refreshList(BrowseEvent.OnRefreshList(loading = true, hideSearch = false)) },
                    onScanSettings = settings
                )
                LoadPhase.Ready -> if (files.isEmpty()) {
                    BrowseEmpty(onSetUpScanning = settings)
                } else {
                    BrowseLayout(
                        files = files,
                        pinnedPaths = pinnedPaths,
                        layout = layout,
                        gridSize = gridSize,
                        autoGridSize = autoGridSize,
                        listState = listState,
                        gridState = gridState,
                        headerContent = { header, pinned ->
                            BrowseLayoutHeader(
                                header = header,
                                pinned = pinned,
                                pin = {
                                    updatePinnedPaths(
                                        BrowseEvent.OnUpdatePinnedPaths(
                                            path = header
                                        )
                                    )
                                }
                            )
                        },
                        itemContent = { file, groupFiles ->
                            BrowseItem(
                                file = file,
                                layout = layout,
                                hasSelectedItems = hasSelectedItems,
                                onLongClick = {
                                    selectFiles(
                                        BrowseEvent.OnSelectFiles(
                                            files = groupFiles
                                        )
                                    )
                                },
                                onClick = {
                                    selectFiles(
                                        BrowseEvent.OnSelectFiles(
                                            files = listOf(file)
                                        )
                                    )
                                }
                            )
                        }
                    )
                }
            }

            BotRefreshIndicator(
                isRefreshing = isRefreshing,
                refreshState = refreshState
            )
        }
    }
}