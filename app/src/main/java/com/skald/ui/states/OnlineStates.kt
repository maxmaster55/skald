/*
 * Skald — online-novel state surfaces: the novel page's source notice and the
 * reader's end-of-saved-text card (caught up, fetching, chapter error).
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.states

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.presentation.book_info.CatalogPhase
import com.skald.presentation.reader.ReaderPhase
import com.skald.ui.common.components.pill.PillSize
import com.skald.ui.common.components.pill.PillTone
import com.skald.ui.common.components.pill.SkaldPill
import com.skald.ui.common.components.state.StateBlock

private val CardShape = RoundedCornerShape(20.dp)

/**
 * Novel page notice for a source that failed or is switched off. Saved
 * chapters stay readable underneath, so the copy says so.
 */
@Composable
fun SourceNotice(
    phase: CatalogPhase,
    onRetry: () -> Unit,
    onOpenSources: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    initiallyShowDetail: Boolean = false,
) {
    Surface(
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = CardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        when (phase) {
            is CatalogPhase.SourceDisabled -> StateBlock(
                title = stringResource(R.string.source_disabled_title, phase.source),
                body = stringResource(R.string.source_disabled_body, phase.source),
                modifier = Modifier.padding(20.dp),
                actions = {
                    SkaldPill(stringResource(R.string.source_open_sources), onOpenSources, size = PillSize.Compact)
                    SkaldPill(
                        stringResource(R.string.source_not_now),
                        onDismiss,
                        tone = PillTone.Outline,
                        size = PillSize.Compact
                    )
                }
            )

            is CatalogPhase.Failed -> StateBlock(
                title = stringResource(R.string.source_failed_title, phase.source),
                body = stringResource(R.string.source_failed_body),
                detail = phase.message.asString(),
                initiallyShowDetail = initiallyShowDetail,
                modifier = Modifier.padding(20.dp),
                actions = {
                    SkaldPill(stringResource(R.string.up_next_try_again), onRetry, size = PillSize.Compact)
                    SkaldPill(
                        stringResource(R.string.source_not_now),
                        onDismiss,
                        tone = PillTone.Outline,
                        size = PillSize.Compact
                    )
                }
            )

            else -> Unit
        }
    }
}

/**
 * Card under the last saved line of an online novel. [lastChapter] is the
 * 1-based number of the last saved chapter, [known] how many the source lists.
 */
@Composable
fun ReaderEndCard(
    phase: ReaderPhase,
    lastChapter: Int,
    known: Int,
    source: String,
    onReadNext: () -> Unit,
    onBackToSaved: () -> Unit,
    onBackToNovel: () -> Unit,
    modifier: Modifier = Modifier,
    initiallyShowDetail: Boolean = false,
) {
    Surface(
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = CardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.reader_end_of_chapter, lastChapter),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            when (phase) {
                is ReaderPhase.FetchingChapter -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(
                        stringResource(R.string.reader_fetching_chapter, phase.position + 1, source),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                is ReaderPhase.ChapterError -> StateBlock(
                    title = stringResource(R.string.reader_chapter_error_title, phase.position + 1),
                    body = stringResource(R.string.reader_chapter_error_body, source),
                    detail = phase.message.asString(),
                    initiallyShowDetail = initiallyShowDetail,
                    actions = {
                        SkaldPill(stringResource(R.string.up_next_try_again), onReadNext, size = PillSize.Compact)
                        SkaldPill(
                            stringResource(R.string.reader_back_to_chapter, lastChapter),
                            onBackToSaved,
                            tone = PillTone.Outline,
                            size = PillSize.Compact
                        )
                    }
                )

                else -> if (known > lastChapter) {
                    StateBlock(
                        title = pluralStringResource(R.plurals.reader_more_online_title, known - lastChapter, known - lastChapter),
                        body = stringResource(R.string.reader_more_online_body, source),
                        actions = {
                            SkaldPill(
                                stringResource(R.string.reader_read_chapter, lastChapter + 1),
                                onReadNext,
                                size = PillSize.Compact
                            )
                            SkaldPill(
                                stringResource(R.string.reader_back_to_novel),
                                onBackToNovel,
                                tone = PillTone.Outline,
                                size = PillSize.Compact
                            )
                        }
                    )
                } else {
                    StateBlock(
                        title = stringResource(R.string.reader_caught_up_title),
                        body = stringResource(R.string.reader_caught_up_body, lastChapter, source),
                        actions = {
                            SkaldPill(stringResource(R.string.reader_back_to_novel), onBackToNovel, size = PillSize.Compact)
                        }
                    )
                }
            }
        }
    }
}
