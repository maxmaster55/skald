/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.states

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.ui.common.components.orb.ThinkingOrb
import com.skald.ui.common.components.pill.PillSize
import com.skald.ui.common.components.pill.PillTone
import com.skald.ui.common.components.pill.SkaldPill
import com.skald.ui.common.components.skeleton.Skeleton
import com.skald.ui.common.components.state.StateBlock

/** AI work over two seconds: the orb plus a verb, announced politely. */
@Composable
fun OrbWorking(verb: String, detail: String?, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp, horizontal = 24.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ThinkingOrb(size = 64.dp)
        Text(verb, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        if (detail != null) {
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun AskThinking(modifier: Modifier = Modifier) {
    OrbWorking(stringResource(R.string.chat_mascot_thinking), stringResource(R.string.ask_thinking_detail), modifier)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AskEmpty(onSuggestion: (String) -> Unit, modifier: Modifier = Modifier) {
    val suggestions = listOf(
        stringResource(R.string.ask_suggestion_who),
        stringResource(R.string.ask_suggestion_summary),
        stringResource(R.string.ask_suggestion_what)
    )
    StateBlock(
        title = stringResource(R.string.ask_empty_title),
        body = stringResource(R.string.ask_empty_body),
        modifier = modifier.padding(20.dp),
        extra = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                suggestions.forEach { q ->
                    SkaldPill(q, { onSuggestion(q) }, tone = PillTone.Tonal, size = PillSize.Compact)
                }
            }
        }
    )
}

@Composable
fun AskNoModel(onGetModel: () -> Unit, modifier: Modifier = Modifier) {
    StateBlock(
        title = stringResource(R.string.ask_no_model_title),
        body = stringResource(R.string.ask_no_model_body),
        modifier = modifier.padding(20.dp),
        actions = { SkaldPill(stringResource(R.string.ask_get_model), onGetModel, size = PillSize.Compact) }
    )
}

@Composable
fun AskError(
    message: String,
    onRetry: () -> Unit,
    onChangeModel: () -> Unit,
    modifier: Modifier = Modifier,
    initiallyShowDetail: Boolean = false,
) {
    StateBlock(
        title = stringResource(R.string.ask_error_title),
        body = stringResource(R.string.ask_error_body),
        detail = message,
        initiallyShowDetail = initiallyShowDetail,
        modifier = modifier.padding(20.dp),
        actions = {
            SkaldPill(stringResource(R.string.up_next_try_again), onRetry, size = PillSize.Compact)
            SkaldPill(stringResource(R.string.ask_change_model), onChangeModel, tone = PillTone.Outline, size = PillSize.Compact)
        }
    )
}

@Composable
fun RankingTesting(modifier: Modifier = Modifier) {
    OrbWorking(stringResource(R.string.ranking_testing), stringResource(R.string.ranking_testing_detail), modifier)
}

@Composable
fun RankingEmpty(onRun: () -> Unit, modifier: Modifier = Modifier) {
    StateBlock(
        title = stringResource(R.string.ranking_empty_title),
        body = stringResource(R.string.ai_hardware_ranking_empty),
        modifier = modifier.padding(20.dp),
        actions = { SkaldPill(stringResource(R.string.ai_hardware_run), onRun, size = PillSize.Compact) }
    )
}

@Composable
fun RankingError(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    StateBlock(
        title = stringResource(R.string.ranking_error_title),
        body = stringResource(R.string.ranking_error_body),
        detail = message,
        modifier = modifier.padding(20.dp),
        actions = { SkaldPill(stringResource(R.string.up_next_try_again), onRetry, size = PillSize.Compact) }
    )
}

/** Hub search in flight: skeleton rows the shape of real results, never a spinner. */
@Composable
fun ModelSearchLoading(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        repeat(4) { i ->
            val shape = when (i) {
                0 -> RoundedCornerShape(24.dp, 24.dp, 8.dp, 8.dp)
                3 -> RoundedCornerShape(8.dp, 8.dp, 24.dp, 24.dp)
                else -> RoundedCornerShape(8.dp)
            }
            Skeleton(shape, Modifier.fillMaxWidth().height(72.dp))
        }
    }
}

@Composable
fun ModelSearchEmpty(modifier: Modifier = Modifier) {
    StateBlock(
        title = stringResource(R.string.model_browser_no_results),
        body = stringResource(R.string.model_browser_empty_body),
        modifier = modifier.padding(20.dp)
    )
}

@Composable
fun ModelSearchError(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    StateBlock(
        title = stringResource(R.string.model_browser_error_title),
        body = stringResource(R.string.model_browser_error_body),
        detail = message,
        modifier = modifier.padding(20.dp),
        actions = { SkaldPill(stringResource(R.string.up_next_try_again), onRetry, size = PillSize.Compact) }
    )
}

@Composable
fun CharacterLoading(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Skeleton(RoundedCornerShape(28.dp), Modifier.size(160.dp).align(Alignment.CenterHorizontally))
        Skeleton(RoundedCornerShape(12.dp), Modifier.fillMaxWidth(0.6f).height(28.dp))
        Skeleton(RoundedCornerShape(24.dp), Modifier.fillMaxWidth().height(96.dp))
        Text(
            stringResource(R.string.character_loading),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
