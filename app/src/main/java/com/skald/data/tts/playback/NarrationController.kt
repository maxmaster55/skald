/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts.playback

import com.skald.data.tts.TtsModelBroken
import com.skald.core.helpers.suspendRunCatching
import com.skald.R
import com.skald.data.service.ForegroundServiceStarter
import android.app.Application
import android.content.Intent
import com.skald.domain.model.library.Book
import com.skald.domain.model.reader.ReaderText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The one entry point the rest of the app uses to start and steer narration.
 *
 * It hides the split between the [NarrationSession] (which holds the audio and
 * state) and the [NarrationService] (which keeps it alive in the background):
 * callers just say "read this book from here" and observe [state] and [cast].
 */
@Singleton
class NarrationController @Inject constructor(
    private val application: Application,
    private val session: NarrationSession
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val state: StateFlow<NarrationState> get() = session.state
    val cast: StateFlow<List<CastMember>> get() = session.cast

    /**
     * Begin reading [readerText] aloud from the block at [startIndex]. Brings up
     * the foreground service first so audio survives the app being backgrounded,
     * then loads the engine and starts playback (which may take a second or two).
     */
    fun listen(book: Book, readerText: List<ReaderText>, startIndex: Int) {
        val started = ForegroundServiceStarter.start(
            application,
            Intent(application, NarrationService::class.java)
        )
        if (!started) {
            session.setError(application.getString(R.string.error_foreground_start_refused))
            return
        }
        scope.launch {
            suspendRunCatching { session.start(book, readerText, startIndex) }
                .onFailure { exception ->
                    val message = if (exception is TtsModelBroken) {
                        application.getString(R.string.error_tts_model_broken, exception.model.displayName)
                    } else {
                        "Failed to start narration: ${exception.message}"
                    }
                    session.setError(message)
                }
        }
    }

    /** See [NarrationSession.preload]. */
    fun preload() = session.preload()

    fun togglePlayPause() = session.togglePlayPause()
    fun next() = session.next()
    fun previous() = session.previous()
    fun seekTo(index: Int) = session.seekTo(index)
    fun seekToMs(positionMs: Long) = session.seekToMs(positionMs)
    fun nextChapter() = session.nextChapter()
    fun previousChapter() = session.previousChapter()
    fun seekToChapter(chapterIndex: Int) = session.seekToChapter(chapterIndex)

    /** Start reading at the sentence the user tapped in the reader. */
    fun seekToText(readerIndex: Int, charOffset: Int) =
        session.seekToText(readerIndex, charOffset)
    fun setSpeed(speed: Float) = session.setSpeed(speed)
    fun assignVoice(name: String, voiceId: Int) = session.assignVoice(name, voiceId)

    /** Arm or cancel (minutes = 0) the sleep timer, handled by the service. */
    fun setSleepTimer(minutes: Int) {
        application.startService(
            Intent(application, NarrationService::class.java)
                .setAction(NarrationService.ACTION_SLEEP)
                .putExtra(NarrationService.EXTRA_SLEEP_MINUTES, minutes)
        )
    }

    fun stop() {
        session.stop()
        application.startService(
            Intent(application, NarrationService::class.java)
                .setAction(NarrationService.ACTION_STOP)
        )
    }
}
