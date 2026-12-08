/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.reader.narration

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.data.tts.TtsPreferences
import com.skald.data.tts.playback.CastMember
import com.skald.data.tts.playback.NarrationController
import com.skald.data.tts.playback.NarrationState
import com.skald.domain.model.library.Book
import com.skald.domain.model.reader.ReaderText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Drives the in-reader mini player. All real work lives in the controller. */
@HiltViewModel
class NarrationBarModel @Inject constructor(
    private val controller: NarrationController,
    ttsPreferences: TtsPreferences
) : ViewModel() {

    val state: StateFlow<NarrationState> = controller.state
    val cast: StateFlow<List<CastMember>> = controller.cast

    /** Default from voice settings, preselected in the sleep-timer dialog. */
    val defaultSleepMinutes: StateFlow<Int> = ttsPreferences.sleepTimerMinutes
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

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
     * When nothing is playing yet this starts a session at that paragraph;
     * when narration is already running it just moves the voice, which keeps
     * the tap cheap instead of rebuilding the whole playlist.
     */
    fun narrateFrom(book: Book, text: List<ReaderText>, readerIndex: Int, charOffset: Int) {
        if (state.value.total > 0) {
            controller.seekToText(readerIndex, charOffset)
        } else {
            controller.listen(book, text, readerIndex)
        }
    }
    fun setSleepTimer(minutes: Int) = controller.setSleepTimer(minutes)
    fun assignVoice(name: String, voiceId: Int) = controller.assignVoice(name, voiceId)
}
