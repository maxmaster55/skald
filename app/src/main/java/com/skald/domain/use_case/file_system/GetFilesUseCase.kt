/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.use_case.file_system

import com.skald.core.helpers.compareByWithOrder
import com.skald.core.log.logE
import com.skald.core.log.logI
import com.skald.data.settings.SettingsManager
import com.skald.domain.model.file.File
import com.skald.domain.repository.FileSystemRepository
import com.skald.presentation.browse.model.BrowseSortOrder
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

private const val TAG = "GetFiles"

class GetFilesUseCase @Inject constructor(
    private val fileSystemRepository: FileSystemRepository,
    private val settings: SettingsManager
) {

    suspend operator fun invoke(query: String = ""): List<File> {
        logI(TAG, "Searching for files with query: \"$query\".")

        fun List<File>.filterFiles(): List<File> {
            return if (settings.browseIncludedFilterItems.lastValue.isEmpty()) this
            else filter { file ->
                settings.browseIncludedFilterItems.lastValue.any { extension ->
                    file.path.endsWith(
                        extension, ignoreCase = true
                    )
                }
            }
        }

        fun List<File>.sortFiles(): List<File> {
            return sortedWith(
                compareByWithOrder(settings.browseSortOrderDescending.lastValue) { file ->
                    when (settings.browseSortOrder.lastValue) {
                        BrowseSortOrder.NAME -> file.name.trim()

                        BrowseSortOrder.FILE_FORMAT -> file.path
                            .substringAfterLast(".")
                            .lowercase()
                            .trimEnd()

                        BrowseSortOrder.FILE_SIZE -> file.size

                        else -> file.lastModified
                    }
                }
            )
        }

        return try {
            fileSystemRepository.searchFiles(query)
                .getOrThrow()
                .filterFiles()
                .sortFiles()
                .also { files ->
                    logI(TAG, "Successfully found [${files.size}] files.")
                }
        } catch (cancelled: CancellationException) {
            // A newer search/refresh superseded this one. Cancellation is control
            // flow, not a failed scan, and must reach BrowseModel so stale results
            // never replace the current list.
            throw cancelled
        } catch (error: Throwable) {
            logE(TAG, "Could not find files with error: ${error.message}")
            throw error
        }
    }
}
