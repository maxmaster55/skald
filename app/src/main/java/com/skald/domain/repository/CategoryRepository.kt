/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.repository

import com.skald.domain.model.library.Category

interface CategoryRepository {
    suspend fun addCategory(
        category: Category
    ): Result<Unit>

    suspend fun getCategories(): Result<List<Category>>

    suspend fun updateCategory(
        category: Category
    ): Result<Unit>

    suspend fun updateOrder(
        categories: List<Category>
    ): Result<Unit>

    suspend fun deleteCategory(
        category: Category
    ): Result<Unit>
}