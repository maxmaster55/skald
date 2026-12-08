/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.core

/**
 * The result of one pure `reduce(state, event)` step: the next state plus the
 * side effects the view model must run for it. Reducers never do I/O; the view
 * model executes [effects] and feeds their outcomes back in as new events.
 */
data class Transition<out S, out F>(
    val state: S,
    val effects: List<F> = emptyList()
)

fun <S> S.stay(): Transition<S, Nothing> = Transition(this)
