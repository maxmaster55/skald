/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.llm

/**
 * The Messenger protocol between the main process and [VulkanIsolateService].
 *
 * Declared once and shared, rather than duplicated as private constants in
 * both [VulkanIsolateService] and [IsolatedVulkanGenerator] — two private
 * copies of the same magic numbers is how they drift, and Kotlin cannot
 * enforce that a `private const val` inside one class body is even visible
 * to the other side of the same IPC call.
 */
internal object VulkanIsolateIpc {
    const val MSG_PROBE_VULKAN = 1
    const val MSG_GENERATE = 2
    const val MSG_SHUTDOWN = 3
    /** Runs LlamaJni.nativeProbeBackends()/nativeBackendInfo() inside the isolate. */
    const val MSG_PROBE_BACKENDS = 4
    /** Load a model with GPU layers and return an opaque handle. */
    const val MSG_LOAD = 5
    /** Free a previously loaded handle. */
    const val MSG_FREE = 6
    /** Generate using a previously loaded handle. */
    const val MSG_GENERATE_WITH_HANDLE = 7
    /** Embed text using a previously loaded handle. */
    const val MSG_EMBED_WITH_HANDLE = 8
    /** Score labelled options in one forward pass using a previously loaded handle. */
    const val MSG_DECIDE_WITH_HANDLE = 9

    const val REPLY_PROBE_RESULT = 101
    const val REPLY_GENERATE_RESULT = 102
    const val REPLY_ERROR = 103
    const val REPLY_PROBE_BACKENDS_RESULT = 104
    const val REPLY_LOAD_RESULT = 105
    const val REPLY_FREE_RESULT = 106
    const val REPLY_EMBED_RESULT = 107
    const val REPLY_DECIDE_RESULT = 108

    const val TAG = "VulkanIsolate"
}
