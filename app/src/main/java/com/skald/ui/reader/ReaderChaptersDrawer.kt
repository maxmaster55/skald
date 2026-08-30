/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.reader

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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

@Composable
fun ReaderChaptersDrawer(
    show: Boolean,
    chapters: List<Chapter>,
    currentChapter: Chapter?,
    currentChapterProgress: Float,
    scrollToChapter: (ReaderEvent.OnScrollToChapter) -> Unit,
    dismissDrawer: (ReaderEvent.OnDismissDrawer) -> Unit
) {
    // EPUB navigation maps often put every real chapter below one synthetic
    // parent. Collapsing nested entries made that valid book look as if it had
    // only one chapter. The drawer is already lazy, so keep the complete
    // outline visible and communicate hierarchy with indentation instead.
    val startIndex = chapters.indexOfFirst { it.id == currentChapter?.id }
        .coerceAtLeast(0)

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
        items(chapters, key = { it.id }) { chapter ->
            ModalDrawerSelectableItem(
                selected = chapter.id == currentChapter?.id,
                onClick = {
                    scrollToChapter(ReaderEvent.OnScrollToChapter(chapter = chapter))
                    dismissDrawer(ReaderEvent.OnDismissDrawer)
                }
            ) {
                if (chapter.nested) Spacer(modifier = Modifier.width(18.dp))
                StyledText(
                    text = chapter.title,
                    modifier = Modifier.weight(1f),
                    maxLines = 2
                )

                if (chapter.id == currentChapter?.id) {
                    Spacer(modifier = Modifier.width(18.dp))
                    StyledText(text = "${currentChapterProgress.calculateProgress(0)}%")
                }
            }
        }
    }
}
