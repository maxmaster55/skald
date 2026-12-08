/*
 * Skald — state block: title, body, actions and an optional raw-detail toggle
 * for empty and error states.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.common.components.state

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skald.R

/**
 * Empty/error body. [detail] is the raw cause (exception text); it stays
 * behind a "Details" toggle so the copy above it can speak plainly.
 */
@Composable
fun StateBlock(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    initiallyShowDetail: Boolean = false,
    actions: @Composable () -> Unit = {},
    extra: @Composable ColumnScope.() -> Unit = {},
) {
    var showDetail by rememberSaveable { mutableStateOf(initiallyShowDetail) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
        Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(
            modifier = Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) { actions() }
        if (detail != null) {
            TextButton(onClick = { showDetail = !showDetail }) {
                Text(stringResource(if (showDetail) R.string.state_hide_details else R.string.state_show_details))
            }
            AnimatedVisibility(showDetail, enter = fadeIn(), exit = fadeOut()) {
                Text(
                    detail,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        extra()
    }
}
