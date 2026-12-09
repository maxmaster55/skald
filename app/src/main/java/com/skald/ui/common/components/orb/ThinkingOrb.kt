/*
 * Skald — the named thinking orb: material-mascot in its Thinking pose.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.common.components.orb

import android.provider.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.maxmaster.materialmascot.config.MascotConfig
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.ui.MaterialBot

/**
 * Shown for waits the user should be told about (over ~2 s): the bot thinks in
 * the theme's primary color. Static when the system asks for reduced motion.
 * Independent of the companion settings on purpose — this is a status, not the
 * optional companion, so turning the mascot off must not hide it.
 */
@Composable
fun ThinkingOrb(modifier: Modifier = Modifier, size: Dp = 56.dp) {
    val context = LocalContext.current
    val motion = remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }
    MaterialBot(
        config = MascotConfig(
            state = BotState.Thinking,
            initialState = BotState.Thinking,
            color = MaterialTheme.colorScheme.primary,
            eyeColor = MaterialTheme.colorScheme.onPrimary,
            size = size,
            motion = motion
        ),
        modifier = modifier
    )
}
