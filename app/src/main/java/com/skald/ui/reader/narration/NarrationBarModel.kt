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

    fun listen(book: Book, text: List<ReaderText>, startIndex: Int) =
        controller.listen(book, text, startIndex)
    fun togglePlayPause() = controller.togglePlayPause()
    fun next() = controller.next()
    fun previous() = controller.previous()
    fun stop() = controller.stop()
    fun setSpeed(speed: Float) = controller.setSpeed(speed)
    fun setSleepTimer(minutes: Int) = controller.setSleepTimer(minutes)
    fun assignVoice(name: String, voiceId: Int) = controller.assignVoice(name, voiceId)
}
