/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.book_info

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import com.skald.domain.audiobook.AudiobookRepository
import com.skald.domain.model.reader.ReaderText
import com.skald.domain.repository.BookRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * Packs a book's text (and any already-rendered audiobook chapters) into a
 * standard Android share sheet, so it can reach a device with no app store —
 * a basic phone with Bluetooth or a cable — as plain files it can already
 * open: `.txt` is readable by any file browser, `.wav` by any music player.
 */
@HiltViewModel
class ExportModel @Inject constructor(
    private val application: Application,
    private val bookRepository: BookRepository,
    private val audiobookRepository: AudiobookRepository
) : ViewModel() {

    /** Null when the book has neither text nor a rendered audiobook to send. */
    suspend fun buildExportIntent(bookId: Int): Intent? = withContext(Dispatchers.IO) {
        val book = bookRepository.getBook(bookId).getOrNull()
        val text = bookRepository.getText(bookId).getOrNull().orEmpty()
        val safeTitle = (book?.title ?: "book")
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .ifBlank { "book" }

        val uris = ArrayList<Uri>()

        if (text.isNotEmpty()) {
            val exportDir = File(application.cacheDir, "export").apply { mkdirs() }
            val txtFile = File(exportDir, "$safeTitle.txt")
            txtFile.bufferedWriter().use { writer ->
                text.forEach { item ->
                    when (item) {
                        is ReaderText.Chapter -> writer.write("\n${item.title}\n\n")
                        is ReaderText.Text -> writer.write(item.line.text + "\n")
                        else -> {}
                    }
                }
            }
            uris += fileUri(txtFile)
        }

        audiobookRepository.completedChapterFiles(bookId).forEach { file ->
            if (file.isFile) uris += fileUri(file)
        }

        if (uris.isEmpty()) return@withContext null

        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun fileUri(file: File): Uri =
        FileProvider.getUriForFile(application, "${application.packageName}.fileprovider", file)
}
