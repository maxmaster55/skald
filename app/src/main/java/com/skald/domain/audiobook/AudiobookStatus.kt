/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.audiobook

/**
 * The lifecycle of a generated audiobook.
 *
 * Mirrors the string statuses persisted on [com.skald.data.local.dto.AudiobookEntity]
 * so the two never drift. A book with no row at all is simply "not generated".
 */
enum class AudiobookStatus {
    /** Rendering in progress, right now. */
    GENERATING,

    /** Stopped by the user part-way; the run can be resumed from the next chapter. */
    PAUSED,

    /** Every chapter rendered. */
    COMPLETE,

    /** A fatal error — no TTS model, disk full, engine failure. Needs a retry. */
    FAILED
}