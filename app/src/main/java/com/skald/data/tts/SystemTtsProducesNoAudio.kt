/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

/**
 * The device's own TTS engine loads and reports success, but synthesises
 * silence.
 *
 * Some OEM engines (Huawei's HiAI among them) do this for every utterance,
 * which used to surface as a whole book "narrated" inaudibly. Distinct from a
 * generic load failure so callers can fall back to a bundled neural voice
 * rather than just giving up.
 */
class SystemTtsProducesNoAudio(val engineName: String) : IllegalStateException(
    "The device voice ($engineName) produced no audio."
)
