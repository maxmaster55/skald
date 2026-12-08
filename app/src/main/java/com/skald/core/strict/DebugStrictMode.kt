/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.core.strict

import android.os.StrictMode
import com.skald.BuildConfig

/**
 * StrictMode for debug builds (audit permanent guard 1).
 *
 * Logs disk reads/writes and network on the main thread, plus leaked closeables
 * and cursors, so cold-start regressions like the eager database open show up in
 * logcat (`StrictMode`) during development. Log only: no penaltyDeath, because the
 * app still has known main-thread reads (SharedPreferences, font loading) that are
 * not worth crashing a debug session over. Release builds never call this; R8
 * strips it because [BuildConfig.DEBUG] is a constant false there.
 */
object DebugStrictMode {
    fun install() {
        if (!BuildConfig.DEBUG) return
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectNetwork()
                .detectCustomSlowCalls()
                .penaltyLog()
                .build()
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectLeakedSqlLiteObjects()
                .penaltyLog()
                .build()
        )
    }
}
