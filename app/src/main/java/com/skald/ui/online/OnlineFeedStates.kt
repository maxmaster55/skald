/*
 * Skald — Online catalogs: the designed Loading / Empty / Error / Offline
 * states of the catalog feed (Stage 5, Direction A).
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.online

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.presentation.online.CatalogFeed
import com.skald.presentation.online.CatalogScope
import com.skald.ui.common.components.pill.SkaldPill
import com.skald.ui.common.components.skeleton.Skeleton
import com.skald.ui.common.components.state.StateBlock

/** Covers per skeleton row; matches the catalog grid's three columns. */
private const val SKELETON_COLUMNS = 3

/** State blocks sit on the page margin, well below the header and chips. */
private fun Modifier.statePadding() = padding(horizontal = 24.dp, vertical = 56.dp)

/**
 * Loading: the caption says what is happening, the skeleton keeps the
 * grid's geometry so nothing jumps when covers arrive. Never a spinner.
 */
@Composable
fun OnlineFeedLoading(modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            stringResource(R.string.online_searching),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(SKELETON_COLUMNS) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Skeleton(RoundedCornerShape(10.dp), Modifier.fillMaxWidth().aspectRatio(0.68f))
                        Skeleton(RoundedCornerShape(4.dp), Modifier.fillMaxWidth(0.9f).height(12.dp))
                        Skeleton(RoundedCornerShape(4.dp), Modifier.fillMaxWidth(0.6f).height(10.dp))
                    }
                }
            }
        }
    }
}

/** A fetch that answered with nothing. One step: ask again. */
@Composable
fun OnlineFeedEmpty(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    StateBlock(
        title = stringResource(R.string.online_no_results),
        body = stringResource(R.string.online_no_results_desc),
        modifier = modifier.statePadding(),
        actions = { SkaldPill(stringResource(R.string.online_retry_option), onRetry) }
    )
}

/** Every catalog asked failed; the exception text waits behind Details. */
@Composable
fun OnlineFeedError(
    failed: CatalogFeed.Failed,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    initiallyShowDetail: Boolean = false,
) {
    StateBlock(
        title = stringResource(R.string.online_error_title),
        body = stringResource(
            when (failed.scope) {
                CatalogScope.Pinned -> R.string.online_error_pinned_desc
                CatalogScope.Single -> R.string.online_error_desc
            }
        ),
        detail = failed.detail,
        initiallyShowDetail = initiallyShowDetail,
        modifier = modifier.statePadding(),
        actions = { SkaldPill(stringResource(R.string.online_retry_option), onRetry) }
    )
}

/** No network: say what still works (downloaded books) and offer a retry. */
@Composable
fun OnlineFeedOffline(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    StateBlock(
        title = stringResource(R.string.online_offline_title),
        body = stringResource(R.string.online_offline_body),
        modifier = modifier
            .statePadding()
            .semantics { liveRegion = LiveRegionMode.Polite },
        actions = { SkaldPill(stringResource(R.string.online_retry_option), onRetry) }
    )
}
