/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.use_case.category

import com.skald.core.log.logI
import com.skald.domain.model.library.Category
import com.skald.domain.repository.CategoryRepository
import javax.inject.Inject

private const val TAG = "UpdateCategory"

class UpdateCategoryUseCase @Inject constructor(
    private val categoryRepository: CategoryRepository
) {

    suspend operator fun invoke(category: Category) {
        logI(TAG, "Updating category [${category.id}].")

        categoryRepository.updateCategory(category).fold(
            onSuccess = {
                logI(TAG, "Successfully updated [${category.id}].")
            },
            onFailure = {
                logI(TAG, "Could not update [${category.id}] with error: ${it.message}")
            }
        )
    }
}