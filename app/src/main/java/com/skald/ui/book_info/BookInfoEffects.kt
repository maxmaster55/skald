/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.book_info

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.SharedFlow
import com.skald.R
import com.skald.domain.model.library.Book
import com.skald.presentation.book_info.BookInfoEffect
import com.skald.presentation.history.HistoryScreen
import com.skald.presentation.reader.ReaderScreen
import com.skald.presentation.settings.LibrarySettingsScreen
import com.skald.ui.common.helpers.showToast
import com.skald.ui.navigator.LocalNavigator

@Composable
fun BookInfoEffects(effects: SharedFlow<BookInfoEffect>, book: Book) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current

    LaunchedEffect(effects, context, navigator, book) {
        effects.collect { effect ->
            when (effect) {
                is BookInfoEffect.OnChangedCover -> {
                    context.getString(R.string.cover_image_changed)
                        .showToast(context = context)
                }

                is BookInfoEffect.OnErrorResetCover -> {
                    context.getString(R.string.error_could_not_reset_cover)
                        .showToast(context = context)
                }

                is BookInfoEffect.OnResetCover -> {
                    context.getString(R.string.cover_reset)
                        .showToast(context = context)
                }

                is BookInfoEffect.OnDeletedCover -> {
                    context.getString(R.string.cover_image_deleted)
                        .showToast(context = context)
                }

                is BookInfoEffect.OnTitleChanged -> {
                    context.getString(R.string.title_changed)
                        .showToast(context = context)
                }

                is BookInfoEffect.OnAuthorChanged -> {
                    context.getString(R.string.author_changed)
                        .showToast(context = context)
                }

                is BookInfoEffect.OnDescriptionChanged -> {
                    context.getString(R.string.description_changed)
                        .showToast(context = context)
                }

                is BookInfoEffect.OnPathChanged -> {
                    context.getString(R.string.path_changed)
                        .showToast(context = context)
                }

                is BookInfoEffect.OnBookDeleted -> {
                    context.getString(R.string.book_deleted)
                        .showToast(context = context)
                }

                is BookInfoEffect.OnBookMoved -> {
                    context.getString(R.string.book_moved)
                        .showToast(context = context)
                }

                is BookInfoEffect.OnNavigateBack -> {
                    navigator.pop()
                }

                is BookInfoEffect.OnNavigateToLibrarySettings -> {
                    navigator.push(LibrarySettingsScreen)
                }

                is BookInfoEffect.OnNavigateToReader -> {
                    if (book.id != -1) {
                        HistoryScreen.insertHistoryChannel.trySend(book.id)
                        navigator.push(ReaderScreen(book.id))
                    }
                }
            }
        }
    }
}