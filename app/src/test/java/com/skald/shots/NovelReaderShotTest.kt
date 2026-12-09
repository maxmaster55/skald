/*
 * Skald — online-novel states: reader end card (caught up, more online,
 * fetching, chapter error) and the novel page source notice, light and dark.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.shots

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.skald.core.ui.UIText
import com.skald.presentation.book_info.CatalogPhase
import com.skald.presentation.reader.ReaderPhase
import com.skald.ui.states.ReaderEndCard
import com.skald.ui.states.SourceNotice
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val PARAGRAPH =
    "Klein closed the notebook and listened to the rain. Somewhere below, the landlady's kettle began " +
        "to sing, and the gaslight in the corridor stuttered once, as if it, too, had remembered something."

@Composable
private fun ReaderPage(phase: ReaderPhase, saved: Int = 412, known: Int = 1394) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            "Chapter $saved",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )
        repeat(3) {
            Text(PARAGRAPH, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground)
        }
        ReaderEndCard(
            phase = phase,
            lastChapter = saved,
            known = known,
            source = "Webnovel",
            onReadNext = {},
            onBackToSaved = {},
            onBackToNovel = {},
            initiallyShowDetail = true
        )
    }
}

@Composable
private fun NovelPage(phase: CatalogPhase) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "1,394 chapters · 25 saved",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        SourceNotice(
            phase = phase,
            onRetry = {},
            onOpenSources = {},
            onDismiss = {},
            initiallyShowDetail = true,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        listOf("412 · The Tarot Club Convenes", "413 · A Letter From Tingen", "414 · The Night Watch").forEach {
            Text(
                it,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = PHONE)
class NovelReaderShotTest {

    @Test
    fun readerMoreOnline() = shoot("Reader-EndOfAvailable") { ReaderPage(ReaderPhase.EndOfAvailable) }

    @Test
    fun readerCaughtUp() = shoot("Reader-CaughtUp") { ReaderPage(ReaderPhase.EndOfAvailable, 2334, 2334) }

    @Test
    fun readerFetching() = shoot("Reader-FetchingChapter") { ReaderPage(ReaderPhase.FetchingChapter(412)) }

    @Test
    fun readerChapterError() = shoot("Reader-ChapterError") {
        ReaderPage(ReaderPhase.ChapterError(412, UIText.StringValue("HTTP 503 Service Unavailable (webnovel.com)")))
    }

    @Test
    fun novelSourceDisabled() = shoot("Novel-SourceDisabled") { NovelPage(CatalogPhase.SourceDisabled("Rulate")) }

    @Test
    fun novelSourceFailed() = shoot("Novel-SourceFailed") {
        NovelPage(CatalogPhase.Failed("Webnovel", UIText.StringValue("SocketTimeoutException: timeout after 15000 ms")))
    }
}
