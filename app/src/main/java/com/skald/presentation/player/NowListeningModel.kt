/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.player

import androidx.lifecycle.ViewModel
import com.skald.data.tts.playback.NarrationController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class NowListeningModel @Inject constructor(
    private val narration: NarrationController
) : ViewModel() {
    val state = narration.state
    fun togglePlayPause() = narration.togglePlayPause()
}
