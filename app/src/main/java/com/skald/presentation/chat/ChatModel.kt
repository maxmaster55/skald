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
import com.skald.presentation.mascot.MascotOperation
import com.skald.presentation.mascot.MascotStatusController
import com.skald.domain.model.analysis.SearchResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import javax.inject.Inject


sealed interface ChatMessage {
    val id: Long
    data class User(val text: String, override val id: Long = 0) : ChatMessage
    data class Assistant(
        val text: String,
        val sources: List<SearchResult> = emptyList(),
        val answered: Boolean = true,
        override val id: Long = 0
    ) : ChatMessage
}

/** Shown in place of a reply when answering threw; plain text like the RAG fallbacks. */
private const val ANSWER_FAILED = "Something went wrong while answering. Please try again."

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
    private val database: BookDatabase,
    private val mascotStatus: MascotStatusController
) : ViewModel() {

    private val _state = MutableStateFlow(ChatState())
    val state = _state.asStateFlow()
    private var generationJob: Job? = null
    private var historyJob: Job? = null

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
            if (chosen != null) requestHistory(chosen)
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
        currentCoroutineContext().ensureActive()
        _state.update { state ->
            if (state.bookId != bookId) return@update state
            state.copy(
                messages = saved.map { row ->
                    when (row.role) {
                        ChatMessageEntity.ROLE_USER -> ChatMessage.User(row.text, row.id)
                        else -> ChatMessage.Assistant(row.text, answered = row.answered, id = row.id)
                    }
                }
            )
        }
    }

    private fun requestHistory(bookId: Int) {
        historyJob?.cancel()
        historyJob = viewModelScope.launch { loadHistory(bookId) }
    }

    private fun switchBook(bookId: Int, bookTitle: String) {
        val activeGeneration = generationJob
        generationJob = null
        historyJob?.cancel()
        _state.update {
            it.copy(
                bookId = bookId,
                bookTitle = bookTitle,
                messages = emptyList(),
                generating = false
            )
        }
        historyJob = viewModelScope.launch {
            activeGeneration?.cancelAndJoin()
            loadHistory(bookId)
        }
    }

    fun chooseBook(book: ChatBook) {
        switchBook(book.id, book.title)
    }

    /**
     * Re-reads whether a question-answering model is usable.
     *
     * Checked when the screen comes back into view, not only once when this
     * model was created: picking or downloading a model in AI settings and
     * returning here used to leave the "no model" banner up until the app was
     * restarted, as if the choice had not taken.
     */
    fun refreshModelAvailability() {
        viewModelScope.launch {
            val available = withContext(Dispatchers.IO) { ragService.isAvailable() }
            _state.update { it.copy(modelAvailable = available) }
        }
    }

    fun sendMessage(text: String) {
        val current = _state.value
        val bookId = current.bookId
        if (bookId == null || text.isBlank() || current.generating) return
        refreshModelAvailability()

        // Claim the generating slot synchronously, before any database work is
        // launched, so rapid taps cannot enqueue duplicate questions.
        _state.update { it.copy(generating = true) }
        val mascotToken = mascotStatus.begin(MascotOperation.CHAT)
        generationJob = viewModelScope.launch {
            try {
                val userId = database.chatMessageDao.insert(
                    ChatMessageEntity(
                        bookId = bookId,
                        role = ChatMessageEntity.ROLE_USER,
                        text = text,
                        answered = true,
                        createdAt = System.currentTimeMillis()
                    )
                )
                currentCoroutineContext().ensureActive()
                _state.update { state ->
                    if (state.bookId != bookId) state
                    else state.copy(messages = state.messages + ChatMessage.User(text, userId))
                }

                val answer = ragService.ask(bookId, current.bookTitle, text)
                val newMsg = ChatMessage.Assistant(
                    text = answer.answer,
                    sources = answer.sources,
                    answered = answer.answered
                )

                val assistantId = database.chatMessageDao.insert(
                    ChatMessageEntity(
                        bookId = bookId,
                        role = ChatMessageEntity.ROLE_ASSISTANT,
                        text = answer.answer,
                        answered = answer.answered,
                        createdAt = System.currentTimeMillis()
                    )
                )

                currentCoroutineContext().ensureActive()
                _state.update { state ->
                    if (state.bookId != bookId) state
                    else state.copy(
                        generating = false,
                        messages = state.messages + newMsg.copy(id = assistantId)
                    )
                }
                mascotStatus.success(mascotToken)
            } catch (e: CancellationException) {
                mascotStatus.cancel(mascotToken)
                throw e
            } catch (e: Exception) {
                mascotStatus.error(mascotToken)
                // The question is already on screen and in the database; without
                // a reply it looked ignored. Shown but not persisted, so a
                // transient failure does not become part of the saved history.
                _state.update { state ->
                    if (state.bookId == bookId) {
                        state.copy(
                            generating = false,
                            messages = state.messages + ChatMessage.Assistant(
                                text = ANSWER_FAILED,
                                answered = false
                            )
                        )
                    } else state
                }
            } finally {
                if (generationJob === kotlinx.coroutines.currentCoroutineContext()[Job]) {
                    generationJob = null
                    _state.update { it.copy(generating = false) }
                }
            }
        }
    }

    fun setBook(bookId: Int, bookTitle: String) {
        switchBook(bookId, bookTitle)
    }

    fun reset() {
        val bookId = _state.value.bookId ?: return
        val activeGeneration = generationJob
        generationJob = null
        val activeHistory = historyJob
        historyJob = null
        viewModelScope.launch {
            activeGeneration?.cancelAndJoin()
            activeHistory?.cancelAndJoin()
            database.chatMessageDao.deleteForBook(bookId)
            _state.update { state ->
                if (state.bookId == bookId) state.copy(messages = emptyList(), generating = false)
                else state
            }
        }
    }

    fun deleteMessage(message: ChatMessage) {
        viewModelScope.launch {
            if (message.id > 0) database.chatMessageDao.deleteById(message.id)
            _state.update { current -> current.copy(messages = current.messages.filterNot { it == message }) }
        }
    }
}
