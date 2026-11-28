/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

/** Every way loading, installing or calling a plugin can fail. */
sealed class PluginException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class InvalidManifest(message: String, cause: Throwable? = null) : PluginException(message, cause)

    /** The module does not parse, or imports something its permissions do not grant. */
    class Link(message: String, cause: Throwable? = null) : PluginException(message, cause)

    /** The module broke the ABI (missing export, bad pointer, invalid envelope). */
    class Abi(message: String, cause: Throwable? = null) : PluginException(message, cause)

    class Trap(message: String, cause: Throwable? = null) : PluginException(message, cause)
    class OutOfFuel(val fuel: Long) : PluginException("plugin ran out of fuel ($fuel instructions)")
    class Timeout(val timeoutMs: Long) : PluginException("plugin exceeded its ${timeoutMs} ms time limit")

    /** The plugin answered `{"err": ...}`. */
    class Failed(message: String) : PluginException(message)

    class Install(message: String, cause: Throwable? = null) : PluginException(message, cause)
}
