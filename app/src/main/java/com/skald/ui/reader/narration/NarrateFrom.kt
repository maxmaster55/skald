/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.reader.narration

import androidx.compose.runtime.compositionLocalOf

/**
 * Start (or move) narration at the sentence the reader tapped.
 *
 * Passed through a composition local rather than threaded down as a parameter:
 * the paragraph composable sits four layers below the scaffold that owns the
 * narration model, and every layer in between would otherwise have to carry a
 * callback it does not use.
 *
 * Null means narration is unavailable here, and the gesture is not attached at
 * all — a reader with no narration keeps exactly the gestures it had.
 */
val LocalNarrateFrom = compositionLocalOf<((readerIndex: Int, charOffset: Int) -> Unit)?> { null }
