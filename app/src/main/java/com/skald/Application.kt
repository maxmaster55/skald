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
import com.skald.data.plugin.PluginRuntime
import com.skald.data.tts.TtsPreferences
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import com.skald.core.crash.CrashHandler
import com.skald.core.data.BotIconManager

@HiltAndroidApp
class Application : Application(), ImageLoaderFactory {
    @Inject lateinit var plugins: PluginRuntime

    /**
     * Outlives every screen, unlike a ViewModel's scope — this is for work that
     * has nothing to do with any one UI and should not stop just because the
     * user navigated away from whichever screen happened to trigger it.
     */
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        Thread.setDefaultUncaughtExceptionHandler(CrashHandler(this))
        // Auxiliary processes share Application.onCreate(). In particular the
        // :llamavk process must not try to bind and probe itself: doing so adds
        // duplicate startup work and defeats the process boundary that contains
        // broken Vulkan drivers. Warm the cache only in the process that reads
        // it, and start early enough that settings/model loading usually find a
        // ready answer.
        if (isMainProcess()) {
            applicationScope.launch {
                LlamaJni.warmUpAccelerators(
                    this@Application,
                    TtsPreferences(this@Application)
                )
            }
            // Load wasm plugins and keep source plugins in the online catalog.
            applicationScope.launch { plugins.run() }
            // Keep the living launcher icon cycling (wink/open hourly).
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
