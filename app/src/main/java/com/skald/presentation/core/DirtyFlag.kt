/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.core

import java.util.concurrent.atomic.AtomicBoolean

/**
 * "This screen's data changed while it was not shown." Writers [mark] it; the screen
 * [consume]s it when it is next composed and refreshes once, instead of reloading in the
 * background on every write.
 */
class DirtyFlag {
    private val dirty = AtomicBoolean(false)

    fun mark() = dirty.set(true)

    fun consume(): Boolean = dirty.getAndSet(false)
}
