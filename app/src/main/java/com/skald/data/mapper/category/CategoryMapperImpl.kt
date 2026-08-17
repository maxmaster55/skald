/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.mapper.category

import com.skald.data.local.dto.CategoryEntity
import com.skald.domain.model.library.Category
import javax.inject.Inject

class CategoryMapperImpl @Inject constructor() : CategoryMapper {
    override fun toCategoryEntity(category: Category): CategoryEntity {
        return CategoryEntity(
            id = category.id,
            title = category.title,
            order = category.order,
            sortOrder = category.sortOrder,
            sortOrderDescending = category.sortOrderDescending
        )
    }

    override fun toCategory(categoryEntity: CategoryEntity): Category {
        return Category(
            id = categoryEntity.id,
            title = categoryEntity.title,
            order = categoryEntity.order,
            sortOrder = categoryEntity.sortOrder,
            sortOrderDescending = categoryEntity.sortOrderDescending
        )
    }
}