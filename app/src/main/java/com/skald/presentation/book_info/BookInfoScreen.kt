/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.book_info

import com.skald.ui.book_info.BookInfoLoadingPlaceholder
import android.os.Parcelable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.getOrElse
import kotlinx.parcelize.Parcelize
import com.skald.presentation.navigator.Screen
import com.skald.presentation.settings.SettingsModel
import com.skald.ui.book_info.BookInfoContent
import com.skald.ui.book_info.BookInfoEffects

@Parcelize
data class BookInfoScreen(val bookId: Int) : Screen, Parcelable {

    companion object {
        const val DELETE_DIALOG = "delete_dialog"
        const val MOVE_DIALOG = "move_dialog"
        const val TITLE_DIALOG = "title_dialog"
        const val AUTHOR_DIALOG = "author_dialog"
        const val DESCRIPTION_DIALOG = "description_dialog"
        const val PATH_DIALOG = "path_dialog"

        const val CHANGE_COVER_BOTTOM_SHEET = "change_cover_bottom_sheet"
        const val DETAILS_BOTTOM_SHEET = "details_bottom_sheet"
        const val ONLINE_COVER_BOTTOM_SHEET = "online_cover_bottom_sheet"
        const val METADATA_SEARCH_BOTTOM_SHEET = "metadata_search_bottom_sheet"

        val changePathChannel: Channel<Boolean> = Channel(Channel.CONFLATED)
    }

    @Composable
    override fun Content() {
        val screenModel = hiltViewModel<BookInfoModel>()
        val settingsModel = hiltViewModel<SettingsModel>()

        val settingsState = settingsModel.state.collectAsStateWithLifecycle()
        val state = screenModel.state.collectAsStateWithLifecycle()
        val listState = rememberLazyListState()

        val categories = remember(settingsState.value.categories) {
            settingsState.value.categories.filterNot { it.id == -1 }
        }

        LaunchedEffect(Unit) {
            screenModel.init(
                bookId = bookId,
                changePath = changePathChannel.tryReceive().getOrElse { false }
            )
        }

        DisposableEffect(Unit) {
            onDispose {
                screenModel.clearAsync()
            }
        }

        val navigator = com.skald.ui.navigator.LocalNavigator.current

        BookInfoEffects(
            effects = screenModel.effects,
            book = state.value.book
        )

        Box(Modifier.fillMaxSize())

        // The view model is shared, so a state for another book is still loading as far as this page is concerned.
        val load = state.value.load
        val phase = load.phase.takeIf { state.value.book.id == bookId } ?: BookInfoPhase.Loading
        when (phase) {
            BookInfoPhase.Loading -> BookInfoLoadingPlaceholder()

            BookInfoPhase.Content -> {
                BookInfoContent(
                    book = state.value.book,
                    file = (load.file as? FileStatus.Resolved)?.file,
                    loadingFile = load.file is FileStatus.Resolving,
                    categories = categories,
                    bottomSheet = state.value.bottomSheet,
                    dialog = state.value.dialog,
                    listState = listState,
                    canResetCover = state.value.canResetCover,
                    openChat = {
                        navigator.push(
                            com.skald.presentation.chat.ChatScreen(
                                bookId = state.value.book.id,
                                bookTitle = state.value.book.title
                            )
                        )
                    },
                    coverCandidates = state.value.coverSearch.candidates,
                    searchingCovers = state.value.coverSearch.isBusy,
                    coverSearchFailed = state.value.coverSearch.hasFailed,
                    searchOnlineCovers = screenModel::onEvent,
                    pickOnlineCover = screenModel::onEvent,
                    showTitleDialog = screenModel::onEvent,
                    actionTitleDialog = screenModel::onEvent,
                    showAuthorDialog = screenModel::onEvent,
                    actionAuthorDialog = screenModel::onEvent,
                    showDescriptionDialog = screenModel::onEvent,
                    actionDescriptionDialog = screenModel::onEvent,
                    showPathDialog = screenModel::onEvent,
                    actionPathDialog = screenModel::onEvent,
                    checkCoverReset = screenModel::onEvent,
                    changeCover = screenModel::onEvent,
                    resetCover = screenModel::onEvent,
                    deleteCover = screenModel::onEvent,
                    dismissBottomSheet = screenModel::onEvent,
                    dismissDialog = screenModel::onEvent,
                    showChangeCoverBottomSheet = screenModel::onEvent,
                    showDetailsBottomSheet = screenModel::onEvent,
                    showMoveDialog = screenModel::onEvent,
                    actionMoveDialog = screenModel::onEvent,
                    showDeleteDialog = screenModel::onEvent,
                    actionDeleteDialog = screenModel::onEvent,
                    navigateToReader = screenModel::onEvent,
                    navigateToLibrarySettings = screenModel::onEvent,
                    navigateBack = screenModel::onEvent,
                    // Book metadata search (manual, on-demand)
                    metadataSearchQueryTitle = state.value.metadataSearchQueryTitle,
                    metadataSearchQueryAuthor = state.value.metadataSearchQueryAuthor,
                    metadataCandidates = state.value.metadataLookup.candidates,
                    searchingMetadata = state.value.metadataLookup.isBusy,
                    metadataSearchFailed = state.value.metadataLookup.hasFailed,
                    showMetadataSearchBottomSheet = screenModel::onEvent,
                    searchMetadata = screenModel::onEvent,
                    applyMetadataCandidate = screenModel::onEvent,
                    dismissMetadataSearchBottomSheet = screenModel::onEvent
                )
            }
        }
    }
}