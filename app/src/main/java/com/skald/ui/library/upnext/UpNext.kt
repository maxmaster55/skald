/*
 * Skald — Direction A "Up Next" home: continue hero, Because-you-read rail,
 * and the designed loading / empty / error / offline states of the library.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.library.upnext

import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.domain.model.library.Book
import com.skald.domain.model.history.History
import com.skald.ui.common.components.common.AsyncCoverImage
import com.skald.ui.common.components.cover.GeneratedCover
import com.skald.ui.common.components.pill.PillTone
import com.skald.ui.common.components.pill.SkaldPill
import com.skald.ui.common.components.skeleton.Skeleton
import com.skald.ui.common.components.state.StateBlock
import com.skald.ui.theme.Pill
import com.skald.ui.theme.nestedRadius

private val HeroOuter = 20.dp
private val HeroOuterBottom = 34.dp
private val HeroInset = 10.dp
private val HorizontalMargin = 20.dp

/** A book counts as "in progress" once started and until finished. */
fun Book.isInProgress(): Boolean = progress > 0f && progress < 1f

/**
 * Picks the rail under the hero: books that share a shelf with the one being
 * read, then the most recently opened, never the current book itself.
 */
fun becauseYouRead(current: Book, books: List<Book>): List<Book> {
    val others = books.filter { it.id != current.id }
    val sameShelf = others.filter { book -> book.categories.any { it in current.categories } }
    return (sameShelf + others.sortedByDescending { it.lastOpened ?: 0L }).distinctBy { it.id }.take(8)
}

@Composable
fun BookCover(book: Book, width: Int, height: Int, radius: Int, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(radius.dp)
    val sized = modifier.size(width.dp, height.dp).clip(shape)
    val cover = book.coverImage
    if (cover != null) {
        AsyncCoverImage(uri = cover, modifier = sized)
    } else {
        GeneratedCover(title = book.title, author = book.author.asString(), modifier = sized)
    }
}

@Composable
fun UpNextHeading(inProgress: Int, modifier: Modifier = Modifier, offline: Boolean = false) {
    Column(modifier.padding(horizontal = HorizontalMargin, vertical = 4.dp)) {
        Text(
            stringResource(R.string.up_next_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            if (offline) {
                pluralStringResource(R.plurals.up_next_offline_in_progress, inProgress, inProgress)
            } else {
                pluralStringResource(R.plurals.up_next_in_progress, inProgress, inProgress)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** The continue card. Radii nest: cover corner = card corner − inset. */
@Composable
fun UpNextHero(
    history: History,
    now: Long,
    onContinue: (Int) -> Unit,
    onDetails: (Int) -> Unit,
    modifier: Modifier = Modifier,
    offline: Boolean = false,
) {
    val book = history.book
    val percent = (book.progress * 100).toInt()
    val ago = DateUtils.getRelativeTimeSpanString(history.time, now, DateUtils.MINUTE_IN_MILLIS).toString()
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = HorizontalMargin)
            .clickable { onContinue(book.id) },
        shape = RoundedCornerShape(HeroOuter, HeroOuter, HeroOuterBottom, HeroOuterBottom),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.padding(HeroInset)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                BookCover(book, 104, 156, nestedRadius(HeroOuter, HeroInset).value.toInt())
                Column(Modifier.padding(top = 6.dp, end = 4.dp)) {
                    Text(
                        (
                            if (offline) stringResource(R.string.up_next_continue_saved)
                            else stringResource(R.string.up_next_continue_kicker, ago)
                        ).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        book.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        book.author.asString(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.up_next_percent_read, percent),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { book.progress },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(Pill.shape(6.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        strokeCap = StrokeCap.Round,
                        gapSize = 0.dp,
                        drawStopIndicator = {}
                    )
                }
            }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SkaldPill(
                    stringResource(R.string.up_next_continue),
                    onClick = { onContinue(book.id) },
                    icon = Icons.AutoMirrored.Outlined.MenuBook
                )
                SkaldPill(
                    stringResource(R.string.up_next_details),
                    onClick = { onDetails(book.id) },
                    tone = PillTone.Tonal,
                    icon = Icons.Outlined.Info
                )
            }
        }
    }
}

/** "Because you read …": small covers with the caption under the art, never on it. */
@Composable
fun BecauseYouReadRail(current: Book, books: List<Book>, onOpen: (Int) -> Unit, modifier: Modifier = Modifier) {
    if (books.isEmpty()) return
    Column(modifier) {
        SectionTitle(stringResource(R.string.up_next_because_you_read, current.title))
        LazyRow(
            contentPadding = PaddingValues(horizontal = HorizontalMargin),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(books, key = { it.id }) { book ->
                Column(Modifier.width(72.dp).clickable { onOpen(book.id) }) {
                    BookCover(book, 72, 108, 8)
                    Text(
                        book.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp).heightIn(min = 30.dp)
                    )
                    Text(
                        book.author.asString(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(start = HorizontalMargin, end = HorizontalMargin, top = 18.dp, bottom = 10.dp)
    )
}

/** Loading: heading, hero card and cover rail as skeletons, same geometry as Content. Never a spinner. */
@Composable
fun UpNextLoading(modifier: Modifier = Modifier) {
    val line = RoundedCornerShape(4.dp)
    Column(modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(Modifier.padding(horizontal = HorizontalMargin, vertical = 4.dp)) {
            Skeleton(line, Modifier.size(140.dp, 28.dp))
            Spacer(Modifier.height(8.dp))
            Skeleton(line, Modifier.size(120.dp, 14.dp))
        }
        Spacer(Modifier.height(14.dp))
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = HorizontalMargin),
            shape = RoundedCornerShape(HeroOuter, HeroOuter, HeroOuterBottom, HeroOuterBottom),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(Modifier.padding(HeroInset)) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Skeleton(RoundedCornerShape(nestedRadius(HeroOuter, HeroInset)), Modifier.size(104.dp, 156.dp))
                    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Skeleton(line, Modifier.fillMaxWidth(0.4f).height(12.dp))
                        Skeleton(line, Modifier.fillMaxWidth(0.8f).height(22.dp))
                        Skeleton(line, Modifier.fillMaxWidth(0.6f).height(14.dp))
                        Spacer(Modifier.height(10.dp))
                        Skeleton(Pill.shape(6.dp), Modifier.fillMaxWidth().height(6.dp))
                    }
                }
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Skeleton(Pill.shape(48.dp), Modifier.size(170.dp, 48.dp))
                    Skeleton(Pill.shape(48.dp), Modifier.size(110.dp, 48.dp))
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Box(Modifier.padding(horizontal = HorizontalMargin)) { Skeleton(line, Modifier.size(200.dp, 18.dp)) }
        Spacer(Modifier.height(10.dp))
        // Same geometry as BecauseYouReadRail: 72×108 covers, caption lines under the art.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = HorizontalMargin),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            repeat(4) {
                Column(Modifier.width(72.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Skeleton(RoundedCornerShape(8.dp), Modifier.size(72.dp, 108.dp))
                    Skeleton(line, Modifier.fillMaxWidth(0.9f).height(12.dp))
                    Skeleton(line, Modifier.fillMaxWidth(0.6f).height(10.dp))
                }
            }
        }
    }
}

/**
 * Offline notice above the cached home: what still works (saved chapters)
 * and what waits for the network. Announced politely when it appears.
 */
@Composable
fun UpNextOfflineNotice(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(HeroOuter),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Outlined.CloudOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.up_next_offline_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    stringResource(R.string.up_next_offline_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** First run: the library has no books yet. */
@Composable
fun UpNextEmpty(onAddBooks: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(top = 8.dp)) {
        UpNextHeading(inProgress = 0)
        StateBlock(
            title = stringResource(R.string.up_next_empty_title),
            body = stringResource(R.string.up_next_empty_body),
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 96.dp),
            actions = {
                SkaldPill(stringResource(R.string.up_next_add_books), onAddBooks)
            }
        )
    }
}

/** The library DB could not be read. Files on disk are untouched; say so. */
@Composable
fun UpNextError(
    message: String,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    initiallyShowDetail: Boolean = false,
) {
    Column(modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(Modifier.padding(horizontal = HorizontalMargin, vertical = 4.dp)) {
            Text(
                stringResource(R.string.up_next_title),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                stringResource(R.string.up_next_library_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        StateBlock(
            title = stringResource(R.string.up_next_error_title),
            body = stringResource(R.string.up_next_error_body),
            detail = message,
            initiallyShowDetail = initiallyShowDetail,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 96.dp),
            actions = {
                SkaldPill(stringResource(R.string.up_next_try_again), onRetry)
                SkaldPill(
                    stringResource(R.string.up_next_open_settings),
                    onOpenSettings,
                    tone = PillTone.Outline
                )
            }
        )
    }
}

