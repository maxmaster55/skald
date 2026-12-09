/*
 * Skald — Browse: the designed Loading / Empty / Error states of the folder
 * scan (Stage 5, Direction A).
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.browse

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
import com.skald.ui.common.components.pill.PillTone
import com.skald.ui.common.components.pill.SkaldPill
import com.skald.ui.common.components.skeleton.Skeleton
import com.skald.ui.common.components.state.StateBlock

/** Skeleton file rows shown while the first scan walks the folders. */
private const val SKELETON_ROWS = 7

/**
 * Loading: file rows as skeletons with the list's own geometry (cover tile,
 * name, `format · size · date` line). Never a spinner.
 */
@Composable
fun BrowseLoading(modifier: Modifier = Modifier) {
    val line = RoundedCornerShape(4.dp)
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        repeat(SKELETON_ROWS) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Skeleton(RoundedCornerShape(8.dp), Modifier.size(40.dp, 56.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Skeleton(line, Modifier.fillMaxWidth(0.7f).height(14.dp))
                    Skeleton(line, Modifier.fillMaxWidth(0.45f).height(12.dp))
                }
            }
        }
    }
}

/**
 * The scan found no books. One primary step (point Skald at a folder); the
 * catalogs are the quieter alternative. Scrolls so pull-to-refresh still
 * reaches the Scaffold from here.
 */
@Composable
fun BrowseEmpty(onSetUpScanning: () -> Unit, modifier: Modifier = Modifier) {
    StateBlock(
        title = stringResource(R.string.browse_empty_title),
        body = stringResource(R.string.browse_empty_body),
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 96.dp),
        actions = { SkaldPill(stringResource(R.string.set_up_scanning), onSetUpScanning) }
    )
}

/** The folder walk threw (permission revoked, card removed). The cause waits behind Details. */
@Composable
fun BrowseError(
    detail: String,
    onRetry: () -> Unit,
    onScanSettings: () -> Unit,
    modifier: Modifier = Modifier,
    initiallyShowDetail: Boolean = false,
) {
    StateBlock(
        title = stringResource(R.string.browse_error_title),
        body = stringResource(R.string.browse_error_body),
        detail = detail,
        initiallyShowDetail = initiallyShowDetail,
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 96.dp),
        actions = {
            SkaldPill(stringResource(R.string.up_next_try_again), onRetry)
            SkaldPill(stringResource(R.string.browse_scan_settings), onScanSettings, tone = PillTone.Outline)
        }
    )
}
