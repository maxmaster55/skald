/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.book_info

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import com.skald.core.BottomSheet
import com.skald.data.metadata.BookCandidate
import com.skald.core.Dialog
import com.skald.domain.model.file.File
import com.skald.domain.model.library.Book
import com.skald.domain.model.library.Category
import com.skald.presentation.book_info.BookInfoEvent

@Composable
fun BookInfoContent(
    book: Book,
    file: File?,
    loadingFile: Boolean,
    categories: List<Category>,
    bottomSheet: BottomSheet?,
    dialog: Dialog?,
    listState: LazyListState,
    canResetCover: Boolean,
    openChat: () -> Unit,
    coverCandidates: List<com.skald.data.metadata.BookCandidate>,
    searchingCovers: Boolean,
    coverSearchFailed: Boolean,
    searchOnlineCovers: (BookInfoEvent.OnSearchOnlineCovers) -> Unit,
    pickOnlineCover: (BookInfoEvent.OnPickOnlineCover) -> Unit,
    showChangeCoverBottomSheet: (BookInfoEvent.OnShowChangeCoverBottomSheet) -> Unit,
    showDetailsBottomSheet: (BookInfoEvent.OnShowDetailsBottomSheet) -> Unit,
    showTitleDialog: (BookInfoEvent.OnShowTitleDialog) -> Unit,
    actionTitleDialog: (BookInfoEvent.OnActionTitleDialog) -> Unit,
    showAuthorDialog: (BookInfoEvent.OnShowAuthorDialog) -> Unit,
    actionAuthorDialog: (BookInfoEvent.OnActionAuthorDialog) -> Unit,
    showDescriptionDialog: (BookInfoEvent.OnShowDescriptionDialog) -> Unit,
    actionDescriptionDialog: (BookInfoEvent.OnActionDescriptionDialog) -> Unit,
    showPathDialog: (BookInfoEvent.OnShowPathDialog) -> Unit,
    actionPathDialog: (BookInfoEvent.OnActionPathDialog) -> Unit,
    showMoveDialog: (BookInfoEvent.OnShowMoveDialog) -> Unit,
    showDeleteDialog: (BookInfoEvent.OnShowDeleteDialog) -> Unit,
    actionDeleteDialog: (BookInfoEvent.OnActionDeleteDialog) -> Unit,
    actionMoveDialog: (BookInfoEvent.OnActionMoveDialog) -> Unit,
    changeCover: (BookInfoEvent.OnChangeCover) -> Unit,
    resetCover: (BookInfoEvent.OnResetCover) -> Unit,
    deleteCover: (BookInfoEvent.OnDeleteCover) -> Unit,
    checkCoverReset: (BookInfoEvent.OnCheckCoverReset) -> Unit,
    dismissDialog: (BookInfoEvent.OnDismissDialog) -> Unit,
    dismissBottomSheet: (BookInfoEvent.OnDismissBottomSheet) -> Unit,
    navigateToReader: (BookInfoEvent.OnNavigateToReader) -> Unit,
    navigateToLibrarySettings: (BookInfoEvent.OnNavigateToLibrarySettings) -> Unit,
    navigateBack: (BookInfoEvent.OnNavigateBack) -> Unit,
    // Book metadata search (manual, on-demand)
    metadataSearchQueryTitle: String,
    metadataSearchQueryAuthor: String,
    metadataCandidates: List<BookCandidate>,
    searchingMetadata: Boolean,
    metadataSearchFailed: Boolean,
    showMetadataSearchBottomSheet: (BookInfoEvent.OnShowMetadataSearchBottomSheet) -> Unit,
    searchMetadata: (BookInfoEvent.OnSearchMetadata) -> Unit,
    applyMetadataCandidate: (BookInfoEvent.OnApplyMetadataCandidate) -> Unit,
    dismissMetadataSearchBottomSheet: (BookInfoEvent.OnDismissMetadataSearchBottomSheet) -> Unit
) {
    BookInfoDialog(
        dialog = dialog,
        book = book,
        categories = categories,
        actionTitleDialog = actionTitleDialog,
        actionAuthorDialog = actionAuthorDialog,
        actionDescriptionDialog = actionDescriptionDialog,
        actionPathDialog = actionPathDialog,
        actionDeleteDialog = actionDeleteDialog,
        actionMoveDialog = actionMoveDialog,
        dismissDialog = dismissDialog,
        navigateToLibrarySettings = navigateToLibrarySettings
    )

    BookInfoBottomSheet(
        bottomSheet = bottomSheet,
        book = book,
        file = file,
        loadingFile = loadingFile,
        showPathDialog = showPathDialog,
        canResetCover = canResetCover,
        coverCandidates = coverCandidates,
        searchingCovers = searchingCovers,
        coverSearchFailed = coverSearchFailed,
        searchOnlineCovers = searchOnlineCovers,
        pickOnlineCover = pickOnlineCover,
        changeCover = changeCover,
        resetCover = resetCover,
        deleteCover = deleteCover,
        checkCoverReset = checkCoverReset,
        dismissBottomSheet = dismissBottomSheet,
        // Book metadata search (manual, on-demand)
        metadataSearchQueryTitle = metadataSearchQueryTitle,
        metadataSearchQueryAuthor = metadataSearchQueryAuthor,
        metadataCandidates = metadataCandidates,
        searchingMetadata = searchingMetadata,
        metadataSearchFailed = metadataSearchFailed,
        searchMetadata = searchMetadata,
        applyMetadataCandidate = applyMetadataCandidate,
        dismissMetadataSearchBottomSheet = dismissMetadataSearchBottomSheet
    )

    BookInfoScaffold(
        book = book,
        listState = listState,
        showTitleDialog = showTitleDialog,
        showAuthorDialog = showAuthorDialog,
        showDescriptionDialog = showDescriptionDialog,
        showChangeCoverBottomSheet = showChangeCoverBottomSheet,
        showDetailsBottomSheet = showDetailsBottomSheet,
        openChat = openChat,
        showMoveDialog = showMoveDialog,
        showDeleteDialog = showDeleteDialog,
        navigateToReader = navigateToReader,
        navigateBack = navigateBack,
        // Book metadata search (manual, on-demand)
        showMetadataSearchBottomSheet = showMetadataSearchBottomSheet
    )

    BookInfoBackHandler(
        navigateBack = navigateBack
    )
}