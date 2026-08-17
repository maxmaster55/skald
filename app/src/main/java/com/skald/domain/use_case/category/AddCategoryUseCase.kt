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

private const val TAG = "AddCategory"

class AddCategoryUseCase @Inject constructor(
    private val categoryRepository: CategoryRepository
) {

    suspend operator fun invoke(title: String) {
        logI(TAG, "Inserting [${title}] category.")

        categoryRepository.addCategory(Category(title = title)).fold(
            onSuccess = {
                logI(TAG, "Successfully inserted [${title}] category.")
            },
            onFailure = {
                logE(TAG, "Could not insert [${title}] category with error: ${it.message}")
            }
        )
    }
}