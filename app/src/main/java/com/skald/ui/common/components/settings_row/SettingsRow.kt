/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.common.components.settings_row

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Where a row sits in its group; decides which corners are the group's outer 24 dp ones. */
enum class RowPosition { First, Middle, Last, Only }

fun rowPosition(index: Int, count: Int): RowPosition = when {
    count == 1 -> RowPosition.Only
    index == 0 -> RowPosition.First
    index == count - 1 -> RowPosition.Last
    else -> RowPosition.Middle
}

private val Outer = 24.dp
private val Joint = 8.dp

/** Grouped-list shape: 24 dp on the group's outside, 8 dp at the joints. */
fun RowPosition.shape(): RoundedCornerShape = when (this) {
    RowPosition.First -> RoundedCornerShape(Outer, Outer, Joint, Joint)
    RowPosition.Middle -> RoundedCornerShape(Joint)
    RowPosition.Last -> RoundedCornerShape(Joint, Joint, Outer, Outer)
    RowPosition.Only -> RoundedCornerShape(Outer)
}

/** What sits at a row's end. The whole row is the touch target for every kind. */
sealed interface RowTrailing {
    data object Chevron : RowTrailing
    data class Toggle(val checked: Boolean) : RowTrailing
    data class Value(val text: String) : RowTrailing
    data class Radio(val selected: Boolean) : RowTrailing
    data object None : RowTrailing
}

/**
 * Skald Setting Row: one line of a grouped settings list. Min height 64 dp,
 * the lead icon in a 40 dp tinted circle, title 16 sp/600 and a 13 sp subtitle.
 */
@Composable
fun SettingsRow(
    title: String,
    onClick: () -> Unit,
    position: RowPosition,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: ImageVector? = null,
    trailing: RowTrailing = RowTrailing.Chevron,
) {
    val interaction = when (trailing) {
        is RowTrailing.Toggle -> Modifier.toggleable(trailing.checked, role = Role.Switch) { onClick() }
        is RowTrailing.Radio -> Modifier.selectable(trailing.selected, role = Role.RadioButton, onClick = onClick)
        else -> Modifier.selectable(false, role = Role.Button, onClick = onClick)
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = position.shape(),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = interaction
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (leading != null) {
                Box(
                    Modifier
                        .size(40.dp)
                        .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(leading, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Trailing(trailing)
        }
    }
}

@Composable
private fun Trailing(trailing: RowTrailing) {
    when (trailing) {
        RowTrailing.Chevron -> Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // The row owns the gesture; the control only mirrors it.
        is RowTrailing.Toggle -> Switch(checked = trailing.checked, onCheckedChange = null)
        is RowTrailing.Radio -> RadioButton(selected = trailing.selected, onClick = null)
        is RowTrailing.Value -> Text(
            trailing.text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        RowTrailing.None -> Unit
    }
}

/** A titled group of rows with the 2 dp gaps between them. */
@Composable
fun SettingsGroup(
    title: String?,
    modifier: Modifier = Modifier,
    rows: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (title != null) {
            Text(
                title,
                modifier = Modifier.padding(start = 8.dp, bottom = 6.dp, top = 4.dp),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary
            )
        }
        rows()
    }
}
