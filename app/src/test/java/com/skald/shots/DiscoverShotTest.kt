/*
 * Skald — Discover screens (Browse, History, Online) in their designed
 * Loading / Empty / Error / Offline states, light and dark.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.shots

import android.app.Application
import androidx.compose.foundation.layout.Column
import com.skald.presentation.online.CatalogFeed
import com.skald.presentation.online.CatalogScope
import com.skald.ui.browse.BrowseEmpty
import com.skald.ui.browse.BrowseError
import com.skald.ui.browse.BrowseLoading
import com.skald.ui.common.components.header.ScreenHeader
import com.skald.ui.history.HistoryEmpty
import com.skald.ui.history.HistoryError
import com.skald.ui.history.HistoryLoading
import com.skald.ui.online.OnlineFeedEmpty
import com.skald.ui.online.OnlineFeedError
import com.skald.ui.online.OnlineFeedLoading
import com.skald.ui.online.OnlineFeedOffline
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = PHONE)
class DiscoverShotTest {

    @Test
    fun browseLoading() = shoot("Browse-Loading") {
        Column { ScreenHeader("Browse", subtitle = "Files on this phone"); BrowseLoading() }
    }

    @Test
    fun browseEmpty() = shoot("Browse-Empty") {
        Column { ScreenHeader("Browse", subtitle = "Files on this phone"); BrowseEmpty(onSetUpScanning = {}) }
    }

    @Test
    fun browseError() = shoot("Browse-Error") {
        Column {
            ScreenHeader("Browse", subtitle = "Files on this phone")
            BrowseError(
                detail = "java.io.FileNotFoundException: /storage/emulated/0/Books: open failed: EACCES",
                onRetry = {},
                onScanSettings = {},
                initiallyShowDetail = true
            )
        }
    }

    @Test
    fun historyLoading() = shoot("History-Loading") {
        Column { ScreenHeader("History"); HistoryLoading() }
    }

    @Test
    fun historyEmpty() = shoot("History-Empty") {
        Column { ScreenHeader("History"); HistoryEmpty(onBrowse = {}) }
    }

    @Test
    fun historyError() = shoot("History-Error") {
        Column {
            ScreenHeader("History")
            HistoryError(detail = "android.database.sqlite.SQLiteException: no such table", onRetry = {})
        }
    }

    @Test
    fun onlineLoading() = shoot("Online-Loading") {
        Column { ScreenHeader("Online catalogs", subtitle = "Searching 2 pinned catalogs", onBack = {}); OnlineFeedLoading() }
    }

    @Test
    fun onlineEmpty() = shoot("Online-Empty") {
        Column { ScreenHeader("Online catalogs", onBack = {}); OnlineFeedEmpty(onRetry = {}) }
    }

    @Test
    fun onlineError() = shoot("Online-Error") {
        Column {
            ScreenHeader("Online catalogs", subtitle = "Searching 2 pinned catalogs", onBack = {})
            OnlineFeedError(
                failed = CatalogFeed.Failed(
                    detail = "java.net.SocketTimeoutException: gutenberg.org timed out after 15000ms",
                    scope = CatalogScope.Pinned
                ),
                onRetry = {},
                initiallyShowDetail = true
            )
        }
    }

    @Test
    fun onlineOffline() = shoot("Online-Offline") {
        Column { ScreenHeader("Online catalogs", onBack = {}); OnlineFeedOffline(onRetry = {}) }
    }
}
