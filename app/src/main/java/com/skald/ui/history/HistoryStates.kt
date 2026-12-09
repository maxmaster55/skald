/*
 * Skald — History: the designed Loading / Empty / Error states (Stage 5, Direction A).
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.ui.common.components.pill.SkaldPill
import com.skald.ui.common.components.skeleton.Skeleton
import com.skald.ui.common.components.state.StateBlock

/** Skeleton history rows while the first load reads the database. */
private const val SKELETON_ROWS = 6

/** Loading: a day heading and history rows as skeletons. Never a spinner. */
@Composable
fun HistoryLoading(modifier: Modifier = Modifier) {
    val line = RoundedCornerShape(4.dp)
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Skeleton(line, Modifier.fillMaxWidth(0.25f).height(14.dp))
        repeat(SKELETON_ROWS) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Skeleton(RoundedCornerShape(8.dp), Modifier.size(44.dp, 64.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Skeleton(line, Modifier.fillMaxWidth(0.65f).height(14.dp))
                    Skeleton(line, Modifier.fillMaxWidth(0.35f).height(12.dp))
                }
            }
        }
    }
}

/** Nothing read yet. One step: go pick a book. Scrolls so pull-to-refresh still works. */
@Composable
fun HistoryEmpty(onBrowse: () -> Unit, modifier: Modifier = Modifier) {
    StateBlock(
        title = stringResource(R.string.history_empty_title),
        body = stringResource(R.string.history_empty_body),
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 96.dp),
        actions = { SkaldPill(stringResource(R.string.history_open_library), onBrowse) }
    )
}

/** Reading the history failed; the exception text waits behind Details. */
@Composable
fun HistoryError(
    detail: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    initiallyShowDetail: Boolean = false,
) {
    StateBlock(
        title = stringResource(R.string.history_error_title),
        body = stringResource(R.string.history_error_body),
        detail = detail,
        initiallyShowDetail = initiallyShowDetail,
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 96.dp),
        actions = { SkaldPill(stringResource(R.string.up_next_try_again), onRetry) }
    )
}
