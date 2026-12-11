/*
 * Skald — LoadMachine and CatalogFeedMachine transitions.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.core

import com.skald.domain.network.NetworkStatus
import com.skald.presentation.online.CatalogFeed
import com.skald.presentation.online.CatalogFeedEvent
import com.skald.presentation.online.CatalogFeedMachine
import com.skald.presentation.online.CatalogScope
import org.junit.Assert.assertEquals
import org.junit.Test

class LoadMachineTest {

    private fun reduce(phase: LoadPhase, event: LoadEvent) = LoadMachine.reduce(phase, event).state

    @Test
    fun `a skeleton load from Ready shows Loading`() {
        assertEquals(LoadPhase.Loading, reduce(LoadPhase.Ready, LoadEvent.Started(showSkeleton = true)))
    }

    @Test
    fun `a background reload keeps the list on screen`() {
        assertEquals(LoadPhase.Ready, reduce(LoadPhase.Ready, LoadEvent.Started(showSkeleton = false)))
    }

    @Test
    fun `a background reload from Failed still shows Loading`() {
        assertEquals(LoadPhase.Loading, reduce(LoadPhase.Failed("x"), LoadEvent.Started(showSkeleton = false)))
    }

    @Test
    fun `success and failure settle the phase`() {
        assertEquals(LoadPhase.Ready, reduce(LoadPhase.Loading, LoadEvent.Succeeded))
        assertEquals(LoadPhase.Failed("boom"), reduce(LoadPhase.Loading, LoadEvent.Failed("boom")))
    }

    private fun feed(event: CatalogFeedEvent) = CatalogFeedMachine.reduce(CatalogFeed.Loading, event).state

    @Test
    fun `a fetch failure online blames the catalog with its scope`() {
        assertEquals(
            CatalogFeed.Failed("t", CatalogScope.Pinned),
            feed(CatalogFeedEvent.FetchFailed("t", CatalogScope.Pinned, NetworkStatus.Online))
        )
    }

    @Test
    fun `a fetch failure with no network reads as offline`() {
        assertEquals(
            CatalogFeed.Offline,
            feed(CatalogFeedEvent.FetchFailed("t", CatalogScope.Single, NetworkStatus.Offline))
        )
    }

    @Test
    fun `start and answer move through Loading to Ready`() {
        assertEquals(CatalogFeed.Loading, CatalogFeedMachine.reduce(CatalogFeed.Offline, CatalogFeedEvent.Started).state)
        assertEquals(CatalogFeed.Ready, feed(CatalogFeedEvent.Answered))
    }
}
