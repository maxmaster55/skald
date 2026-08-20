/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.book_info

import androidx.compose.runtime.Composable
import com.skald.core.BottomSheet
import com.skald.data.metadata.BookCandidate
import com.skald.domain.model.file.File
import com.skald.domain.model.library.Book
import com.skald.presentation.book_info.BookInfoEvent
import com.skald.presentation.book_info.BookInfoScreen

@Composable
fun BookInfoBottomSheet(
    bottomSheet: BottomSheet?,
    book: Book,
    file: File?,
    loadingFile: Boolean,
    canResetCover: Boolean,
    coverCandidates: List<com.skald.data.metadata.BookCandidate>,
    searchingCovers: Boolean,
    coverSearchFailed: Boolean,
    searchOnlineCovers: (BookInfoEvent.OnSearchOnlineCovers) -> Unit,
    pickOnlineCover: (BookInfoEvent.OnPickOnlineCover) -> Unit,
    showPathDialog: (BookInfoEvent.OnShowPathDialog) -> Unit,
    changeCover: (BookInfoEvent.OnChangeCover) -> Unit,
    resetCover: (BookInfoEvent.OnResetCover) -> Unit,
    deleteCover: (BookInfoEvent.OnDeleteCover) -> Unit,
    checkCoverReset: (BookInfoEvent.OnCheckCoverReset) -> Unit,
    dismissBottomSheet: (BookInfoEvent.OnDismissBottomSheet) -> Unit,
    // Book metadata search (manual, on-demand)
    metadataSearchQueryTitle: String,
    metadataSearchQueryAuthor: String,
    metadataCandidates: List<BookCandidate>,
    searchingMetadata: Boolean,
    metadataSearchFailed: Boolean,
    searchMetadata: (BookInfoEvent.OnSearchMetadata) -> Unit,
    applyMetadataCandidate: (BookInfoEvent.OnApplyMetadataCandidate) -> Unit,
    dismissMetadataSearchBottomSheet: (BookInfoEvent.OnDismissMetadataSearchBottomSheet) -> Unit
) {
    when (bottomSheet) {
        BookInfoScreen.CHANGE_COVER_BOTTOM_SHEET -> {
            BookInfoChangeCoverBottomSheet(
                book = book,
                canResetCover = canResetCover,
                searchOnlineCovers = searchOnlineCovers,
                changeCover = changeCover,
                resetCover = resetCover,
                deleteCover = deleteCover,
                checkCoverReset = checkCoverReset,
                dismissBottomSheet = dismissBottomSheet
            )
        }

        BookInfoScreen.ONLINE_COVER_BOTTOM_SHEET -> {
            BookInfoOnlineCoverBottomSheet(
                candidates = coverCandidates,
                searching = searchingCovers,
                failed = coverSearchFailed,
                pickCover = pickOnlineCover,
                dismissBottomSheet = dismissBottomSheet
            )
        }

        BookInfoScreen.DETAILS_BOTTOM_SHEET -> {
            BookInfoDetailsBottomSheet(
                book = book,
                file = file,
                loadingFile = loadingFile,
                showPathDialog = showPathDialog,
                dismissBottomSheet = dismissBottomSheet
            )
        }

        BookInfoScreen.METADATA_SEARCH_BOTTOM_SHEET -> {
            BookInfoMetadataSearchBottomSheet(
                book = book,
                queryTitle = metadataSearchQueryTitle,
                queryAuthor = metadataSearchQueryAuthor,
                candidates = metadataCandidates,
                searching = searchingMetadata,
                failed = metadataSearchFailed,
                searchMetadata = searchMetadata,
                applyCandidate = applyMetadataCandidate,
                dismiss = dismissMetadataSearchBottomSheet
            )
        }
    }
}