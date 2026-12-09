/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.library

import com.skald.domain.network.NetworkStatus
import com.skald.presentation.library.LibraryHome
import com.skald.presentation.library.LibraryPhase
import com.skald.presentation.library.showsOfflineHome
import com.skald.presentation.library.isLoading
import com.skald.presentation.library.isRefreshing
import com.skald.ui.common.components.placeholder.EmptyPlaceholder
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import com.skald.core.helpers.compareByWithOrder
import com.skald.domain.model.library.Category
import com.skald.presentation.library.LibraryEvent
import com.skald.presentation.library.model.LibraryLayout
import com.skald.presentation.library.model.LibrarySortOrder
import com.skald.presentation.library.model.LibraryTitlePosition
import com.skald.presentation.library.model.SelectableBook
import com.skald.ui.library.upnext.BecauseYouReadRail
import com.skald.ui.library.upnext.UpNextEmpty
import com.skald.ui.library.upnext.UpNextError
import com.skald.ui.library.upnext.UpNextHeading
import com.skald.ui.library.upnext.UpNextHero
import com.skald.ui.library.upnext.UpNextLoading
import com.skald.ui.library.upnext.UpNextOfflineNotice
import com.skald.ui.library.upnext.becauseYouRead
import com.skald.ui.library.upnext.isInProgress
import com.skald.ui.theme.DefaultTransition
import com.skald.presentation.online.OnlineSearchBus

@Composable
fun LibraryPager(
    resume: com.skald.domain.model.history.History?,
    offlineCounts: Map<Int, Int>,
    books: List<SelectableBook>,
    pagerState: PagerState,
    categories: List<Category>,
    showDefaultCategory: Boolean,
    perCategorySort: Boolean,
    sortOrder: LibrarySortOrder,
    sortOrderDescending: Boolean,
    layout: LibraryLayout,
    gridSize: Int,
    autoGridSize: Boolean,
    hasSelectedItems: Boolean,
    titlePosition: LibraryTitlePosition,
    readButton: Boolean,
    showProgress: Boolean,
    phase: LibraryPhase,
    network: NetworkStatus,
    searchQuery: String,
    selectBook: (LibraryEvent.OnSelectBook) -> Unit,
    navigateToBrowse: (LibraryEvent.OnNavigateToBrowse) -> Unit,
    navigateToBookInfo: (LibraryEvent.OnNavigateToBookInfo) -> Unit,
    navigateToReader: (LibraryEvent.OnNavigateToReader) -> Unit,
    navigateToLibrarySettings: (LibraryEvent.OnNavigateToLibrarySettings) -> Unit,
    refreshList: (LibraryEvent.OnRefreshList) -> Unit,
) {
    val categorizedBooks = remember(
        books,
        categories,
        perCategorySort,
        sortOrder,
        sortOrderDescending,
        showDefaultCategory
    ) {
        fun List<SelectableBook>.sortBooks(
            librarySortOrder: LibrarySortOrder,
            librarySortOrderDescending: Boolean
        ): List<SelectableBook> {
            return sortedWith(
                compareByWithOrder(librarySortOrderDescending) { book ->
                    when (librarySortOrder) {
                        LibrarySortOrder.NAME -> book.data.title.trim()
                        LibrarySortOrder.LAST_READ -> book.data.lastOpened
                        LibrarySortOrder.PROGRESS -> book.data.progress
                        LibrarySortOrder.AUTHOR -> book.data.author.getAsString()
                    }
                }
            )
        }

        derivedStateOf {
            val categorizedBooks = mutableListOf<List<SelectableBook>>()

            val categoryIds = categories.map { it.id }.toSet()
            categories
                .filterNot { if (!showDefaultCategory) it.id == -1 else false }
                .sortedBy { it.order }
                .forEach { category ->
                    categorizedBooks.add(
                        books.filter { book ->
                            if (category.id == -1) {
                                book.data.categories.none { it in categoryIds }
                            } else {
                                book.data.categories.any { it == category.id }
                            }
                        }.let { books ->
                            if (perCategorySort) {
                                return@let books.sortBooks(
                                    category.sortOrder,
                                    category.sortOrderDescending
                                )
                            }

                            return@let books
                        }
                    )
                }

            return@derivedStateOf categorizedBooks.let {
                if (!perCategorySort) {
                    return@let it.map { books ->
                        books.sortBooks(
                            sortOrder,
                            sortOrderDescending
                        )
                    }
                }

                return@let it
            }
        }
    }

    HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { index ->
        val category = remember(categorizedBooks, index) {
            derivedStateOf {
                // The pager's page count and the categorised list update on
                // separate snapshots, so for a frame the index can outrun the
                // list during load. Guard it instead of crashing.
                categorizedBooks.value.getOrNull(index) ?: emptyList()
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxSize()) {
                DefaultTransition(visible = !phase.isLoading) {
                    LibraryLayout(
                    books = category.value,
                    gridSize = gridSize,
                    autoGridSize = autoGridSize,
                    layout = layout,
                    // The resume companion and the offline row scroll WITH the
                    // grid: they are the leading item inside the scrolling
                    // container rather than a pinned header above it.
                    header = if (!phase.isRefreshing && !hasSelectedItems &&
                        category.value.isNotEmpty()
                    ) {
                        {
                            val offline = LibraryHome(phase, network).showsOfflineHome
                            Column(Modifier.fillMaxWidth()) {
                                UpNextHeading(
                                    inProgress = category.value.count { it.data.isInProgress() },
                                    offline = offline,
                                    modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)
                                )
                                if (offline) {
                                    UpNextOfflineNotice(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 14.dp))
                                }
                                if (resume != null) {
                                    UpNextHero(
                                        history = resume,
                                        now = System.currentTimeMillis(),
                                        onContinue = { id -> navigateToReader(LibraryEvent.OnNavigateToReader(id)) },
                                        onDetails = { id -> navigateToBookInfo(LibraryEvent.OnNavigateToBookInfo(id)) },
                                        offline = offline
                                    )
                                    // Suggestions are an online nicety; offline the
                                    // notice says they come back with the network.
                                    if (!offline) BecauseYouReadRail(
                                        current = resume.book,
                                        books = becauseYouRead(resume.book, category.value.map { it.data }),
                                        onOpen = { id -> navigateToBookInfo(LibraryEvent.OnNavigateToBookInfo(id)) }
                                    )
                                }
                                LibraryOfflineRow(
                                    books = category.value,
                                    offlineCounts = offlineCounts,
                                    navigateToBookInfo = { id ->
                                        navigateToBookInfo(LibraryEvent.OnNavigateToBookInfo(id))
                                    },
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                        }
                    } else {
                        null
                    }
                ) { book ->
                    LibraryItem(
                        book = book,
                        layout = layout,
                        hasSelectedItems = hasSelectedItems,
                        titlePosition = titlePosition,
                        readButton = readButton,
                        showProgress = showProgress,
                        selectBook = { select ->
                            selectBook(
                                LibraryEvent.OnSelectBook(
                                    id = book.data.id,
                                    select = select
                                )
                            )
                        },
                        navigateToBookInfo = {
                            navigateToBookInfo(
                                LibraryEvent.OnNavigateToBookInfo(
                                    book.data.id
                                )
                            )
                        },
                        navigateToReader = {
                            navigateToReader(
                                LibraryEvent.OnNavigateToReader(
                                    book.data.id
                                )
                            )
                        }
                    )
                }
            }

            when (phase) {
                is LibraryPhase.Error -> UpNextError(
                    message = phase.message,
                    onRetry = { refreshList(LibraryEvent.OnRefreshList(loading = true, hideSearch = false)) },
                    onOpenSettings = { navigateToLibrarySettings(LibraryEvent.OnNavigateToLibrarySettings) }
                )

                LibraryPhase.Loading -> UpNextLoading()

                LibraryPhase.Empty -> if (searchQuery.isBlank() && books.isEmpty()) {
                    UpNextEmpty(onAddBooks = { navigateToBrowse(LibraryEvent.OnNavigateToBrowse) })
                } else {
                    LibraryEmptyPlaceholder(
                        isLoading = false,
                        isRefreshing = false,
                        isBooksEmpty = category.value.isEmpty(),
                        searchQuery = searchQuery,
                        navigateToBrowse = navigateToBrowse
                    )
                }

                LibraryPhase.Refreshing,
                LibraryPhase.Content -> LibraryEmptyPlaceholder(
                    isLoading = false,
                    isRefreshing = phase.isRefreshing,
                    isBooksEmpty = category.value.isEmpty(),
                    searchQuery = searchQuery,
                    navigateToBrowse = navigateToBrowse
                )
            }
            }
        }
    }
}