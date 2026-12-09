/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.reader

import androidx.compose.runtime.Immutable
import com.skald.domain.model.analysis.Highlight
import com.skald.domain.model.analysis.HighlightStyle
import com.skald.domain.model.reader.ReaderText.Chapter
import com.skald.presentation.reader.model.Checkpoint

@Immutable
sealed class ReaderEvent {

    data object OnLoadText : ReaderEvent()

    data object OnRestoreScroll : ReaderEvent()

    /** The last saved line is on screen ([atEnd]) or scrolled away from. */
    data class OnEndVisible(val atEnd: Boolean) : ReaderEvent()

    /** Fetch the next chapter from the source (also Try again). */
    data object OnReadNextChapter : ReaderEvent()

    /** Leave a chapter error and keep reading what is saved. */
    data object OnBackToSaved : ReaderEvent()

    data class OnMenuVisibility(
        val show: Boolean,
        val saveCheckpoint: Boolean
    ) : ReaderEvent()

    data class OnChangeProgress(
        val progress: Float,
        val firstVisibleItemIndex: Int,
        val firstVisibleItemOffset: Int
    ) : ReaderEvent()

    data class OnUpdateChapter(
        val index: Int
    ) : ReaderEvent()

    data class OnScrollToChapter(
        val chapter: Chapter
    ) : ReaderEvent()

    data class OnScroll(
        val progress: Float
    ) : ReaderEvent()

    /** Write the current position now (the screen stopped); drops the save debounce. */
    data object OnSaveProgress : ReaderEvent()

    data class OnRestoreCheckpoint(
        val checkpoint: Checkpoint
    ) : ReaderEvent()

    data class OnLeave(
        val navigate: () -> Unit
    ) : ReaderEvent()

    data class OnOpenTranslator(
        val textToTranslate: String,
        val translateWholeParagraph: Boolean
    ) : ReaderEvent()

    data class OnOpenShareApp(
        val textToShare: String
    ) : ReaderEvent()

    data class OnOpenWebBrowser(
        val textToSearch: String
    ) : ReaderEvent()

    data class OnOpenDictionary(
        val textToDefine: String
    ) : ReaderEvent()

    data object OnShowSettingsBottomSheet : ReaderEvent()

    data object OnDismissBottomSheet : ReaderEvent()

    data object OnShowChaptersDrawer : ReaderEvent()

    data object OnDismissDrawer : ReaderEvent()

    data object OnNavigateBack : ReaderEvent()

    data class OnNavigateToBookInfo(
        val changePath: Boolean
    ) : ReaderEvent()

    /* ---- selection and highlights ---- */

    /** Selected text arrives from the toolbar; the model works out where it is. */
    data class OnHighlightSelection(
        val selectedText: String,
        val style: HighlightStyle = HighlightStyle.YELLOW,
        val asQuote: Boolean = false
    ) : ReaderEvent()

    data class OnAskAiAboutSelection(val selectedText: String) : ReaderEvent()

    data class OnAskAiQuestion(val question: String) : ReaderEvent()

    data object OnDismissAskAi : ReaderEvent()

    data class OnSearchSelection(val selectedText: String) : ReaderEvent()

    data class OnShowHighlight(val highlight: Highlight) : ReaderEvent()

    data object OnDismissHighlight : ReaderEvent()

    data class OnDeleteHighlight(val id: Long) : ReaderEvent()

    data class OnUpdateHighlight(val highlight: Highlight) : ReaderEvent()
}