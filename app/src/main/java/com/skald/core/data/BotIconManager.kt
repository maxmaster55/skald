/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.core.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * The "living" launcher icon, calendar-app style.
 *
 * Android has no API for animating a launcher icon — the moving clock and
 * calendar icons are special cases hardcoded in each OEM's own launcher for
 * its own first-party apps. The only mechanism that works across launchers
 * (EMUI included) is shipping two <activity-alias> launcher entries with
 * different icons and toggling which one is enabled; the system then
 * broadcasts PACKAGE_CHANGED and well-behaved launchers re-render.
 *
 * The two faces of the bot:
 *  - [LauncherWink] (default): right eye as a wink dash — the current icon.
 *  - [LauncherOpen]: both eyes as open capsules.
 *
 * A periodic WorkManager job flips between them hourly. Component enabled
 * settings persist across reboots, so no boot receiver is needed.
 */
object BotIconManager {
    private const val WORK_NAME = "bot_icon_wink_cycle"

    private fun winkComponent(context: Context) = ComponentName(
        context,
        "com.skald.presentation.main.LauncherWink"
    )

    private fun openComponent(context: Context) = ComponentName(
        context,
        "com.skald.presentation.main.LauncherOpen"
    )

    /** True when the launcher currently shows the open-eyed face. */
    fun isOpen(context: Context): Boolean {
        return context.packageManager.getComponentEnabledSetting(
            openComponent(context)
        ) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    }

    /**
     * Swaps the visible face. Always leaves exactly one alias enabled —
     * both disabled would leave the app unlaunchable from the drawer.
     */
    fun setOpen(context: Context, open: Boolean) {
        val pm = context.packageManager
        pm.setComponentEnabledSetting(
            openComponent(context),
            if (open) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP
        )
        pm.setComponentEnabledSetting(
            winkComponent(context),
            if (open) PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )
    }

    /**
     * Idempotently keeps the hourly flip alive. KEEP policy makes repeated
     * calls (every cold start) never reset an already-running schedule.
     *
     * Swallows everything on purpose: some auxiliary processes of this app
     * (the isolated Vulkan runtime) share Application.onCreate but have no
     * WorkManager initializer, and a missing icon animation must never take
     * startup down.
     */
    fun schedule(context: Context) {
        runCatching {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<BotIconWorker>(1, TimeUnit.HOURS)
                    .build()
            )
        }
    }
}

/**
 * Flips the bot's face once per run; scheduled periodically by
 * [BotIconManager.schedule]. Plain CoroutineWorker on purpose: it needs no
 * injection, so it works under WorkManager's default initializer without
 * dragging in Hilt work integration.
 */
class BotIconWorker(
    context: Context,
    parameters: WorkerParameters
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        // The launcher icon follows the user's mascot expression where the
        // two-face system can express it: wink-family faces keep the winking
        // icon, everything else explicit keeps the open-eyed one. Only an
        // unresolved/legacy value falls back to the hourly alternation.
        val entry = dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext,
            BotIconEntryPoint::class.java
        )
        val expression = runCatching {
            entry.dataStore().getNullableData(com.skald.presentation.widget.WidgetMascot.KEY_EXPRESSION)
        }.getOrNull()
        val resolved = expression?.let {
            runCatching { com.skald.presentation.mascot.storedBotState(it) }.getOrNull()
        }
        when (resolved) {
            com.maxmaster.materialmascot.engine.BotState.Happy,
            com.maxmaster.materialmascot.engine.BotState.Love ->
                BotIconManager.setOpen(context, open = false)

            null, com.maxmaster.materialmascot.engine.BotState.Idle ->
                BotIconManager.setOpen(context, !BotIconManager.isOpen(context))

            else -> BotIconManager.setOpen(context, open = true)
        }
        // The widget's time-of-day mood (sleepy at night, awake by day) also
        // rides this hourly heartbeat.
        runCatching { com.skald.presentation.widget.BotWidgetProvider.refresh(context) }
        return Result.success()
    }
}

@dagger.hilt.EntryPoint
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
interface BotIconEntryPoint {
    fun dataStore(): com.skald.data.local.data_store.DataStore
}
