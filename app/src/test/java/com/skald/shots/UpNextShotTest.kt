/*
 * Skald — Up Next home in every library phase, light and dark.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.shots

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.skald.core.ui.UIText
import com.skald.domain.model.history.History
import com.skald.domain.model.library.Book
import com.skald.ui.library.upnext.BecauseYouReadRail
import com.skald.ui.library.upnext.UpNextEmpty
import com.skald.ui.library.upnext.UpNextError
import com.skald.ui.library.upnext.UpNextHeading
import com.skald.ui.library.upnext.UpNextHero
import com.skald.ui.library.upnext.UpNextLoading
import com.skald.ui.library.upnext.UpNextOfflineNotice
import com.skald.ui.library.upnext.becauseYouRead
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

internal const val NOW = 1_765_200_000_000L

internal fun book(id: Int, title: String, author: String, progress: Float, shelf: Int = 1) = Book(
    id = id,
    title = title,
    author = UIText.StringValue(author),
    description = null,
    filePath = "/books/$id.epub",
    coverImage = null,
    scrollIndex = 0,
    scrollOffset = 0,
    progress = progress,
    lastOpened = NOW - id * 3_600_000L,
    categories = listOf(shelf)
)

internal val sampleBooks = listOf(
    book(1, "Lord of the Mysteries", "Cuttlefish That Loves Diving", 0.3f),
    book(2, "The Wandering Inn", "pirateaba", 0.62f),
    book(3, "Mother of Learning", "nobody103", 0.11f),
    book(4, "Super Supportive", "Sleyca", 0.84f),
    book(5, "Beware of Chicken", "Casualfarmer", 0f),
    book(6, "Practical Guide to Evil", "ErraticErrata", 0f),
)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = PHONE)
class UpNextShotTest {

    @Test
    fun loading() = shoot("UpNext-Loading") { UpNextLoading() }

    @Test
    fun empty() = shoot("UpNext-Empty") { UpNextEmpty(onAddBooks = {}) }

    @Test
    fun content() = shoot("UpNext-Content") {
        val current = sampleBooks.first()
        Column(Modifier.padding(top = 8.dp)) {
            UpNextHeading(inProgress = 4, modifier = Modifier.padding(bottom = 10.dp))
            UpNextHero(
                history = History(id = 1, book = current, time = NOW - 2 * 3_600_000L),
                now = NOW,
                onContinue = {},
                onDetails = {}
            )
            BecauseYouReadRail(current = current, books = becauseYouRead(current, sampleBooks), onOpen = {})
        }
    }

    @Test
    fun error() = shoot("UpNext-Error") {
        UpNextError(
            message = "database is locked (SQLITE_BUSY)",
            onRetry = {},
            onOpenSettings = {},
            initiallyShowDetail = true
        )
    }

    @Test
    fun offline() = shoot("UpNext-Offline") {
        val current = sampleBooks.first()
        Column(Modifier.padding(top = 8.dp)) {
            UpNextHeading(inProgress = 4, offline = true, modifier = Modifier.padding(bottom = 10.dp))
            UpNextOfflineNotice(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 14.dp))
            UpNextHero(
                history = History(id = 1, book = current, time = NOW - 2 * 3_600_000L),
                now = NOW,
                onContinue = {},
                onDetails = {},
                offline = true
            )
        }
    }
}
