/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.book_info

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoveUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.skald.ui.common.components.modal_bottom_sheet.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.R
import com.skald.domain.model.library.Book
import com.skald.presentation.analysis.NovelAnalysisModel
import com.skald.presentation.book_info.BookInfoEvent
import com.skald.presentation.book_info.ExportModel
import com.skald.presentation.chapters.ChaptersScreen
import com.skald.presentation.mascot.SetMascotAction
import com.skald.presentation.novel_search.NovelSearchScreen
import com.skald.ui.audiobook.AudiobookCard
import com.skald.ui.common.components.common.LazyColumnWithScrollbar
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.common.data.ScrollbarData
import com.skald.ui.common.helpers.LocalActivity
import com.skald.ui.common.helpers.launchActivity
import com.skald.ui.common.helpers.showToast
import com.skald.ui.navigator.LocalNavigator
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookInfoLayout(
    book: Book,
    listState: LazyListState,
    paddingValues: PaddingValues,
    openChat: () -> Unit,
    showChangeCoverBottomSheet: (BookInfoEvent.OnShowChangeCoverBottomSheet) -> Unit,
    showTitleDialog: (BookInfoEvent.OnShowTitleDialog) -> Unit,
    showAuthorDialog: (BookInfoEvent.OnShowAuthorDialog) -> Unit,
    showDescriptionDialog: (BookInfoEvent.OnShowDescriptionDialog) -> Unit,
    showMoveDialog: (BookInfoEvent.OnShowMoveDialog) -> Unit,
    showDeleteDialog: (BookInfoEvent.OnShowDeleteDialog) -> Unit,
    navigateToReader: (BookInfoEvent.OnNavigateToReader) -> Unit,
    // Book metadata search (manual, on-demand)
    showMetadataSearchBottomSheet: (BookInfoEvent.OnShowMetadataSearchBottomSheet) -> Unit
) {
    val navigator = LocalNavigator.current
    // The grid below covers every action, but it is only in reach at the top
    // of a page that can run long (description, chapter list...). The bot
    // floats the whole way down, so its tap offers the four things a reader
    // is likeliest to want without scrolling back up.
    var showMascotMenu by remember { mutableStateOf(false) }
    SetMascotAction(R.string.mascot_action_history_menu) { showMascotMenu = true }
    if (showMascotMenu) {
        BookInfoMascotMenuSheet(
            onDismiss = { showMascotMenu = false },
            onContinueReading = { navigateToReader(BookInfoEvent.OnNavigateToReader) },
            onAskAi = openChat,
            onChapters = { navigator.push(ChaptersScreen(bookId = book.id)) },
            onSearchNovel = { navigator.push(NovelSearchScreen(bookId = book.id)) }
        )
    }

    LazyColumnWithScrollbar(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        scrollbarSettings = ScrollbarData.primaryScrollbar,
        contentPadding = PaddingValues(bottom = 18.dp)
    ) {
        item {
            Box(modifier = Modifier.fillMaxWidth()) {
                if (book.coverImage != null) {
                    BookInfoLayoutBackground(
                        height = paddingValues.calculateTopPadding() + 252.dp,
                        image = book.coverImage
                    )
                }

                Column(Modifier.fillMaxWidth()) {
                    Spacer(modifier = Modifier.height(paddingValues.calculateTopPadding() + 12.dp))
                    BookInfoLayoutInfo(
                        book = book,
                        showTitleDialog = showTitleDialog,
                        showAuthorDialog = showAuthorDialog,
                        showChangeCoverBottomSheet = showChangeCoverBottomSheet
                    )
                }
            }
        }

        item {
            Spacer(Modifier.height(18.dp))
            BookInfoLayoutHeroActions(
                book = book,
                navigateToReader = navigateToReader
            )
        }

        item {
            Spacer(Modifier.height(18.dp))
            BookInfoActionsGridHost(
                bookId = book.id,
                showMoveDialog = showMoveDialog,
                showDeleteDialog = showDeleteDialog,
                showMetadataSearchBottomSheet = showMetadataSearchBottomSheet
            )
        }

        item {
            Spacer(Modifier.height(18.dp))
            AudiobookCard(bookId = book.id, modifier = Modifier.padding(horizontal = 18.dp))
        }

        item {
            Spacer(Modifier.height(18.dp))
            BookInfoLayoutNovelActions(bookId = book.id)
        }

        item {
            Spacer(Modifier.height(18.dp))
            BookInfoLayoutDescription(
                book = book,
                showDescriptionDialog = showDescriptionDialog
            )
        }
    }
}

/**
 * Wires the grid to its models: navigation for Chapters/Search novel, the
 * shared [NovelAnalysisModel] for "Fetch cover & description" (only offered
 * once analysis has told us whether there is anything to fetch), and the
 * dialogs/sheet the screen already owns for Move/Delete/metadata search.
 */
@Composable
private fun BookInfoActionsGridHost(
    bookId: Int,
    showMoveDialog: (BookInfoEvent.OnShowMoveDialog) -> Unit,
    showDeleteDialog: (BookInfoEvent.OnShowDeleteDialog) -> Unit,
    showMetadataSearchBottomSheet: (BookInfoEvent.OnShowMetadataSearchBottomSheet) -> Unit
) {
    val navigator = LocalNavigator.current
    val analysisModel = hiltViewModel<NovelAnalysisModel>()
    val analysisLoaded by analysisModel.loaded.collectAsStateWithLifecycle()
    val exportModel = hiltViewModel<ExportModel>()
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val exportNothingText = stringResource(R.string.export_nothing)
    // This grid sits above BookInfoLayoutNovelActions in the lazy list, so it
    // cannot rely on that item's own init() call having run yet — a LazyColumn
    // only composes items once they are visible.
    LaunchedEffect(bookId) { analysisModel.init(bookId) }

    val actions = buildList {
        add(
            BookInfoAction(
                icon = Icons.AutoMirrored.Filled.MenuBook,
                label = stringResource(R.string.chapters),
                onClick = { navigator.push(ChaptersScreen(bookId = bookId)) }
            )
        )
        add(
            BookInfoAction(
                icon = Icons.Default.Search,
                label = stringResource(R.string.novel_search),
                onClick = { navigator.push(NovelSearchScreen(bookId = bookId)) }
            )
        )
        if (analysisLoaded) {
            add(
                BookInfoAction(
                    icon = Icons.Default.Image,
                    label = stringResource(R.string.book_fetch_details),
                    onClick = { analysisModel.fetchDetails() }
                )
            )
        }
        add(
            BookInfoAction(
                icon = Icons.Default.Public,
                label = stringResource(R.string.search_metadata_title),
                onClick = { showMetadataSearchBottomSheet(BookInfoEvent.OnShowMetadataSearchBottomSheet) }
            )
        )
        add(
            BookInfoAction(
                icon = Icons.Default.Share,
                label = stringResource(R.string.export),
                onClick = {
                    scope.launch {
                        val intent = exportModel.buildExportIntent(bookId)
                        if (intent == null) {
                            exportNothingText.showToast(context = activity, longToast = false)
                        } else {
                            intent.launchActivity(activity = activity, createChooser = true)
                        }
                    }
                }
            )
        )
        add(
            BookInfoAction(
                icon = Icons.Default.MoveUp,
                label = stringResource(R.string.move),
                onClick = { showMoveDialog(BookInfoEvent.OnShowMoveDialog) }
            )
        )
        add(
            BookInfoAction(
                icon = Icons.Default.Delete,
                label = stringResource(R.string.delete),
                onClick = { showDeleteDialog(BookInfoEvent.OnShowDeleteDialog) }
            )
        )
    }

    BookInfoActionsGrid(actions = actions)
}

/** What tapping the companion offers on this screen, reachable from anywhere
 *  in the scroll — not the full action grid, just the four most likely asks. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookInfoMascotMenuSheet(
    onDismiss: () -> Unit,
    onContinueReading: () -> Unit,
    onAskAi: () -> Unit,
    onChapters: () -> Unit,
    onSearchNovel: () -> Unit
) {

    ModalBottomSheet(onDismissRequest = onDismiss, sheetGesturesEnabled = true) {
        BookInfoMascotMenuRow(
            icon = Icons.Default.PlayArrow,
            label = stringResource(R.string.resume_companion_title),
            onClick = { onContinueReading(); onDismiss() }
        )
        BookInfoMascotMenuRow(
            icon = Icons.AutoMirrored.Filled.Chat,
            label = stringResource(R.string.mascot_action_book_ask),
            onClick = { onAskAi(); onDismiss() }
        )
        BookInfoMascotMenuRow(
            icon = Icons.AutoMirrored.Filled.MenuBook,
            label = stringResource(R.string.chapters),
            onClick = { onChapters(); onDismiss() }
        )
        BookInfoMascotMenuRow(
            icon = Icons.Default.Search,
            label = stringResource(R.string.novel_search),
            onClick = { onSearchNovel(); onDismiss() }
        )
    }
}

@Composable
private fun BookInfoMascotMenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.width(16.dp))
        StyledText(text = label, style = MaterialTheme.typography.bodyLarge)
    }
}