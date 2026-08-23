/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.dto

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverters
import com.skald.data.converter.CategoryConverter
import com.skald.data.converter.StringListConverter

@Entity
@TypeConverters(CategoryConverter::class, StringListConverter::class)
data class BookEntity(
    @PrimaryKey(true) val id: Int = 0,
    val title: String,
    val author: String,
    val description: String?,
    val filePath: String,
    val scrollIndex: Int,
    val scrollOffset: Int,
    val progress: Float,
    val image: String? = null,
    @ColumnInfo(defaultValue = "[]") val categories: List<Int>,
    // Genre labels detected by the analysis pipeline (e.g. "Science Fiction"),
    // stored as a JSON string array. Feeds online-catalog recommendations.
    @ColumnInfo(defaultValue = "[]") val genres: List<String> = emptyList()
)