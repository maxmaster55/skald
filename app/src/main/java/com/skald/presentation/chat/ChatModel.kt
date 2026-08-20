/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import com.skald.data.local.dto.ChatMessageEntity
import com.skald.data.local.room.BookDatabase
import com.skald.data.search.NovelRagService
import com.skald.domain.model.analysis.SearchResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject


sealed interface ChatMessage {
    data class User(val text: String) : ChatMessage
    data class Assistant(
        val text: String,
        val sources: List<SearchResult> = emptyList(),
        val answered: Boolean = true
    ) : ChatMessage
}

/** One book the chat can be pointed at. */
data class ChatBook(val id: Int, val title: String)

data class ChatState(
    val books: List<ChatBook> = emptyList(),
    val bookId: Int? = null,
    val bookTitle: String = "",
    val messages: List<ChatMessage> = emptyList(),
    val generating: Boolean = false,
    val modelAvailable: Boolean = false
)


@HiltViewModel
class ChatModel @Inject constructor(
    private val ragService: NovelRagService,
    private val searchBooks: com.skald.domain.use_case.book.SearchBooksUseCase,
    private val database: BookDatabase
) : ViewModel() {

    private val _state = MutableStateFlow(ChatState())
    val state = _state.asStateFlow()

    init {
        // Reached from the navigation bar there is no book in hand, so the
        // library is loaded and the most recently opened one is assumed — that
        // is almost always the book someone means, and the rest are one tap away.
        viewModelScope.launch {
            val books = searchBooks("")
            val chosen = _state.value.bookId ?: books.firstOrNull()?.id
            _state.update { state ->
                state.copy(
                    books = books.map { ChatBook(it.id, it.title) },
                    bookId = chosen,
                    bookTitle = state.bookTitle.ifBlank {
                        books.firstOrNull { it.id == chosen }?.title.orEmpty()
                    },
                    modelAvailable = ragService.isAvailable()
                )
            }
            if (chosen != null) loadHistory(chosen)
        }
    }

    /**
     * Pulls a book's saved conversation off disk once, rather than observing
     * it live — the messages this screen writes are the only thing that can
     * ever change these rows, so a Flow here would just be re-delivering the
     * exact state already held in memory.
     */
    private suspend fun loadHistory(bookId: Int) {
        val saved = database.chatMessageDao.observeForBook(bookId).first()
        _state.update {
            it.copy(
                messages = saved.map { row ->
                    when (row.role) {
                        ChatMessageEntity.ROLE_USER -> ChatMessage.User(row.text)
                        // Sources are deliberately not persisted (see
                        // ChatMessageEntity's doc comment) — a restored answer
                        // carries its text but not the passages that produced it.
                        else -> ChatMessage.Assistant(row.text, answered = row.answered)
                    }
                }
            )
        }
    }

    fun chooseBook(book: ChatBook) {
        // Messages belong to the book they were asked about; carrying them over
        // would leave answers on screen that the new book's text never supported.
        _state.update {
            it.copy(bookId = book.id, bookTitle = book.title, messages = emptyList())
        }
        viewModelScope.launch { loadHistory(book.id) }
    }

    fun sendMessage(text: String) {
        val current = _state.value
        val bookId = current.bookId
        if (bookId == null || text.isBlank() || current.generating) return

        _state.update {
            it.copy(generating = true, messages = it.messages + ChatMessage.User(text))
        }

        viewModelScope.launch {
            try {
                database.chatMessageDao.insert(
                    ChatMessageEntity(
                        bookId = bookId,
                        role = ChatMessageEntity.ROLE_USER,
                        text = text,
                        answered = true,
                        createdAt = System.currentTimeMillis()
                    )
                )

                val answer = ragService.ask(bookId, current.bookTitle, text)
                val newMsg = ChatMessage.Assistant(
                    text = answer.answer,
                    sources = answer.sources,
                    answered = answer.answered
                )

                database.chatMessageDao.insert(
                    ChatMessageEntity(
                        bookId = bookId,
                        role = ChatMessageEntity.ROLE_ASSISTANT,
                        text = answer.answer,
                        answered = answer.answered,
                        createdAt = System.currentTimeMillis()
                    )
                )

                _state.update { it.copy(generating = false, messages = it.messages + newMsg) }
            } catch (e: Exception) {
                _state.update { it.copy(generating = false) }
            }
        }
    }

    fun setBook(bookId: Int, bookTitle: String) {
        _state.update { it.copy(bookId = bookId, bookTitle = bookTitle, messages = emptyList(), generating = false) }
        viewModelScope.launch { loadHistory(bookId) }
    }

    fun reset() {
        _state.update { ChatState() }
    }
}