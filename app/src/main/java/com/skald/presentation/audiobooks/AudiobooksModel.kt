/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.audiobooks

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.data.audiobook.AudiobookGenerationService
import com.skald.data.local.room.AudiobookLibraryRow
import com.skald.data.local.room.BookDatabase
import com.skald.domain.audiobook.AudiobookPlaybackState
import com.skald.domain.audiobook.AudiobookRepository
import com.skald.domain.audiobook.AudiobookStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

@Immutable
data class AudiobookShelfItem(
    val bookId: Int,
    val title: String,
    val author: String,
    val coverUri: Uri?,
    val status: AudiobookStatus,
    val fraction: Float,
    val completedChapters: Int,
    val chapterCount: Int,
    val durationMs: Long,
    val error: String?
) {
    val hasPlayableAudio: Boolean get() = completedChapters > 0
    val percent: Int get() = (fraction * 100).toInt().coerceIn(0, 100)
}

@Immutable
data class AudiobooksState(
    val loaded: Boolean = false,
    val items: List<AudiobookShelfItem> = emptyList(),
    val playback: AudiobookPlaybackState = AudiobookPlaybackState()
)

/** Real persisted audiobook work and generated playback behind one tab. */
@HiltViewModel
class AudiobooksModel @Inject constructor(
    database: BookDatabase,
    private val repository: AudiobookRepository
) : ViewModel() {

    val state: StateFlow<AudiobooksState> = combine(
        database.audiobookDao.observeLibrary(),
        AudiobookGenerationService.active,
        repository.playback
    ) { rows, live, playback ->
        AudiobooksState(
            loaded = true,
            items = rows.map { row -> row.toShelfItem(live?.takeIf { it.bookId == row.bookId }) },
            playback = playback
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AudiobooksState()
    )

    fun playOrToggle(bookId: Int) {
        val playing = repository.playback.value
        if (playing.isActive && playing.bookId == bookId) repository.togglePlayPause()
        else repository.play(bookId)
    }

    fun resumeGeneration(bookId: Int) = repository.requestGeneration(bookId)

    fun previousChapter() = repository.previousChapter()

    fun nextChapter() = repository.nextChapter()

    private fun AudiobookLibraryRow.toShelfItem(
        live: com.skald.domain.audiobook.AudiobookProgress?
    ): AudiobookShelfItem {
        val persistedStatus = runCatching { AudiobookStatus.valueOf(status) }
            .getOrDefault(AudiobookStatus.FAILED)
        val refinesPersisted = live?.status == AudiobookStatus.GENERATING &&
            persistedStatus == AudiobookStatus.GENERATING
        val refinedFraction = if (refinesPersisted) live?.fraction ?: progress else progress
        return AudiobookShelfItem(
            bookId = bookId,
            title = title,
            author = author,
            coverUri = coverUri?.takeIf(String::isNotBlank)?.let(Uri::parse),
            status = persistedStatus,
            fraction = refinedFraction.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f,
            completedChapters = if (refinesPersisted) {
                live?.completedChapters ?: completedChapters
            } else {
                completedChapters
            },
            chapterCount = if (refinesPersisted) live?.chapterCount ?: chapterCount else chapterCount,
            durationMs = durationMs,
            error = error
        )
    }
}
