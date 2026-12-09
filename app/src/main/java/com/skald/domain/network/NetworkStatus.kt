/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.network

import androidx.compose.runtime.Immutable

/** Whether the phone can reach the internet right now. See docs/state-machines.md. */
@Immutable
sealed interface NetworkStatus {
    /** A default network with validated internet access. */
    data object Online : NetworkStatus

    /** No network, or one without working internet (captive portal, airplane mode). */
    data object Offline : NetworkStatus
}
