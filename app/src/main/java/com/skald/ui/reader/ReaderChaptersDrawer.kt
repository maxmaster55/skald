/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.reader

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.core.helpers.calculateProgress
import com.skald.domain.model.reader.ReaderText.Chapter
import com.skald.presentation.reader.ReaderEvent
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.common.components.modal_drawer.ModalDrawer
import com.skald.ui.common.components.modal_drawer.ModalDrawerSelectableItem
import com.skald.ui.common.components.modal_drawer.ModalDrawerTitleItem
import com.skald.ui.common.helpers.noRippleClickable
import com.skald.ui.reader.model.ExpandableChapter
import com.skald.ui.theme.ExpandingTransition

private fun List<ExpandableChapter>.itemIndexOf(chapter: Chapter?): Int {
    if (chapter == null) return 0

    var itemIndex = 0
    for (expandableChapter in this) {
        if (expandableChapter.parent.id == chapter.id) return itemIndex
        itemIndex++

        val childIndex = expandableChapter.chapters
            ?.indexOfFirst { it.id == chapter.id }
            ?: -1
        if (childIndex >= 0) return itemIndex + childIndex

        itemIndex += expandableChapter.chapters?.size ?: 0
    }
    return 0
}

@Composable
fun ReaderChaptersDrawer(
    show: Boolean,
    chapters: List<Chapter>,
    currentChapter: Chapter?,
    currentChapterProgress: Float,
    scrollToChapter: (ReaderEvent.OnScrollToChapter) -> Unit,
    dismissDrawer: (ReaderEvent.OnDismissDrawer) -> Unit
) {
    val expandableChapters = remember(show, chapters, currentChapter) {
        mutableStateListOf<ExpandableChapter>().apply {
            var index = 0
            while (index < chapters.size) {
                val chapter = chapters.getOrNull(index) ?: continue
                when (chapter.nested) {
                    false -> {
                        // Build the child range in the same pass as the parent
                        // traversal. Repeated suffix scans become quadratic for
                        // books with many chapters and make the drawer appear
                        // to hang while it is being opened.
                        val children = buildList {
                            var childIndex = index + 1
                            while (childIndex < chapters.size && chapters[childIndex].nested) {
                                add(chapters[childIndex])
                                childIndex++
                            }
                        }
                        add(
                            ExpandableChapter(
                                parent = chapter,
                                expanded = chapter.id == currentChapter?.id ||
                                        children.any { it.id == currentChapter?.id },
                                chapters = children.takeIf { it.isNotEmpty() }
                            )
                        )
                        index += children.size + 1
                    }

                    true -> {
                        add(
                            ExpandableChapter(
                                parent = chapter.copy(nested = false),
                                expanded = false,
                                chapters = null
                            )
                        )
                        index++
                    }
                }
            }
        }
    }

    val startIndex = remember(expandableChapters, currentChapter?.id) {
        expandableChapters.itemIndexOf(currentChapter)
    }

    ModalDrawer(
        show = show,
        startIndex = startIndex,
        onDismissRequest = { dismissDrawer(ReaderEvent.OnDismissDrawer) },
        header = {
            ModalDrawerTitleItem(
                title = stringResource(id = R.string.chapters)
            )
        }
    ) {
        expandableChapters.forEach { expandableChapter ->
            item {
                ModalDrawerSelectableItem(
                    selected = expandableChapter.parent.id == currentChapter?.id,
                    onClick = {
                        scrollToChapter(
                            ReaderEvent.OnScrollToChapter(
                                chapter = expandableChapter.parent
                            )
                        )
                        dismissDrawer(ReaderEvent.OnDismissDrawer)
                    }
                ) {
                    StyledText(
                        text = expandableChapter.parent.title,
                        modifier = Modifier.weight(1f),
                        maxLines = 1
                    )

                    if (expandableChapter.parent.id == currentChapter?.id) {
                        Spacer(modifier = Modifier.width(18.dp))
                        StyledText(text = "${currentChapterProgress.calculateProgress(0)}%")
                    }

                    if (!expandableChapter.chapters.isNullOrEmpty()) {
                        Spacer(modifier = Modifier.width(18.dp))
                        Icon(
                            imageVector = Icons.Outlined.ArrowDropUp,
                            modifier = Modifier
                                .size(24.dp)
                                .noRippleClickable {
                                    expandableChapters.indexOf(expandableChapter)
                                        .also { chapterIndex ->
                                            if (chapterIndex == -1) return@noRippleClickable
                                            expandableChapters[chapterIndex] =
                                                expandableChapter.copy(
                                                    expanded = !expandableChapter.expanded
                                                )
                                        }
                                }
                                .rotate(
                                    animateFloatAsState(
                                        targetValue = if (expandableChapter.expanded) 0f else -180f
                                    ).value
                                ),
                            contentDescription = stringResource(
                                id = if (expandableChapter.expanded) R.string.collapse_content_desc
                                else R.string.expand_content_desc
                            )
                        )
                    }
                }
            }

            if (!expandableChapter.chapters.isNullOrEmpty()) {
                items(expandableChapter.chapters) { chapter ->
                    ExpandingTransition(visible = expandableChapter.expanded) {
                        ModalDrawerSelectableItem(
                            selected = chapter.id == currentChapter?.id,
                            onClick = {
                                scrollToChapter(
                                    ReaderEvent.OnScrollToChapter(
                                        chapter = chapter
                                    )
                                )
                                dismissDrawer(ReaderEvent.OnDismissDrawer)
                            }
                        ) {
                            Spacer(modifier = Modifier.width(18.dp))

                            StyledText(
                                text = chapter.title,
                                modifier = Modifier.weight(1f),
                                maxLines = 1
                            )

                            if (chapter.id == currentChapter?.id) {
                                Spacer(modifier = Modifier.width(18.dp))
                                StyledText(text = "${currentChapterProgress.calculateProgress(0)}%")
                            }
                        }
                    }
                }
            }
        }
    }
}