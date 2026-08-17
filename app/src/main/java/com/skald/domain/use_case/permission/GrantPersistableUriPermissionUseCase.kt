/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.use_case.permission

import com.skald.core.log.logE
import com.skald.core.log.logI
import com.skald.domain.repository.PermissionRepository
import javax.inject.Inject

private const val TAG = "GrantUriPermission"

class GrantPersistableUriPermissionUseCase @Inject constructor(
    private val permissionRepository: PermissionRepository
) {

    suspend operator fun invoke(uri: String) {
        logI(TAG, "Granting persistable URI permission to \"$uri\".")

        permissionRepository.grantPersistableUriPermission(uri).fold(
            onSuccess = {
                logI(TAG, "Successfully granted persistable URI permission to \"$uri\".")
            },
            onFailure = {
                logE(
                    TAG,
                    "Could not grant persistable URI permission to \"$uri\" with error: ${it.message}."
                )
            }
        )
    }
}