/*
 * Skald — Peach Sorbet foundations: palette, type, pills, generated covers.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.shots

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.skald.ui.common.components.cover.CoverArt
import com.skald.ui.common.components.cover.GeneratedCover
import com.skald.ui.common.components.pill.PillSize
import com.skald.ui.common.components.pill.PillTone
import com.skald.ui.common.components.pill.SkaldPill
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = PHONE)
class ThemeShotTest {

    @Test
    fun foundations() = shoot("Theme-Foundations") {
        val scheme = MaterialTheme.colorScheme
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Up next", style = MaterialTheme.typography.headlineMedium, color = scheme.onBackground)
            Text(
                "Peach Sorbet · Figtree UI, Literata reading",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    scheme.background, scheme.surfaceContainer, scheme.surfaceContainerHighest,
                    scheme.outlineVariant, scheme.onSurfaceVariant, scheme.onSurface,
                    scheme.primary, scheme.primaryContainer
                ).forEach { Swatch(it) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SkaldPill("Continue ch. 412", {}, icon = Icons.AutoMirrored.Outlined.MenuBook)
                SkaldPill("Listen", {}, tone = PillTone.Tonal, icon = Icons.Outlined.Headphones)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SkaldPill("Try again", {}, size = PillSize.Compact)
                SkaldPill("Open Settings", {}, tone = PillTone.Outline, size = PillSize.Compact)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CoverArt.entries.forEach { art ->
                    GeneratedCover(
                        title = art.name.lowercase().replaceFirstChar { it.uppercase() } + " of the Long Road",
                        author = "A. Writer",
                        art = art,
                        modifier = Modifier.size(104.dp, 156.dp).clip(MaterialTheme.shapes.medium)
                    )
                }
                CoverArt.entries.take(3).forEach { art ->
                    GeneratedCover(
                        title = art.name,
                        author = null,
                        art = art,
                        modifier = Modifier.size(44.dp, 66.dp).clip(MaterialTheme.shapes.extraSmall)
                    )
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun Swatch(color: Color) {
    Box(Modifier.size(40.dp).clip(MaterialTheme.shapes.small).background(color))
}
