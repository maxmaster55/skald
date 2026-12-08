package com.skald.core.helpers

import kotlin.coroutines.cancellation.CancellationException

/**
 * [runCatching] for suspend code: a cancellation is rethrown so the caller's
 * scope still stops, instead of being reported as a failure.
 */
inline fun <T> suspendRunCatching(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Throwable) {
    Result.failure(failure)
}
