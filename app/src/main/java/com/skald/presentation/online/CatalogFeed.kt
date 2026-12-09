/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.online

import com.skald.domain.network.NetworkStatus
import com.skald.presentation.core.Transition

/** Which catalogs a failed fetch asked; the advice that unblocks the user differs. */
enum class CatalogScope {
    /** The selected catalog alone (popular, genre feed, or a one-catalog search). */
    Single,

    /** A search swept the pinned set and none of them answered. */
    Pinned
}

/**
 * The catalog feed of the Online screen. Replaces the `loading`, `error`
 * and `errorFromPinnedSearch` flags, whose combinations could not all be
 * drawn. Empty is [Ready] with no books.
 */
sealed interface CatalogFeed {
    data object Loading : CatalogFeed
    data object Ready : CatalogFeed
    data class Failed(val detail: String, val scope: CatalogScope) : CatalogFeed

    /** The fetch failed with no network: a connection problem, not a catalog one. */
    data object Offline : CatalogFeed
}

sealed interface CatalogFeedEvent {
    data object Started : CatalogFeedEvent
    data object Answered : CatalogFeedEvent
    data class FetchFailed(
        val detail: String,
        val scope: CatalogScope,
        val network: NetworkStatus
    ) : CatalogFeedEvent
}

object CatalogFeedMachine {
    fun reduce(feed: CatalogFeed, event: CatalogFeedEvent): Transition<CatalogFeed, Nothing> = when (event) {
        CatalogFeedEvent.Started -> Transition(CatalogFeed.Loading)
        CatalogFeedEvent.Answered -> Transition(CatalogFeed.Ready)
        is CatalogFeedEvent.FetchFailed -> Transition(
            when (event.network) {
                NetworkStatus.Offline -> CatalogFeed.Offline
                NetworkStatus.Online -> CatalogFeed.Failed(event.detail, event.scope)
            }
        )
    }
}
