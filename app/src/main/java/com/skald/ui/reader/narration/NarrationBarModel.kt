/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.reader.narration

import androidx.lifecycle.ViewModel
import com.skald.data.tts.playback.CastMember
import com.skald.data.tts.playback.NarrationController
import com.skald.data.tts.playback.NarrationState
import com.skald.domain.model.library.Book
import com.skald.domain.model.reader.ReaderText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Drives the in-reader mini player. All real work lives in the controller. */
@HiltViewModel
class NarrationBarModel @Inject constructor(
    private val controller: NarrationController
) : ViewModel() {

    val state: StateFlow<NarrationState> = controller.state
    val cast: StateFlow<List<CastMember>> = controller.cast

    init {
        // The reader screen opening is the app's best guess that narration is
        // about to be used — warm the engine now so Play doesn't pay for it.
        controller.preload()
    }

    fun listen(book: Book, text: List<ReaderText>, startIndex: Int) =
        controller.listen(book, text, startIndex)
    fun togglePlayPause() = controller.togglePlayPause()
    fun next() = controller.next()
    fun previous() = controller.previous()
    fun stop() = controller.stop()
    fun setSpeed(speed: Float) = controller.setSpeed(speed)

    /**
     * Begin reading aloud at a tapped sentence.
     *
     * When this book is already narrating it just moves the voice, which keeps
     * the tap cheap instead of rebuilding the whole playlist; otherwise —
     * nothing loaded, or another book's session — it starts this book there.
     */
    fun narrateFrom(book: Book, text: List<ReaderText>, readerIndex: Int, charOffset: Int) {
        when (narrateFromAction(state.value, book.id)) {
            NarrateFromAction.SEEK -> controller.seekToText(readerIndex, charOffset)
            NarrateFromAction.LISTEN -> controller.listen(book, text, readerIndex)
        }
    }
    fun setSleepTimer(minutes: Int) = controller.setSleepTimer(minutes)
    fun assignVoice(name: String, voiceId: Int) = controller.assignVoice(name, voiceId)
}

internal enum class NarrateFromAction { SEEK, LISTEN }

/** Seek only inside [bookId]'s own session; paragraph indices mean nothing across books. */
internal fun narrateFromAction(state: NarrationState, bookId: Int): NarrateFromAction =
    if (state.total > 0 && state.bookId == bookId) NarrateFromAction.SEEK else NarrateFromAction.LISTEN
