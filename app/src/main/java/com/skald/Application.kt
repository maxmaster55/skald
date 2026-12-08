/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.skald.data.llm.warmUpAccelerators
import com.skald.data.llm.LlamaJni
import com.skald.data.tts.TtsPreferences
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import com.skald.core.crash.CrashHandler
import com.skald.core.data.BotIconManager

@HiltAndroidApp
class Application : Application(), ImageLoaderFactory {
    /**
     * Outlives every screen, unlike a ViewModel's scope — this is for work that
     * has nothing to do with any one UI and should not stop just because the
     * user navigated away from whichever screen happened to trigger it.
     */
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        // First, so it also sees Hilt's component setup in super.onCreate().
        com.skald.core.strict.DebugStrictMode.install()
        super.onCreate()
        com.skald.data.source.SourceKeys.init(this)
        Thread.setDefaultUncaughtExceptionHandler(CrashHandler(this))
        // Fire-and-forget, as early as possible: by the time anything asks
        // LlamaJni.workingAccelerators() the answer is normally already
        // cached. See the doc comment on warmUpAccelerators for why this
        // cannot happen lazily on whichever thread asks first any more.
        applicationScope.launch {
            LlamaJni.warmUpAccelerators(this@Application, TtsPreferences(this@Application))
        }
        // Keep the living launcher icon cycling (wink/open hourly). Only the
        // main process schedules it — auxiliary processes share onCreate but
        // must not touch WorkManager.
        if (isMainProcess()) {
            BotIconManager.schedule(this)
        }
    }

    /**
     * Coil, taught to identify itself.
     *
     * Character portraits come from Wikimedia, which enforces a user-agent
     * policy and answers 403 to okhttp's default "okhttp/4.x". The lookup that
     * finds the image already sends a proper agent, so a candidate would be
     * found and then render as an empty grey card — the search looked broken
     * when only the image fetch was being refused.
     */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient {
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    chain.proceed(
                        chain.request().newBuilder()
                            .header("User-Agent", IMAGE_USER_AGENT)
                            .build()
                    )
                }
                .build()
        }
        .crossfade(true)
        .build()

    private companion object {
        const val IMAGE_USER_AGENT =
            "Skald/1.8 (Android eBook reader; character illustration lookup)"
    }

    private fun isMainProcess(): Boolean = runCatching {
        val name = if (android.os.Build.VERSION.SDK_INT >= 28) {
            Application.getProcessName()
        } else {
            java.io.File("/proc/self/cmdline")
                .readText()
                .replace("\u0000", "")
                .trim()
        }
        name == packageName
    }.getOrDefault(true)
}
