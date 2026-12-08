/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.audiobook

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

internal val Application.audiobookDataStore: DataStore<Preferences> by preferencesDataStore("audiobook")

/**
 * Playback-only state for generated audiobooks, kept out of the Room schema.
 *
 * The generation schema (status, per-chapter rows, durations) lives in the
 * database; this holds the one thing a media player needs across process
 * deaths: where each book was when it was last stopped. Generation and playback
 * are different concerns, and the listening position must survive a deletion of
 * the audio or a re-generation without touching the generation rows.
 */
@Singleton
class AudiobookPreferences @Inject constructor(
    private val application: Application
) {

    private val store get() = application.audiobookDataStore

    /** Where [bookId] was last paused/stopped, as a chapter index and ms offset. */
    suspend fun position(bookId: Int): AudiobookPosition? {
        val prefs = store.data.first()
        val chapter = prefs[intPreferencesKey(key(bookId, "chapter"))] ?: return null
        return AudiobookPosition(
            chapterIndex = chapter,
            positionMs = prefs[longPreferencesKey(key(bookId, "ms"))] ?: 0L
        )
    }

    suspend fun savePosition(bookId: Int, chapterIndex: Int, positionMs: Long) {
        store.edit { prefs ->
            prefs[intPreferencesKey(key(bookId, "chapter"))] = chapterIndex
            prefs[longPreferencesKey(key(bookId, "ms"))] = positionMs
        }
    }

    /** Playback speed persists per book so the next listen starts as it ended. */
    suspend fun speed(bookId: Int): Float {
        val prefs = store.data.first()
        return prefs[floatPreferencesKey(key(bookId, "speed"))] ?: 1f
    }

    suspend fun saveSpeed(bookId: Int, speed: Float) {
        store.edit { prefs -> prefs[floatPreferencesKey(key(bookId, "speed"))] = speed }
    }

    suspend fun clear(bookId: Int) {
        store.edit { prefs ->
            prefs.remove(intPreferencesKey(key(bookId, "chapter")))
            prefs.remove(longPreferencesKey(key(bookId, "ms")))
            prefs.remove(floatPreferencesKey(key(bookId, "speed")))
        }
    }

    /**
     * The default "chapters ahead" cap offered when starting a new audiobook.
     * 0 means no cap — render the whole book, same as before this existed.
     */
    val defaultBufferChapters: Flow<Int> = store.data.map { it[DEFAULT_BUFFER_CHAPTERS_KEY] ?: 0 }

    suspend fun setDefaultBufferChapters(count: Int) {
        store.edit { prefs -> prefs[DEFAULT_BUFFER_CHAPTERS_KEY] = count.coerceAtLeast(0) }
    }

    private fun key(bookId: Int, suffix: String): String = "book_$bookId:$suffix"

    private companion object {
        val DEFAULT_BUFFER_CHAPTERS_KEY = intPreferencesKey("default_buffer_chapters")
    }
}

/** Where playback stopped: chapter and offset within it, in ms. */
data class AudiobookPosition(val chapterIndex: Int, val positionMs: Long)