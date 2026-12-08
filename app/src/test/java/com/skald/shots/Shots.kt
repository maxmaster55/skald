/*
 * Skald — screenshot-test helper: renders a composable in Peach Sorbet light and dark.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.shots

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.skald.ui.theme.BookStoryTheme
import com.skald.ui.theme.model.Theme
import com.skald.ui.theme.model.ThemeContrast
import java.io.File

/** Phone frame matching the Doop artboards (412 × 915 dp). */
const val PHONE = "w412dp-h915dp-xxhdpi"

private val shotsDir: File = File(
    checkNotNull(System.getProperty("skald.shots.dir")) { "skald.shots.dir not set by Gradle" }
)

/**
 * Writes `<name>-light.png` and `<name>-dark.png`. Shots run with system
 * animations off: looping motion (skeleton breathing) would keep Compose from
 * ever going idle, and the reduced-motion frame is the deterministic one.
 */
fun shoot(name: String, content: @Composable () -> Unit) {
    Settings.Global.putFloat(
        ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        0f
    )
    for (dark in listOf(false, true)) {
        val file = File(shotsDir, "$name-${if (dark) "dark" else "light"}.png")
        captureRoboImage(file.path) {
            BookStoryTheme(
                theme = Theme.PEACH,
                isDark = dark,
                isPureDark = false,
                themeContrast = ThemeContrast.STANDARD
            ) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    content()
                }
            }
        }
    }
}
