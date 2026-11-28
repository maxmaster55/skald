/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.chat

import android.os.Parcelable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.parcelize.Parcelize
import com.skald.presentation.navigator.Screen
import com.skald.presentation.reader.ReaderScreen
import com.skald.ui.chat.ChatContent
import com.skald.ui.navigator.LocalNavigator


@Parcelize
data class ChatScreen(
    val bookId: Int = NO_BOOK,
    val bookTitle: String = ""
) : Screen, Parcelable {

    private companion object {
        /** Opened from the navigation bar, where no book has been chosen yet. */
        const val NO_BOOK = -1
    }


    @Composable
    override fun Content() {
        val model = hiltViewModel<ChatModel>()
        val navigator = LocalNavigator.current
        val state = model.state.collectAsStateWithLifecycle()

        // Settings may have changed the model while this screen was away.
        LifecycleResumeEffect(model) {
            model.refreshModelAvailability()
            onPauseOrDispose {}
        }

        // The book comes from the caller, so tell the model once rather than
        // making it discover which book the reader meant.
        LaunchedEffect(bookId) {
            if (bookId != NO_BOOK) model.setBook(bookId, bookTitle)
        }

        ChatContent(
            books = state.value.books,
            bookTitle = state.value.bookTitle,
            messages = state.value.messages,
            generating = state.value.generating,
            modelAvailable = state.value.modelAvailable,
            onClose = { navigator.pop() },
            onSend = model::sendMessage,
            onOpenSource = { source ->
                val target = state.value.bookId ?: return@ChatContent
                navigator.push(
                    ReaderScreen(bookId = target, startReaderIndex = source.readerIndex)
                )
            },
            onChooseBook = model::chooseBook,
            onReset = model::reset,
            onDeleteMessage = model::deleteMessage
        )
    }
}
