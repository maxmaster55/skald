/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.book_info

import androidx.compose.runtime.Immutable
import com.skald.core.BottomSheet
import com.skald.core.Dialog
import com.skald.domain.model.file.File
import com.skald.domain.model.library.Book

@Immutable
data class BookInfoState(
    val book: Book = Book.default,

    val file: File? = null,
    val loadingFile: Boolean = true,

    val canResetCover: Boolean = false,

    /**
     * Covers the online sources offered, best guess first.
     *
     * Shown rather than applied. Title matching across Open Library and AniList
     * is good enough to order a list and nowhere near good enough to be trusted
     * alone — it once put a theology cover on a web novel — and the person who
     * owns the book can tell at a glance which one is right.
     */
    val coverCandidates: List<com.skald.data.metadata.BookCandidate> = emptyList(),
    val searchingCovers: Boolean = false,
    val coverSearchFailed: Boolean = false,

    val dialog: Dialog? = null,
    val bottomSheet: BottomSheet? = null,

    // Book metadata search (manual, on-demand — overwrites current info)
    val metadataSearchQueryTitle: String = "",
    val metadataSearchQueryAuthor: String = "",
    val metadataCandidates: List<com.skald.data.metadata.BookCandidate> = emptyList(),
    val searchingMetadata: Boolean = false,
    val metadataSearchFailed: Boolean = false
)