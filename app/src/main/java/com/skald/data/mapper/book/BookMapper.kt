/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.mapper.book

import com.skald.data.local.dto.BookEntity
import com.skald.domain.model.library.Book

interface BookMapper {
    fun toBookEntity(book: Book): BookEntity
    fun toBook(bookEntity: BookEntity): Book
}