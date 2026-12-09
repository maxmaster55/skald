/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.library

import com.skald.domain.network.NetworkStatus
import com.skald.presentation.library.LibraryPhase
import com.skald.presentation.library.isLoading
import com.skald.presentation.library.isRefreshing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.pullrefresh.PullRefreshState
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import com.skald.domain.model.library.Category
import com.skald.presentation.library.LibraryEvent
import com.skald.presentation.library.model.LibraryLayout
import com.skald.presentation.library.model.LibrarySortOrder
import com.skald.presentation.library.model.LibraryTitlePosition
import com.skald.presentation.library.model.SelectableBook
import com.skald.ui.common.components.refresh.BotRefreshIndicator

@OptIn(ExperimentalMaterialApi::class)
@Composable
fun LibraryScaffold(
    resume: com.skald.domain.model.history.History?,
    offlineCounts: Map<Int, Int>,
    books: List<SelectableBook>,
    selectedItemsCount: Int,
    hasSelectedItems: Boolean,
    titlePosition: LibraryTitlePosition,
    readButton: Boolean,
    showProgress: Boolean,
    showCategoryTabs: Boolean,
    showBookCount: Boolean,
    showSearch: Boolean,
    searchQuery: String,
    bookCount: Int,
    focusRequester: FocusRequester,
    pagerState: PagerState,
    phase: LibraryPhase,
    network: NetworkStatus,
    refreshState: PullRefreshState,
    layout: LibraryLayout,
    gridSize: Int,
    autoGridSize: Boolean,
    categories: List<Category>,
    showDefaultCategory: Boolean,
    perCategorySort: Boolean,
    sortOrder: LibrarySortOrder,
    sortOrderDescending: Boolean,
    searchVisibility: (LibraryEvent.OnSearchVisibility) -> Unit,
    selectBook: (LibraryEvent.OnSelectBook) -> Unit,
    requestFocus: (LibraryEvent.OnRequestFocus) -> Unit,
    searchQueryChange: (LibraryEvent.OnSearchQueryChange) -> Unit,
    search: (LibraryEvent.OnSearch) -> Unit,
    selectBooks: (LibraryEvent.OnSelectBooks) -> Unit,
    clearSelectedBooks: (LibraryEvent.OnClearSelectedBooks) -> Unit,
    showMoveDialog: (LibraryEvent.OnShowMoveDialog) -> Unit,
    showDeleteDialog: (LibraryEvent.OnShowDeleteDialog) -> Unit,
    showFilterBottomSheet: (LibraryEvent.OnShowFilterBottomSheet) -> Unit,
    navigateToBrowse: (LibraryEvent.OnNavigateToBrowse) -> Unit,
    navigateToBookInfo: (LibraryEvent.OnNavigateToBookInfo) -> Unit,
    navigateToReader: (LibraryEvent.OnNavigateToReader) -> Unit,
    navigateToLibrarySettings: (LibraryEvent.OnNavigateToLibrarySettings) -> Unit,
    refreshList: (LibraryEvent.OnRefreshList) -> Unit,
) {
    Scaffold(
        Modifier
            .fillMaxSize()
            .pullRefresh(refreshState),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            LibraryTopBar(
                books = books,
                selectedItemsCount = selectedItemsCount,
                hasSelectedItems = hasSelectedItems,
                showBookCount = showBookCount,
                showCategoryTabs = showCategoryTabs,
                showSearch = showSearch,
                searchQuery = searchQuery,
                bookCount = bookCount,
                focusRequester = focusRequester,
                pagerState = pagerState,
                isLoading = phase.isLoading,
                isRefreshing = phase.isRefreshing,
                categories = categories,
                showDefaultCategory = showDefaultCategory,
                searchVisibility = searchVisibility,
                requestFocus = requestFocus,
                searchQueryChange = searchQueryChange,
                search = search,
                selectBooks = selectBooks,
                clearSelectedBooks = clearSelectedBooks,
                showMoveDialog = showMoveDialog,
                showDeleteDialog = showDeleteDialog,
                showFilterBottomSheet = showFilterBottomSheet
            )
        }
    ) { paddingValues ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(top = paddingValues.calculateTopPadding())
        ) {
            LibraryPager(
                resume = resume,
                offlineCounts = offlineCounts,
                books = books,
                searchQuery = searchQuery,
                pagerState = pagerState,
                categories = categories,
                showDefaultCategory = showDefaultCategory,
                perCategorySort = perCategorySort,
                sortOrder = sortOrder,
                sortOrderDescending = sortOrderDescending,
                layout = layout,
                gridSize = gridSize,
                autoGridSize = autoGridSize,
                hasSelectedItems = hasSelectedItems,
                titlePosition = titlePosition,
                readButton = readButton,
                showProgress = showProgress,
                phase = phase,
                network = network,
                selectBook = selectBook,
                navigateToBrowse = navigateToBrowse,
                navigateToReader = navigateToReader,
                navigateToBookInfo = navigateToBookInfo,
                navigateToLibrarySettings = navigateToLibrarySettings,
                refreshList = refreshList
            )

            // The empty-state companion already turns into its working
            // animation while refreshing. Do not stack a second mascot over
            // it when the library has no books.
            if (books.isNotEmpty()) {
                BotRefreshIndicator(
                    isRefreshing = phase.isRefreshing,
                    refreshState = refreshState
                )
            }
        }
    }
}
