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

/** One book the chat can be pointed at. */
data class ChatBook(val id: Int, val title: String)

data class ChatState(
    val books: List<ChatBook> = emptyList(),
    val bookId: Int? = null,
    val bookTitle: String = "",
    val messages: List<ChatMessage> = emptyList(),
    val turn: AskTurn = AskTurn.Idle,
    val model: AnswerModel = AnswerModel.Checking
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
                    model = if (ragService.isAvailable()) AnswerModel.Installed else AnswerModel.Missing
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
                turn = AskMachine.reduce(it.turn, AskEvent.Abandon).state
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

    fun sendMessage(text: String) {
        val bookId = _state.value.bookId ?: return
        // Claimed synchronously through the reducer, before any database work,
        // so rapid taps cannot enqueue duplicate questions.
        val effects = dispatch(AskEvent.Send(text))
        if (effects.isEmpty()) return
        generationJob = viewModelScope.launch {
            answer(bookId, text) {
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
            }
        }
    }

    /** Re-asks the question whose answer stopped halfway; it is already in the thread. */
    fun retry() {
        val bookId = _state.value.bookId ?: return
        dispatch(AskEvent.Retry).forEach { effect ->
            when (effect) {
                is AskEffect.Ask -> generationJob = viewModelScope.launch { answer(bookId, effect.question) }
            }
        }
    }

    private fun dispatch(event: AskEvent): List<AskEffect> {
        var effects = emptyList<AskEffect>()
        _state.update { state ->
            val next = AskMachine.reduce(state.turn, event)
            effects = next.effects
            state.copy(turn = next.state)
        }
        return effects
    }

    /** [recordQuestion] runs inside the same guard, so a failed write is an Error too. */
    private suspend fun answer(bookId: Int, question: String, recordQuestion: suspend () -> Unit = {}) {
        val mascotToken = mascotStatus.begin(MascotOperation.CHAT)
        try {
            recordQuestion()
            val answer = ragService.ask(bookId, _state.value.bookTitle, question)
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
                    turn = AskMachine.reduce(state.turn, AskEvent.Answered).state,
                    messages = state.messages + newMsg.copy(id = assistantId)
                )
            }
            mascotStatus.success(mascotToken)
        } catch (e: CancellationException) {
            mascotStatus.cancel(mascotToken)
            throw e
        } catch (e: Exception) {
            mascotStatus.error(mascotToken)
            // Shown as the Error state with the raw text behind Details.
            val message = e.message ?: e::class.java.name
            _state.update { state ->
                if (state.bookId != bookId) state
                else state.copy(turn = AskMachine.reduce(state.turn, AskEvent.Failed(message)).state)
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
                if (state.bookId == bookId) state.copy(messages = emptyList(), turn = AskTurn.Idle)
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
