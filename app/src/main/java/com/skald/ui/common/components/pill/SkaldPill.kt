/*
 * Skald — pill buttons (Direction A): 48 dp primary, 36 dp compact; radius = height / 2.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.common.components.pill

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.skald.ui.theme.Pill

enum class PillTone { Filled, Tonal, Outline }

enum class PillSize(val height: Dp, val iconSize: Dp, val basePadding: Dp) {
    Regular(48.dp, 20.dp, 18.dp),
    Compact(36.dp, 18.dp, 12.dp),
}

/**
 * Text pill with an optional leading icon. The text end gets the optical
 * correction from [Pill.textEndPadding]; the icon end does not need it.
 */
@Composable
fun SkaldPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: PillTone = PillTone.Filled,
    size: PillSize = PillSize.Regular,
    icon: ImageVector? = null,
) {
    val shape = Pill.shape(size.height)
    val textEnd = Pill.textEndPadding(size.height, size.basePadding)
    val padding = PaddingValues(start = if (icon != null) size.basePadding else textEnd, end = textEnd)
    val sized = modifier.height(size.height)
    val content: @Composable () -> Unit = {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(size.iconSize))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
    when (tone) {
        PillTone.Filled -> Button(onClick, sized, shape = shape, contentPadding = padding) { content() }
        PillTone.Tonal -> FilledTonalButton(
            onClick,
            sized,
            shape = shape,
            contentPadding = padding,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
        ) { content() }
        PillTone.Outline -> OutlinedButton(
            onClick,
            sized,
            shape = shape,
            contentPadding = padding,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
        ) { content() }
    }
}
