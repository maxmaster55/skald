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
 * A periodic WorkManager job flips between them at Android's shortest
 * supported periodic interval. Component enabled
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
     *
     * Synchronized because two callers can race (the periodic worker vs a
     * settings-driven refresh): interleaved enable/disable pairs could
     * otherwise disable BOTH aliases. The final verification re-applies the
     * swap if PackageManager's stored state drifted mid-flight.
     */
    @Synchronized
    fun setOpen(context: Context, open: Boolean) {
        val pm = context.packageManager
        val target = if (open) openComponent(context) else winkComponent(context)
        val inactive = if (open) winkComponent(context) else openComponent(context)
        repeat(2) {
            if (
                pm.getComponentEnabledSetting(target) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED &&
                pm.getComponentEnabledSetting(inactive) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            ) return

            // Enable the destination first. There is never a moment where both
            // launcher aliases are disabled, even if the process is interrupted.
            pm.setComponentEnabledSetting(
                target,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            pm.setComponentEnabledSetting(
                inactive,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        }
    }

    /**
     * Idempotently keeps the icon flip alive. UPDATE also migrates installs
     * that still have the older hourly request to the 15-minute platform
     * minimum without creating a second worker.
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
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<BotIconWorker>(15, TimeUnit.MINUTES)
                    .build()
            )
        }
    }

    /** Apply customization immediately after its DataStore write completes. */
    suspend fun customizationChanged(
        context: Context,
        dataStore: com.skald.data.local.data_store.DataStore,
        changedKey: String
    ) {
        val look = com.skald.presentation.widget.WidgetMascot.resolve(dataStore)
        val desired = preferredOpen(look.state)
        // NEVER swap launcher aliases while our own task is foregrounded:
        // disabling the alias a live task was launched from makes skins like
        // EMUI tear down that task instantly (app "exits", gone from
        // recents, no crash). Defer to the periodic worker instead - it runs
        // in the background where the flip is invisible.
        if (desired != isOpen(context) && !flipSafeNow(context)) return
        setOpen(context, desired)
    }

    private fun isAppForeground(context: Context): Boolean {
        val am =
            context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                ?: return false
        return am.runningAppProcesses?.any {
            it.pid == android.os.Process.myPid() &&
                it.importance <=
                android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE
        } == true
    }

    /**
     * True when a launcher-alias swap is safe right now. EMUI (and similar
     * skins) tear down a foregrounded task whose launching alias gets
     * disabled — the user sees the app "exit without a trace". The periodic
     * worker can fire mid-use, so every flip path must defer while
     * foregrounded, not just the settings-driven one.
     */
    fun flipSafeNow(context: Context): Boolean = !isAppForeground(context)

    private fun preferredOpen(state: com.maxmaster.materialmascot.engine.BotState): Boolean =
        when (state) {
            com.maxmaster.materialmascot.engine.BotState.Happy,
            com.maxmaster.materialmascot.engine.BotState.Love -> false
            else -> true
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
        val entry = dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext,
            BotIconEntryPoint::class.java
        )
        val look = com.skald.presentation.widget.WidgetMascot.resolve(entry.dataStore())
        if (look.enabled && look.motion) {
            // The 15-minute beat lands whenever it likes, including mid-use.
            // Flipping then kills the foreground task on EMUI (see
            // [BotIconManager.flipSafeNow]) — skip this beat; the next one
            // runs while backgrounded and applies the flip invisibly.
            if (BotIconManager.flipSafeNow(context)) {
                BotIconManager.setOpen(context, !BotIconManager.isOpen(context))
            }
        } else {
            BotIconManager.customizationChanged(
                context,
                entry.dataStore(),
                com.skald.presentation.widget.WidgetMascot.KEY_MOTION.name
            )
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
