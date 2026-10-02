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
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.engine.EyeStyle
import com.skald.R
import com.skald.data.local.data_store.DataStore
import com.skald.presentation.main.MainActivity
import com.skald.presentation.mascot.MascotStatus
import com.skald.presentation.mascot.MascotStatusController
import com.skald.presentation.mascot.mascotExpression
import dagger.hilt.EntryPoint
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.skald.domain.tts.narration.Speaker
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue

/**
 * The companion bot as a resizable home-screen widget that MIRRORS THE APP
 * BOT — including the user's mascot customizations (eye style, colors,
 * shape/expression), rasterized live by [BotFrameRenderer] from the same
 * engine the in-app bots use.
 *
 * The flip runs in the launcher's process (auto-start ViewFlipper), so
 * animation costs the app nothing. Loop frames rasterize at 128 px through
 * [BotFrameRenderer] with a phase-swept pose clock and the blink cycle, so
 * the sequence tiles forever; expression changes ride the engine's morph
 * system (one-shot blend frames + a settle push back to pure loop frames).
 * Refreshes are skipped outright when the state+look signature and widget set
 * are unchanged since the last successful push.
 */
class BotWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        refresh(context)
    }

    override fun onEnabled(context: Context) {
        refresh(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        refresh(context)
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** Launcher shows the widget at ~40-100 dp; 128 px is plenty sharp. */
        private const val FRAME_SIZE_PX = 128

        /** Serializes pushes so concurrent refresh triggers can't duplicate work. */
        private val pushMutex = Mutex()

        /** Plays the settle push after a morph sequence has flipped through. */
        private var settleJob: Job? = null

        /** What the widgets currently show and which ids received it. */
        private var lastPush: LastPush? = null

        /** Guards [statusJob] start/cancel against concurrent refresh triggers. */
        private val statusLock = Any()

        /**
         * The bus collector. Nulled and cancelled when the last widget goes
         * away, so a removed widget stops waking refresh on every app-wide
         * status change; restarted on the next placement.
         */
        private var statusJob: Job? = null

        /** Lifecycle of the pushed flipper content. */
        private enum class Phase {
            /** Morph frames into [PushSignature.state] are still flipping. */
            MORPHING,
            /** Only seamless loop frames are bound. */
            SETTLED
        }

        /**
         * Everything that shapes the pushed RemoteViews. When a refresh
         * resolves to an equal signature for the same widget set, re-rasterizing
         * and rebinding is pure waste, so the push is skipped.
         */
        private data class PushSignature(
            val state: BotState,
            val bodyColor: Int,
            val eyeColor: Int,
            val eyeStyle: EyeStyle,
            val enabled: Boolean,
            val motion: Boolean,
            val energy: Float
        )

        private data class LastPush(
            val signature: PushSignature,
            val widgetIds: List<Int>,
            val phase: Phase
        )

        /** Eight eyelid samples make the wink close and reopen progressively. */
        private val blinkCycle = floatArrayOf(1f, 1f, 0.9f, 0.58f, 0.08f, 0.38f, 0.78f, 1f)

        private fun blinkScaleFor(state: BotState, index: Int): Float = when (state) {
            BotState.Sleepy -> (blinkCycle[index] * 0.42f).coerceAtLeast(0.08f)
            else -> blinkCycle[index]
        }

        private fun flipIntervalMs(look: WidgetMascot.Look): Int = when {
            !look.motion -> 60_000
            look.energy <= 1f -> 220
            look.energy >= 2.4f -> 130
            else -> 170
        }

        private fun frameChild(
            context: Context,
            bitmap: Bitmap
        ): RemoteViews = RemoteViews(context.packageName, R.layout.bot_widget_frame).apply {
            setImageViewBitmap(R.id.bot_widget_frame_img, bitmap)
        }

        private fun buildViews(
            context: Context,
            look: WidgetMascot.Look,
            state: BotState,
            /** Previous on-screen expression to morph from, if it changed. */
            transitionFrom: BotState?
        ): RemoteViews {
            val intervalMs = flipIntervalMs(look)
            val frameCount = if (look.motion) blinkCycle.size else 1
            // Rasters are shared through BotFrameRenderer's frame cache: equal
            // keys reuse the same bits across children and across refreshes.
            // Worst case ~11 * 128 * 128 * 4 = 720 KiB of pixel data, under
            // Binder's 1 MiB transaction ceiling for RemoteViews.
            val bitmaps = LinkedHashMap<BotFrameRenderer.FrameKey, Bitmap>()
            val children = ArrayList<RemoteViews>()

            // Expression change: prepend the engine's own morph (ease-out pose
            // blend, masked by the entry blink) so states transform instead of
            // snapping. Skipped when motion is off — static swap by choice.
            if (transitionFrom != null && look.motion) {
                val morphFrames = BotFrameRenderer.morphFrameCount(state, intervalMs)
                for (k in 0 until morphFrames) {
                    val key = BotFrameRenderer.FrameKey(
                        kind = BotFrameRenderer.KIND_WIDGET_MORPH,
                        state = state,
                        fromState = transitionFrom,
                        bodyColor = look.bodyColor,
                        eyeColor = look.eyeColor,
                        eyeStyle = look.eyeStyle,
                        blink = null,
                        motion = look.motion,
                        energy = look.energy,
                        poseMs = k * intervalMs.toLong(),
                        sizePx = FRAME_SIZE_PX
                    )
                    children += frameChild(
                        context,
                        bitmaps.getOrPut(key) { BotFrameRenderer.cachedFrame(key) }
                    )
                }
            }

            // The loop itself: one raster per distinct eyelid openness over a
            // phase-swept pose cycle. blinkCycle starts and ends fully open and
            // the pose clock wraps on its own period, so child N-1 -> child 0
            // is continuous — the flipper tiles the sequence forever.
            for (index in 0 until frameCount) {
                val key = BotFrameRenderer.FrameKey(
                    kind = BotFrameRenderer.KIND_WIDGET_LOOP,
                    state = state,
                    fromState = null,
                    bodyColor = look.bodyColor,
                    eyeColor = look.eyeColor,
                    eyeStyle = look.eyeStyle,
                    blink = if (look.motion) blinkScaleFor(state, index) else 1f,
                    motion = look.motion,
                    energy = look.energy,
                    poseMs = BotFrameRenderer.loopSampleMs(state, index, frameCount),
                    sizePx = FRAME_SIZE_PX
                )
                children += frameChild(
                    context,
                    bitmaps.getOrPut(key) { BotFrameRenderer.cachedFrame(key) }
                )
            }

            val launch = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java)
                    // SINGLE_TOP|CLEAR_TOP reuse the running MainActivity (it
                    // handles onNewIntent) instead of stacking a second copy.
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                    ),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val views = RemoteViews(context.packageName, R.layout.bot_widget).apply {
                setOnClickPendingIntent(R.id.bot_widget_root, launch)
                setViewVisibility(
                    R.id.bot_widget_flipper,
                    if (look.enabled) View.VISIBLE else View.INVISIBLE
                )
                setInt(R.id.bot_widget_flipper, "setFlipInterval", intervalMs)
                removeAllViews(R.id.bot_widget_flipper)
                children.forEach { addView(R.id.bot_widget_flipper, it) }
            }
            return views
        }

        /** Pushes fresh, customized frames to every placed widget. */
        fun refresh(context: Context) {
            observeStatus(context.applicationContext)
            scope.launch {
                try {
                    pushMutex.withLock { pushIfNeeded(context) }
                } catch (error: Exception) {
                    android.util.Log.e("BotWidget", "Could not update mascot widget", error)
                }
            }
        }

        /**
         * Renders and pushes only when needed: nothing is done without placed
         * widgets, and an unchanged state+look signature over the same widget
         * set skips both rasterization and the binder round-trip. An expression
         * change pushes morph frames first, then schedules a settle push that
         * swaps to pure loop frames so the ViewFlipper never replays the morph.
         */
        private suspend fun pushIfNeeded(context: Context, force: Boolean = false) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, BotWidgetProvider::class.java)
            )
            if (ids.isEmpty()) {
                // Drop the memo so the next placement always gets filled, and
                // stop the status observer: with no widgets left, every bus
                // change would otherwise wake a pointless refresh forever.
                lastPush = null
                settleJob?.cancel()
                synchronized(statusLock) {
                    statusJob?.cancel()
                    statusJob = null
                }
                return
            }
            val entry = EntryPointAccessors.fromApplication(
                context.applicationContext,
                BotWidgetEntryPoint::class.java
            )
            // Raster frames carry baked-in colors, so pick the pairing for
            // the wallpaper the widget actually sits on: light bodies at
            // night, dark ones in day (see WidgetMascot.resolve).
            val isNight = (context.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val look = WidgetMascot.resolve(entry.dataStore(), isNight)
            // Same priority chain the in-app bots follow: night wins outright,
            // then the greeting on open, then the live operation expression,
            // then narration, and finally the user's customized resting pose.
            val controllerState = entry.mascotStatusController().state.value
            val hour = java.util.Calendar.getInstance()
                .get(java.util.Calendar.HOUR_OF_DAY)
            val operationState = if (look.reactToStatus) {
                mascotExpression(controllerState.status, controllerState.operation)
            } else {
                null
            }
            val state = when {
                hour >= 22 || hour < 7 -> BotState.Sleepy
                look.reactToStatus &&
                    controllerState.greeting &&
                    controllerState.status == MascotStatus.IDLE -> BotState.Love
                operationState != null -> operationState
                NarrationPlaybackBridge.isPlaying -> BotState.Narrating
                else -> look.state
            }
            val signature = PushSignature(
                state = state,
                bodyColor = look.bodyColor,
                eyeColor = look.eyeColor,
                eyeStyle = look.eyeStyle,
                enabled = look.enabled,
                motion = look.motion,
                energy = look.energy
            )
            val widgetIds = ids.toList()
            val pushed = lastPush
            val settlePending = settleJob?.isActive == true
            if (!force && pushed != null &&
                pushed.signature == signature &&
                pushed.widgetIds == widgetIds &&
                (pushed.phase == Phase.SETTLED || settlePending)
            ) {
                return
            }

            // Morph origin is whatever expression the widget last showed.
            val transitionFrom = pushed?.signature?.state?.takeIf { it != state }
            manager.updateAppWidget(ids, buildViews(context, look, state, transitionFrom))

            val morphing = transitionFrom != null && look.motion
            lastPush = LastPush(
                signature,
                widgetIds,
                if (morphing) Phase.MORPHING else Phase.SETTLED
            )

            settleJob?.cancel()
            if (morphing) {
                val intervalMs = flipIntervalMs(look)
                val wallMs =
                    BotFrameRenderer.morphFrameCount(state, intervalMs) * intervalMs.toLong() + 120L
                settleJob = scope.launch {
                    delay(wallMs)
                    try {
                        pushMutex.withLock { pushIfNeeded(context, force = true) }
                    } catch (error: Exception) {
                        android.util.Log.e("BotWidget", "Could not settle mascot widget", error)
                    }
                }
            }
        }

        /** Keep widgets in step with the app-wide working/success/error bus. */
        private fun observeStatus(context: Context) {
            synchronized(statusLock) {
                if (statusJob?.isActive == true) return
                statusJob = scope.launch {
                    try {
                        val entry = EntryPointAccessors.fromApplication(
                            context,
                            BotWidgetEntryPoint::class.java
                        )
                        entry.mascotStatusController().state
                            .drop(1)
                            .distinctUntilChanged()
                            .collect { refresh(context) }
                    } catch (error: Exception) {
                        android.util.Log.e("BotWidget", "Mascot status observer stopped", error)
                    }
                }
            }
        }
    }
}

/** Playback state published by NarrationService so widgets can react. */
/**
 * Narration state that every surface can see: the floating pill, the widget,
 * and any other bot in the app.
 *
 * Backed by Compose state rather than a plain @Volatile field. The pill reads
 * [isPlaying] during composition, and a volatile Boolean is invisible to the
 * snapshot system — so the bot never actually switched to its narrating face
 * until some unrelated recomposition happened to notice. Reads from outside
 * composition (the widget) work exactly as before.
 */
object NarrationPlaybackBridge {
    var isPlaying: Boolean by mutableStateOf(false)

    /**
     * Who is speaking right now, so every bot in the app can wear that
     * voice's color — not just the one in the player.
     */
    var speaker: Speaker? by mutableStateOf(null)
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface BotWidgetEntryPoint {
    fun mascotStatusController(): MascotStatusController
    fun dataStore(): DataStore
}
