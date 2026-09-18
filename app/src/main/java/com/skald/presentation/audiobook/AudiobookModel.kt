/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.audiobook

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.domain.audiobook.AudiobookProgress
import com.skald.domain.audiobook.AudiobookRepository
import com.skald.domain.audiobook.AudiobookVoiceOption
import com.skald.domain.tts.TtsEngineId
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Reports and controls one book's audiobook, on the book info screen.
 *
 * Generation runs in a foreground service that outlives this view model; the
 * model only observes the persisted progress, computes the up-front size
 * estimate and forwards button presses. It must survive a process death, which
 * is exactly why nothing here owns the work.
 */
@HiltViewModel
class AudiobookModel @Inject constructor(
    private val repository: AudiobookRepository
) : ViewModel() {

    private val _progress = MutableStateFlow<AudiobookProgress?>(null)
    val progress: StateFlow<AudiobookProgress?> = _progress.asStateFlow()

    /** False until the first value arrives, so "no audiobook" is not confused with "not loaded". */
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    /** The voice/engine options shown in the picker before generation starts. */
    private val _voiceOptions = MutableStateFlow<List<AudiobookVoiceOption>>(emptyList())
    val voiceOptions: StateFlow<List<AudiobookVoiceOption>> = _voiceOptions.asStateFlow()

    /** Chapter titles for the "start from" picker, shown alongside the voices. */
    private val _chapterTitles = MutableStateFlow<List<String>>(emptyList())
    val chapterTitles: StateFlow<List<String>> = _chapterTitles.asStateFlow()

    /** The default "chapters ahead" cap, offered as the picker's starting value. */
    val defaultBufferChapters: StateFlow<Int> = repository.defaultBufferChapters
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    /** Whether the voice picker sheet should be shown. */
    private val _pickingVoice = MutableStateFlow(false)
    val pickingVoice: StateFlow<Boolean> = _pickingVoice.asStateFlow()

    private val _measuring = MutableStateFlow(false)
    val measuring: StateFlow<Boolean> = _measuring.asStateFlow()

    private val _deleting = MutableStateFlow(false)
    val deleting: StateFlow<Boolean> = _deleting.asStateFlow()

    val playback: StateFlow<com.skald.domain.audiobook.AudiobookPlaybackState>
        get() = repository.playback

    private var bookId: Int = -1
    private var progressJob: Job? = null

    fun init(bookId: Int) {
        if (this.bookId == bookId) return
        this.bookId = bookId
        progressJob?.cancel()
        _progress.value = null
        _loaded.value = false
        progressJob = viewModelScope.launch(Dispatchers.Default) {
            repository.observeProgress(bookId).collectLatest { progress ->
                _progress.value = progress
                _loaded.value = true
            }
        }
    }

    /** Open the voice/engine picker, loading a per-book time estimate for each option. */
    fun measure() {
        if (bookId == -1 || _measuring.value) return
        _measuring.value = true
        _pickingVoice.value = true
        viewModelScope.launch(Dispatchers.Default) {
            _voiceOptions.value = repository.voiceOptions(bookId)
            _chapterTitles.value = repository.chapterTitles(bookId)
            _measuring.value = false
        }
    }

    /** The user picked a voice/engine (and a start/end chapter/buffer) in the sheet. */
    fun selectVoice(engineId: TtsEngineId, startChapterIndex: Int = 0, endChapterIndex: Int = -1, bufferChapters: Int = 0) {
        if (bookId == -1) return
        repository.requestGeneration(bookId, engineId, startChapterIndex, endChapterIndex, bufferChapters)
        _pickingVoice.value = false
    }

    /** Live-adjust how far ahead of playback generation stays, from the card/player. */
    fun setBufferChapters(count: Int) {
        if (bookId == -1) return
        viewModelScope.launch(Dispatchers.IO) { repository.setBufferChapters(bookId, count) }
    }

    fun dismissVoicePicker() {
        _pickingVoice.value = false
    }

    fun resume() {
        if (bookId == -1) return
        repository.requestGeneration(bookId)
    }

    fun retry() {
        if (bookId == -1) return
        repository.requestGeneration(bookId)
    }

    fun cancel() {
        if (bookId == -1) return
        repository.cancelGeneration(bookId)
    }

    fun delete() {
        if (bookId == -1 || _deleting.value) return
        _deleting.value = true
        viewModelScope.launch(Dispatchers.IO) {
            repository.delete(bookId)
            _deleting.value = false
        }
    }

    fun play() {
        if (bookId == -1) return
        repository.play(bookId)
    }

    /**
     * What both the "Listen" hero action and the card's play button actually
     * want: resume/pause if this book is already loaded into the player,
     * otherwise load and start it. Calling [togglePlayPause] alone on a first
     * tap is a no-op, since there is no [com.skald.data.audiobook.AudiobookPlayer]
     * media source yet.
     */
    fun playOrToggle() {
        if (bookId == -1) return
        val current = repository.playback.value
        if (current.isActive && current.bookId == bookId) repository.togglePlayPause()
        else repository.play(bookId)
    }

    fun togglePlayPause() = repository.togglePlayPause()
    fun nextChapter() = repository.nextChapter()
    fun previousChapter() = repository.previousChapter()
    fun stopPlayback() = repository.stopPlayback()
}