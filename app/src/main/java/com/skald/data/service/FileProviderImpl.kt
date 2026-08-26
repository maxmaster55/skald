/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.service

import android.app.Application
import com.skald.data.model.file.CachedFile
import com.skald.data.model.file.CachedFileCompat
import com.skald.domain.model.library.Book
import com.skald.domain.service.FileProvider
import androidx.core.net.toUri
import java.io.File
import javax.inject.Inject

class FileProviderImpl @Inject constructor(
    private val application: Application
) : FileProvider {

    override fun getFileFromBook(book: Book): Result<CachedFile> = runCatching {
        // Online imports live in the app's own filesDir, which is covered by no
        // persisted SAF permission — the walk below would never find them, so
        // every downloaded book opened as an empty reader. Resolve real files
        // directly; ContentResolver reads file:// URIs fine.
        // canRead(), not just isFile: a book on shared storage exists on disk
        // but is unreadable by path, because this app drops
        // READ_EXTERNAL_STORAGE and reaches such files through the SAF grant
        // the user gave when adding the folder. Accepting it here on existence
        // alone returned a file:// handle that every later canAccess() check
        // rejected — and short-circuited the persisted-permission walk below,
        // which is exactly the lookup that would have worked. The symptom was
        // an imported EPUB that analysed as "No text could be extracted".
        File(book.filePath).takeIf { it.isFile && it.canRead() }?.let { file ->
            return@runCatching CachedFileCompat.fromUri(
                application,
                file.toUri(),
                CachedFileCompat.build(
                    name = file.name,
                    path = file.absolutePath,
                    size = file.length(),
                    lastModified = file.lastModified(),
                    isDirectory = false
                )
            )
        }

        application.contentResolver.persistedUriPermissions.forEach { storage ->
            val storageFile = CachedFileCompat.fromUri(
                application,
                storage.uri
            )

            if (!storageFile.isDirectory) return@forEach
            if (!book.filePath.startsWith(storageFile.path, ignoreCase = true)) return@forEach

            // Match inside the walk callback so the whole library tree is not
            // materialized as a list before the first comparison happens.
            var found: CachedFile? = null
            storageFile.walk(
                forEach = { file ->
                    if (found == null &&
                        book.filePath.equals(file.path, ignoreCase = true)
                    ) {
                        found = file
                    }
                }
            )
            found?.let { return@runCatching it }
        }

        throw NoSuchElementException("Could not find file from book.")
    }

    override fun getStorageFiles(): Result<List<CachedFile>> = runCatching {
        application.contentResolver.persistedUriPermissions.mapNotNull { permission ->
            val storage = CachedFileCompat.fromUri(
                application,
                permission.uri
            )
            if (!storage.isDirectory) return@mapNotNull null

            storage
        }.let { storages ->
            storages.filter { storage ->
                storages.none {
                    it.path != storage.path && storage.path.startsWith(
                        it.path,
                        ignoreCase = true
                    )
                }
            }
        }
    }
}