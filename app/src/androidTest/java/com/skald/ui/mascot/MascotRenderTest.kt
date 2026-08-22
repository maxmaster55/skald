/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.mascot

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.maxmaster.materialmascot.config.MascotConfig
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.ui.MaterialBot
import com.skald.presentation.main.MainActivity
import org.junit.Test
import org.junit.runner.RunWith

/** Diagnostic render used to inspect the bot mascot even while a test phone is locked. */
@RunWith(AndroidJUnit4::class)
class MascotRenderTest {

    @Test
    fun captureLargeIdleBot() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    MaterialTheme {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFFF8F6FF)),
                            contentAlignment = Alignment.Center
                        ) {
                            MaterialBot(
                                config = MascotConfig(
                                    state = BotState.Idle,
                                    color = Color(0xFF1A1A1A),
                                    size = 160.dp,
                                    motion = true
                                )
                            )
                        }
                    }
                }
            }
            instrumentation.waitForIdleSync()
            Thread.sleep(1_400L)
            scenario.onActivity { activity ->
                val view = activity.window.decorView
                val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap))
                activity.filesDir.resolve("mascot-preview.png").outputStream().use { output ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                }
            }
        }
    }

    @Test
    fun captureBotStates() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    MaterialTheme {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFFF8F6FF)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                BotState.all.chunked(5).forEach { states ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                                        states.forEach { state ->
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    text = state.name.replaceFirstChar { it.uppercase() },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color(0xFF322F3A)
                                                )
                                                MaterialBot(
                                                    config = MascotConfig(
                                                        state = state,
                                                        color = Color(0xFF1A1A1A),
                                                        size = 64.dp,
                                                        motion = true
                                                    ),
                                                    contentDescription = "bot-" + state.name
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            instrumentation.waitForIdleSync()
            Thread.sleep(1_100L)
            scenario.onActivity { activity ->
                val view = activity.window.decorView
                val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap))
                activity.filesDir.resolve("mascot-states-preview.png").outputStream().use { output ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                }
            }
        }
    }
}
