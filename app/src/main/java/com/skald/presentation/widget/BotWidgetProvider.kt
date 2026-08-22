/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.maxmaster.materialmascot.engine.BotState
import com.skald.R
import com.skald.data.local.data_store.DataStore
import com.skald.presentation.main.MainActivity
import com.skald.presentation.mascot.MascotStatus
import com.skald.presentation.mascot.MascotStatusController
import dagger.hilt.EntryPoint
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The companion bot as a resizable home-screen widget that MIRRORS THE APP
 * BOT — including the user's mascot customizations (eye style, colors,
 * shape/expression), rasterized live by [BotFrameRenderer] from the same
 * engine the in-app bots use.
 *
 * The flip runs in the launcher's process (auto-start ViewFlipper), so
 * animation costs the app nothing; this provider only re-renders frames when
 * moods or customizations change.
 */
class BotWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        refresh(context)
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** The bot's mood, from the exact same signals the in-app bots use. */
        private enum class Mood { IDLE, HAPPY, THINKING, SLEEPY, OUCH }

        private fun currentMood(context: Context): Mood {
            val hour = java.util.Calendar.getInstance()
                .get(java.util.Calendar.HOUR_OF_DAY)
            if (hour >= 22 || hour < 7) return Mood.SLEEPY

            val entry = EntryPointAccessors.fromApplication(
                context.applicationContext,
                BotWidgetEntryPoint::class.java
            )
            when (entry.mascotStatusController().state.value.status) {
                MascotStatus.WORKING -> return Mood.THINKING
                MascotStatus.ERROR -> return Mood.OUCH
                MascotStatus.SUCCESS -> return Mood.HAPPY
                else -> Unit
            }
            if (NarrationPlaybackBridge.isPlaying) return Mood.HAPPY
            return Mood.IDLE
        }

        /**
         * Expression sequences per mood as (bitmap-kind) triples; frames
         * repeat inside the fixed 900 ms flip interval to shape rhythm.
         * Kind W = the user's customized wink (Happy face), O = customized
         * resting look, B = the same look blinking shut, T = thinking dots.
         */
        private fun framesFor(mood: Mood): List<Char> = when (mood) {
            Mood.IDLE -> listOf('O', 'O', 'W', 'B')
            Mood.HAPPY -> listOf('W', 'W', 'O', 'W')
            Mood.THINKING -> listOf('T', 'T', 'B', 'T')
            Mood.SLEEPY -> listOf('B', 'B', 'O', 'B')
            Mood.OUCH -> listOf('W', 'B', 'B')
        }

        private suspend fun buildViews(context: Context): RemoteViews {
            val entry = EntryPointAccessors.fromApplication(
                context.applicationContext,
                BotWidgetEntryPoint::class.java
            )
            val look = WidgetMascot.resolve(entry.dataStore())
            val mood = currentMood(context)

            val render: (Char) -> android.graphics.Bitmap = { kind ->
                when (kind) {
                    'W' -> BotFrameRenderer.render(
                        256, BotState.Happy, look.bodyColor, look.eyeColor, look.eyeStyle
                    )
                    'T' -> BotFrameRenderer.render(
                        256, BotState.Thinking, look.bodyColor, look.eyeColor, look.eyeStyle
                    )
                    'B' -> BotFrameRenderer.render(
                        256, look.state, look.bodyColor, look.eyeColor, look.eyeStyle, blink = true
                    )
                    else -> BotFrameRenderer.render(
                        256, look.state, look.bodyColor, look.eyeColor, look.eyeStyle
                    )
                }
            }
            val bitmaps = framesFor(mood).map(render)

            val launch = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val views = RemoteViews(context.packageName, R.layout.bot_widget).apply {
                setOnClickPendingIntent(R.id.bot_widget_root, launch)
                removeAllViews(R.id.bot_widget_flipper)
                bitmaps.forEach { bmp ->
                    val frame = RemoteViews(context.packageName, R.layout.bot_widget_frame)
                    frame.setImageViewBitmap(R.id.bot_widget_frame_img, bmp)
                    addView(R.id.bot_widget_flipper, frame)
                }
            }
            return views
        }

        /** Pushes fresh, customized frames to every placed widget. */
        fun refresh(context: Context) {
            scope.launch {
                runCatching {
                    val manager = AppWidgetManager.getInstance(context)
                    val ids = manager.getAppWidgetIds(
                        ComponentName(context, BotWidgetProvider::class.java)
                    )
                    if (ids.isEmpty()) return@launch
                    manager.updateAppWidget(ids, buildViews(context))
                }
            }
        }
    }
}

/** Playback state published by NarrationService so widgets can react. */
object NarrationPlaybackBridge {
    @Volatile
    var isPlaying: Boolean = false
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface BotWidgetEntryPoint {
    fun mascotStatusController(): MascotStatusController
    fun dataStore(): DataStore
}
