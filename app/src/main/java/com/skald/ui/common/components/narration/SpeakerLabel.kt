package com.skald.ui.common.components.narration

import com.skald.domain.tts.narration.Speaker

/** Display name for whoever is speaking the current sentence. */
fun speakerLabel(speaker: Speaker): String = when (speaker) {
    is Speaker.Narrator -> "Narrator"
    is Speaker.UnknownSpeaker -> "Dialogue"
    is Speaker.Character -> speaker.name
}
