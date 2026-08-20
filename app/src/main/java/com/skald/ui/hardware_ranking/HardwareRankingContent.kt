/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.hardware_ranking

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.data.compute.ComputeJob
import com.skald.presentation.hardware_ranking.HardwareRankingState
import com.skald.presentation.hardware_ranking.RankedResult
import com.skald.ui.common.components.common.AnimatedVisibility
import com.skald.ui.common.components.common.LazyColumnWithScrollbar
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.common.components.top_bar.collapsibleTopAppBarScrollBehavior
import com.skald.ui.navigator.NavigatorBackIconButton
import com.skald.ui.settings.components.SettingsSectionHeader
import kotlinx.coroutines.delay

/**
 * The measured truth about this phone's hardware, in one place.
 *
 * The AI settings screen buries each result one collapsed row at a time inside
 * a per-model card. This is the ranked view: every job that has been measured,
 * fastest first, with the winner of each section given real visual weight.
 *
 * Two honesty rules the whole screen is built around:
 *  - a number is only shown when a [com.skald.data.compute.ComputeReport] was
 *    produced by running the work — never inferred, never rounded up;
 *  - untested models are listed as exactly that. "Not yet tested" is a fact
 *    about history, not a judgement on the model.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HardwareRankingContent(
    state: HardwareRankingState,
    onRunBenchmark: () -> Unit,
    onBack: () -> Unit
) {
    val (scrollBehavior, listState) = TopAppBarDefaults.collapsibleTopAppBarScrollBehavior()

    val rankedByJob = state.rankedByJob

    // Rows that have already been shown once. A model that was just measured
    // reads as "landed" the first time its section recomposes, so its slide-in
    // and flash fire exactly once — never again on a later recomposition or
    // when it scrolls back into view.
    val appearedKeys = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(rankedByJob) {
        rankedByJob.forEach { (job, results) ->
            results.forEach { result ->
                appearedKeys.getOrPut("${job.name}/${result.report.engineId}") { false }
            }
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .windowInsetsPadding(WindowInsets.navigationBars),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            LargeTopAppBar(
                title = { StyledText(stringResource(R.string.ai_hardware_ranking_title)) },
                navigationIcon = { NavigatorBackIconButton(navigateBack = onBack) },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = paddingValues.calculateTopPadding())
        ) {
            // One shared, always-in-sight "a sweep is running" signal. It is
            // indeterminate because the sweep itself reports no percentage to
            // fake one from — it just marks whole sections done as they land.
            AnimatedVisibility(
                visible = state.benchmarking,
                modifier = Modifier.fillMaxWidth(),
                enter = fadeIn(tween(200)) + expandVertically(tween(200)),
                exit = fadeOut(tween(200)) + shrinkVertically(tween(200))
            ) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }

            LazyColumnWithScrollbar(
                modifier = Modifier
                    .fillMaxSize(),
                parentModifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(vertical = 16.dp)
            ) {
                item(key = "run") {
                    RunTestBlock(benchmarking = state.benchmarking, onRunBenchmark = onRunBenchmark)
                }

                JOB_ORDER.forEach { job ->
                    val results = rankedByJob[job].orEmpty()
                    if (results.isNotEmpty()) {
                        item(key = "header-${job.name}") {
                            SettingsSectionHeader(stringResource(job.displayNameRes))
                        }
                        val maxMs = results.maxOf { it.report.winner?.msPerOp ?: 0.0 }
                        itemsIndexed(
                            results,
                            key = { _, result -> "${job.name}/${result.report.engineId}" }
                        ) { index, result ->
                            val key = "${job.name}/${result.report.engineId}"
                            RankedRow(
                                rank = index + 1,
                                result = result,
                                maxMs = maxMs,
                                landed = appearedKeys[key] == null,
                                // Placement springs reorder rows smoothly when a
                                // faster model lands; the default fade-in covers
                                // a row's first appearance.
                                modifier = Modifier.animateItem()
                            )
                        }
                    }
                }

                if (state.untested.isNotEmpty()) {
                    item(key = "untested-header") {
                        Column {
                            SettingsSectionHeader(stringResource(R.string.ai_hardware_ranking_untested))
                            StyledText(
                                text = stringResource(R.string.ai_hardware_ranking_untested_hint),
                                modifier = Modifier.padding(horizontal = 20.dp),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                    itemsIndexed(
                        state.untested,
                        key = { index, _ -> "untested/$index" }
                    ) { _, (name, _) ->
                        UntestedRow(name)
                    }
                }

                if (rankedByJob.isEmpty() && state.untested.isEmpty() && !state.benchmarking) {
                    item(key = "empty") {
                        EmptyState()
                    }
                }
            }
        }
    }
}

/** The screen's whole reason to exist: run (or keep running) the test. */
@Composable
private fun RunTestBlock(benchmarking: Boolean, onRunBenchmark: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
    ) {
        Button(
            onClick = { if (!benchmarking) onRunBenchmark() },
            enabled = !benchmarking,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (benchmarking) {
                    // The button is disabled while running, so the spinner rides
                    // on the disabled container — content-colored, not primary,
                    // or it would vanish against the tinted background.
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        strokeWidth = 2.5.dp
                    )
                }
                StyledText(
                    text = stringResource(
                        if (benchmarking) R.string.ai_hardware_running
                        else R.string.ai_hardware_run
                    ),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        StyledText(
            text = stringResource(R.string.ai_hardware_desc),
            style = MaterialTheme.typography.bodySmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
    }
}

/**
 * One model's place in a section's ranking.
 *
 * Position one is given the section's accent: a primary container, a bolder
 * label and a filled rank marker. Every other entry stays on the muted card the
 * app uses elsewhere. [maxMs] is the section's slowest measured time, so the
 * bar below each row reads as relative time — the winner's is the shortest.
 *
 * [landed] is true only for the first composition of a freshly measured row:
 * it is captured once, then the row slides in, keeps a brief highlight, and
 * settles back to its resting color. Later recompositions and scrolls back
 * into view never repeat it.
 */
@Composable
private fun RankedRow(
    rank: Int,
    result: RankedResult,
    maxMs: Double,
    landed: Boolean,
    modifier: Modifier = Modifier
) {
    val report = result.report
    val winner = report.winner
    val ms = winner?.msPerOp
    val first = rank == 1
    val labelColor = if (first) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    // The entrance runs exactly once per newly measured row: the highlight
    // holds for a beat (making the untested→tested move read as a landing,
    // not a list flip) and then fades back to the row's resting color.
    var flashActive by remember { mutableStateOf(landed) }
    LaunchedEffect(flashActive) {
        if (flashActive) {
            delay(ENTRANCE_HOLD_MS)
            flashActive = false
        }
    }
    // Slide the row up from a small offset while it fades in. Landed rows that
    // scroll back into view start fully in place, so they never re-slide.
    val slideIn = remember { Animatable(if (landed) 1f else 0f) }
    LaunchedEffect(flashActive) {
        if (flashActive) slideIn.animateTo(0f, tween(400, easing = FastOutSlowInEasing))
    }
    val restingColor = if (first) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val highlightColor = lerp(
        restingColor,
        MaterialTheme.colorScheme.primary,
        if (first) 0.30f else 0.22f
    )
    val containerColor by animateColorAsState(
        targetValue = if (flashActive) highlightColor else restingColor,
        animationSpec = tween(500, easing = FastOutSlowInEasing),
        label = "rankedRowContainer"
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .graphicsLayer {
                translationY = slideIn.value * 10.dp.toPx()
            },
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RankMarker(rank = rank, highlighted = first)
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StyledText(
                        text = result.label,
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = if (first) FontWeight.SemiBold else FontWeight.Normal,
                            color = labelColor
                        ),
                        maxLines = 1
                    )
                    // Only ever rendered when a report actually claims a win over
                    // the CPU — a speedup that was never measured is not shown.
                    val speedup = report.speedup
                    if (speedup != null) {
                        StyledText(
                            text = stringResource(
                                R.string.ai_hardware_ranking_speedup,
                                "%.1f".format(speedup)
                            ),
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                    }
                }
                if (ms != null) {
                    Spacer(Modifier.height(2.dp))
                    StyledText(
                        text = stringResource(
                            R.string.ai_hardware_ranking_backend_time,
                            report.chosen.name,
                            "%.1f".format(ms)
                        ),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = if (first) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        ),
                        maxLines = 1
                    )
                }
                Spacer(Modifier.height(8.dp))
                TimeBar(
                    fraction = if (maxMs > 0) (ms ?: 0.0) / maxMs else 0.0,
                    highlighted = first
                )
            }
        }
    }
}

/** Position marker: a number in a filled circle, primary for the section winner. */
@Composable
private fun RankMarker(rank: Int, highlighted: Boolean) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(
                if (highlighted) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceContainerHighest
            ),
        contentAlignment = Alignment.Center
    ) {
        StyledText(
            text = "$rank",
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.SemiBold,
                color = if (highlighted) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            ),
            maxLines = 1
        )
    }
}

/**
 * Relative time gauge: each row's measured milliseconds as a fraction of the
 * section's slowest. The winner's bar is the shortest, the slowest is full.
 */
@Composable
private fun TimeBar(fraction: Double, highlighted: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0.0, 1.0).toFloat())
                .height(4.dp)
                .background(
                    if (highlighted) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    }
                )
        )
    }
}

/** An installed-but-unmeasured model. Deliberately quiet: no claims, no rank. */
@Composable
private fun UntestedRow(name: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.outlineVariant)
        )
        Spacer(Modifier.size(12.dp))
        StyledText(
            text = name,
            style = MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            maxLines = 1
        )
    }
}

/** Nothing has run yet — the screen's one job is to get the user to run it. */
@Composable
private fun EmptyState() {
    StyledText(
        text = stringResource(R.string.ai_hardware_ranking_empty),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        style = MaterialTheme.typography.bodyMedium.copy(
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    )
}

/**
 * How long a freshly measured row keeps its landing highlight before fading
 * back to its resting card color.
 */
private const val ENTRANCE_HOLD_MS = 650L

/** Sections render in a fixed order no matter what the map happens to hold. */
private val JOB_ORDER = listOf(
    ComputeJob.SEARCH,
    ComputeJob.CHARACTERS,
    ComputeJob.QUESTIONS,
    ComputeJob.SPEECH
)

@get:StringRes
private val ComputeJob.displayNameRes: Int
    get() = when (this) {
        ComputeJob.SEARCH -> R.string.ai_job_search
        ComputeJob.CHARACTERS -> R.string.ai_job_characters
        ComputeJob.QUESTIONS -> R.string.ai_job_questions
        ComputeJob.SPEECH -> R.string.ai_job_speech
    }