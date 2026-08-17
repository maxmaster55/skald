/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.use_case.category

import com.skald.core.log.logE
import com.skald.core.log.logI
import com.skald.domain.model.library.Category
import com.skald.domain.repository.CategoryRepository
import javax.inject.Inject

private const val TAG = "GetCategories"

class GetCategoriesUseCase @Inject constructor(
    private val categoryRepository: CategoryRepository
) {

    suspend operator fun invoke(): List<Category> {
        logI(TAG, "Getting all categories.")

        return categoryRepository.getCategories().fold(
            onSuccess = {
                logI(TAG, "Successfully got [${it.size}] categories.")
                it
            },
            onFailure = {
                logE(TAG, "Could not get categories with error: ${it.message}")
                emptyList()
            }
        )
    }
}