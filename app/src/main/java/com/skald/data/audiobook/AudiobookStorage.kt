/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.audiobook

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Where generated chapters live, and the rules for naming them.
 *
 * App-private external storage (`getExternalFilesDir`) needs no permission, is
 * wiped with the app so we never leave several gigabytes behind uninstalls, and
 * is on the big partition rather than the app's own data directory. One book =
 * one directory; one chapter = one WAV file. Chapter-at-a-time files are what
 * make resume, seeking and deletion tractable — a single giant file would need
 * rewriting just to drop one chapter.
 *
 * A chapter is only ever published by renaming its `.tmp` file to its final
 * name. That rename is the commit point: either the whole chapter is on disk
 * under its final name or it is not, so a process killed mid-chapter can never
 * leave a half-written file that plays as noise.
 */
@Singleton
class AudiobookStorage @Inject constructor(
    @ApplicationContext private val context: Context
) {

    val baseDir: File
        get() = context.getExternalFilesDir(DIR_NAME)
            ?: File(context.filesDir, DIR_NAME)

    fun bookDir(bookId: Int): File = File(baseDir, bookId.toString())

    /** Final name for chapter [chapterIndex], e.g. `chapter-0003.wav`. */
    fun chapterFileName(chapterIndex: Int): String = Companion.chapterFileName(chapterIndex)

    /** The file a finished chapter is published as. */
    fun chapterFile(bookId: Int, chapterIndex: Int): File =
        File(bookDir(bookId), chapterFileName(chapterIndex))

    /** The file a chapter is rendered into before it is published. */
    fun tmpFile(bookId: Int, chapterIndex: Int): File =
        File(bookDir(bookId), tmpFileName(chapterIndex))

    /** Remove the in-progress scratch files for chapters that are not finished. */
    fun cleanIncomplete(bookId: Int) {
        bookDir(bookId).listFiles()?.forEach { file ->
            if (file.name.endsWith(TMP_SUFFIX)) file.delete()
        }
    }

    /** Total bytes of the finished chapter files for [bookId], or 0 when none. */
    fun sizeBytes(bookId: Int): Long =
        bookDir(bookId).listFiles()?.filter { it.name.endsWith(WAV_SUFFIX) }
            ?.sumOf { it.length() } ?: 0L

    /** Permanently remove a book's audiobook and everything it owns. */
    fun deleteBook(bookId: Int) {
        bookDir(bookId).deleteRecursively()
    }

    companion object {
        const val DIR_NAME = "audiobooks"
        const val WAV_SUFFIX = ".wav"
        const val TMP_SUFFIX = ".wav.tmp"
        const val CHAPTER_NAME_FORMAT = "chapter-%04d.wav"
        const val TMP_NAME_FORMAT = "chapter-%04d.wav.tmp"

        /** Final name for chapter [chapterIndex], pure so tests can assert the layout. */
        fun chapterFileName(chapterIndex: Int): String = CHAPTER_NAME_FORMAT.format(chapterIndex)

        /** Scratch name for chapter [chapterIndex], pure so tests can assert the layout. */
        fun tmpFileName(chapterIndex: Int): String = TMP_NAME_FORMAT.format(chapterIndex)
    }
}