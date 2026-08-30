/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.skald.R
import com.skald.data.download.CoverFetch
import com.skald.presentation.online.OnlineScreen
import com.skald.presentation.online.OnlineSearchBus
import com.skald.presentation.online.OnlineSearchModel
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.navigator.LocalNavigator

/**
 * Catalog hits for whatever the shelf was just searched for.
 *
 * Kept visually distinct from the shelf's own results rather than merged into
 * them: one row is what you own and can open right now, this one is what you
 * could get, and blurring that makes the library lie about what is on the
 * device. Renders nothing at all until the user turns it on in settings.
 */
@Composable
fun LibraryOnlineResults(query: String) {
    val model = hiltViewModel<OnlineSearchModel>()
    val state by model.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current

    // This rail only exists inside the local-search empty state. Searching the
    // selected catalog here makes the mascot's suggestion useful immediately,
    // without making ordinary library typing wait on the network.
    LaunchedEffect(query) { model.onQuery(query, force = true) }
    if (!state.enabled || query.isBlank()) return
    if (state.results.isEmpty() && !state.searching) return

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                StyledText(
                    text = stringResource(R.string.library_online_results),
                    style = MaterialTheme.typography.titleSmall
                )
                StyledText(
                    text = pluralStringResource(
                        R.plurals.library_online_scope,
                        state.scopeSize,
                        state.scopeSize
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
            if (state.searching) CircularProgressIndicator(Modifier.size(16.dp))
        }

        Spacer(Modifier.height(8.dp))
        LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(state.results, key = { "${it.sourceId}:${it.remoteId}" }) { book ->
                Column(
                    modifier = Modifier
                        .width(96.dp)
                        .clickable {
                            // Hand the query to the catalog screen, which owns
                            // the detail sheet and the download flow.
                            OnlineSearchBus.request(book.title)
                            navigator?.push(OnlineScreen)
                        }
                ) {
                    val context = LocalContext.current
                    val cover = book.coverUrl
                    val request = remember(cover) {
                        ImageRequest.Builder(context)
                            .data(cover)
                            // Catalogs answer 403 to anything that does not look
                            // like their own pages; same headers the importer sends.
                            .addHeader("User-Agent", CoverFetch.USER_AGENT)
                            .apply {
                                cover?.let { url ->
                                    CoverFetch.referer(url)?.let { addHeader("Referer", it) }
                                }
                            }
                            .crossfade(true)
                            .build()
                    }
                    AsyncImage(
                        model = request,
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(136.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                    Spacer(Modifier.height(4.dp))
                    StyledText(
                        text = book.title,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}
