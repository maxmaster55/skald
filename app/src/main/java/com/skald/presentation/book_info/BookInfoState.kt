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

    val dialog: Dialog? = null,
    val bottomSheet: BottomSheet? = null
)