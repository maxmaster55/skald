/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.core.helpers

import kotlin.coroutines.cancellation.CancellationException

/**
 * [runCatching] that lets cancellation through. Plain runCatching around a
 * suspend call turns a cancelled job into Result.failure, so the caller keeps
 * running and reports "failed" for something the user stopped.
 */
inline fun <T> cancellableCatching(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}
