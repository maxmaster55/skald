/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.core.crash

import android.content.Context
import android.content.Intent
import android.os.Process
import com.skald.core.log.logE
import com.skald.presentation.crash.CrashActivity
import kotlin.system.exitProcess

private const val TAG = "CrashHandler"

class CrashHandler(
    private val context: Context
) : Thread.UncaughtExceptionHandler {

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        val crashLog = throwable.stackTraceToString()

        logE(TAG, crashLog)
        // A failed save must not swallow the crash flow: show the activity
        // anyway. (The old early-return left the process in a dead-but-alive
        // limbo with no UI and no kill.)
        if (!CrashUtils.saveCrashLog(context, crashLog)) {
            logE(TAG, "Could not persist the crash log to disk.")
        }

        val intent = Intent(context, CrashActivity::class.java).apply {
            // NEW_TASK without CLEAR_TASK: clearing the task erased every
            // entry of this app from recents, which read as "the app just
            // vanished" instead of "it crashed".
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)

        Process.killProcess(Process.myPid())
        exitProcess(1)
    }
}