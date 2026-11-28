/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.online

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.skald.R
import com.skald.data.download.CoverFetch
import com.skald.data.source.SourceCatalog
import com.skald.domain.model.source.OnlineBook
import com.skald.presentation.online.OnlineBookUi
import com.skald.presentation.online.OnlineEffect
import com.skald.presentation.online.OnlineModel
import com.skald.presentation.online.OnlineState
import com.skald.ui.common.components.common.LazyColumnWithScrollbar
import com.skald.ui.common.components.common.SearchTextField
import com.skald.ui.common.components.common.Snackbar
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.common.components.placeholder.EmptyPlaceholder
import com.skald.ui.navigator.LocalNavigator
import com.skald.ui.navigator.NavigatorBackIconButton
import com.skald.presentation.mascot.SetMascotAction
import androidx.compose.runtime.DisposableEffect
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.live.BotStage
import com.skald.presentation.reader.ReaderScreen
import com.skald.ui.main.CompanionBot

/** Fallback browse genres when the local shelf has none yet. */
private val BROWSE_GENRES = listOf(
    "Science Fiction", "Fantasy", "Mystery", "Adventure",
    "Romance", "Horror", "History", "Detective"
)

private const val GRID_COLUMNS = 3

/**
 * The online catalogs screen, discovery-first: genre chips up top, a
 * recommendation rail drawn from your own shelf, and a cover-led feed below.
 * Tapping any cover opens a detail sheet where downloads live. Defaults exist
 * so the screen can be opened with no wiring at all.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnlineScreenContent(
    model: OnlineModel = hiltViewModel(),
    onBack: (() -> Unit)? = null
) {
    val navigator = LocalNavigator.current
    val backAction: () -> Unit = onBack ?: { navigator?.pop() }
    val state = model.state.collectAsStateWithLifecycle()
    val snackbarState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var showSourcePicker by remember { mutableStateOf(false) }

    // Switching catalog is the move you make most often here.
    SetMascotAction(R.string.mascot_action_pick_catalog) { showSourcePicker = true }

    LaunchedEffect(model, context) {
        model.effects.collect { effect ->
            // Handle each effect in its own job: showSnackbar suspends for the
            // snackbar's whole lifetime, and a blocking collector turns the
            // effects channel into a bottleneck (the model drops when full).
            launch {
                when (effect) {
                    is OnlineEffect.OpenBook -> {
                        model.onDetailChange(null)
                        navigator?.push(
                            ReaderScreen(bookId = effect.bookId, startReaderIndex = effect.readerIndex)
                        )
                    }
                    OnlineEffect.ChapterFailed ->
                        snackbarState.showSnackbar(context.getString(R.string.online_chapter_failed))
                    OnlineEffect.AddedToLibrary ->
                        snackbarState.showSnackbar(context.getString(R.string.online_added_to_library))
                    OnlineEffect.DownloadFailed ->
                        snackbarState.showSnackbar(context.getString(R.string.online_download_failed))
                }
            }
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        bottomBar = { Snackbar(snackbarState = snackbarState) },
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        StyledText(stringResource(R.string.online_screen))
                        // Which catalog is being browsed matters far more once
                        // there are hundreds of them, so it rides in the bar.
                        StyledText(
                            text = SourceCatalog.byId[state.value.source]?.name.orEmpty(),
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                },
                navigationIcon = { NavigatorBackIconButton(navigateBack = backAction) },
                actions = {
                    IconButton(onClick = { showSourcePicker = true }) {
                        Icon(
                            imageVector = Icons.Outlined.TravelExplore,
                            contentDescription = stringResource(R.string.source_picker_title)
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = paddingValues.calculateTopPadding())
        ) {
            SearchTextField(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                initialQuery = "",
                onQueryChange = model::onQueryChange,
                // Fetching is debounced inside the model; IME search has
                // nothing left to add.
                onSearch = {}
            )

            val widgets: com.skald.presentation.plugins.PluginWidgetsModel = hiltViewModel()
            val sourceStatus by remember(state.value.source) { widgets.sourceHealth(state.value.source) }
                .collectAsStateWithLifecycle(initialValue = null)
            val updatingPlugins by widgets.updating.collectAsStateWithLifecycle()
            // Once an update fixes the catalog, load it again rather than
            // leaving the old error on screen.
            LaunchedEffect(sourceStatus?.justFixed) {
                if (sourceStatus?.justFixed == true && state.value.error) model.retry()
            }
            com.skald.ui.plugins.SourceStatusBanner(
                status = sourceStatus,
                updating = sourceStatus?.pluginId in updatingPlugins,
                onUpdate = { sourceStatus?.let { widgets.update(it.pluginId) } },
                onPickOther = { showSourcePicker = true },
                modifier = Modifier.padding(top = 8.dp)
            )

            GenreChipsRow(
                genres = remember(state.value.localGenres) {
                    (state.value.localGenres.take(4) + BROWSE_GENRES).distinct().take(10)
                },
                selected = state.value.selectedTopic,
                onSelect = model::onTopicChange
            )

            LazyColumnWithScrollbar(
                modifier = Modifier.fillMaxSize(),
                parentModifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                if (state.value.error) {
                    item(key = "error") {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            DisposableEffect(Unit) {
                                val claim = BotStage.enter()
                                onDispose { BotStage.exit(claim) }
                            }
                            CompanionBot(
                                size = 96.dp,
                                state = BotState.Sad,
                                modifier = Modifier.padding(bottom = 12.dp)
                            )
                            // A dead pinned sweep and a dead single catalog
                            // want different next steps; retry stays one tap
                            // away either way.
                            EmptyPlaceholder(
                                message = stringResource(
                                    if (state.value.errorFromPinnedSearch) {
                                        R.string.online_error_pinned_desc
                                    } else {
                                        R.string.online_error_desc
                                    }
                                ),
                                actionTitle = stringResource(R.string.online_retry_option),
                                action = model::retry
                            )
                        }
                    }
                } else if (state.value.loading && state.value.books.isEmpty()) {
                    item(key = "skeleton") {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(top = 40.dp)
                        ) {
                            // One bot per screen: claim the stage so the
                            // floating pill steps aside while we think.
                            DisposableEffect(Unit) {
                                val claim = BotStage.enter()
                                onDispose { BotStage.exit(claim) }
                            }
                            // Thinking travels outside the bot's measured
                            // bounds. This is a real stage, rather than a
                            // margin, so its motion cannot overlap the copy.
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(124.dp),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                CompanionBot(
                                    size = 96.dp,
                                    state = BotState.Thinking,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            StyledText(
                                text = stringResource(R.string.online_searching),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.padding(bottom = 20.dp)
                            )
                            LoadingGrid()
                        }
                    }
                } else if (!state.value.loading && state.value.books.isEmpty()) {
                    item(key = "empty") {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 56.dp)
                        ) {
                            DisposableEffect(Unit) {
                                val claim = BotStage.enter()
                                onDispose { BotStage.exit(claim) }
                            }
                            CompanionBot(
                                size = 96.dp,
                                state = BotState.Confused,
                                modifier = Modifier.padding(bottom = 12.dp)
                            )
                            StyledText(
                                text = stringResource(R.string.online_no_results),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                            StyledText(
                                text = stringResource(R.string.online_no_results_desc),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                } else {
                    if (state.value.recommended.isNotEmpty()) {
                        item(key = "recommended-header") {
                            SectionHeader(
                                text = stringResource(
                                    R.string.online_recommended_because,
                                    state.value.recommendedGenre.orEmpty()
                                )
                            )
                        }
                        item(key = "recommended-row") {
                            RecommendedRail(
                                entries = state.value.recommended,
                                state = state.value,
                                onOpen = model::onDetailChange
                            )
                        }
                    }

                    item(key = "feed-header") {
                        val header = state.value.selectedTopic
                            ?: if (state.value.query.isNotBlank()) {
                                state.value.query
                            } else {
                                stringResource(R.string.online_popular)
                            }
                        SectionHeader(text = header)
                    }

                    val rows = state.value.books.chunked(GRID_COLUMNS)
                    items(count = rows.size, key = { index -> index }) { rowIndex ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            repeat(GRID_COLUMNS) { column ->
                                val entry = rows[rowIndex].getOrNull(column)
                                if (entry != null) {
                                    CoverCard(
                                        entry = entry,
                                        state = state.value,
                                        onClick = { model.onDetailChange(entry.key) },
                                        modifier = Modifier.weight(1f)
                                    )
                                } else {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    state.value.findOpenBook()?.let { entry ->
        BookDetailSheet(
            entry = entry,
            state = state.value,
            onDismiss = { model.onDetailChange(null) },
            onDownload = model::download,
            onImportMetadata = model::importMetadataOnly,
            onReadChapter = model::readChapter,
            onDownloadChapter = model::downloadChapter,
            onDownloadAllChapters = model::downloadAllChapters,
            onLoadMoreChapters = model::loadMoreChapters
        )
    }

    if (showSourcePicker) {
        SourcePickerSheet(
            selectedId = state.value.source,
            onSelect = model::onSourceChange,
            onDismiss = { showSourcePicker = false },
            pinned = state.value.pinned,
            onPinToggle = model::onPinToggle
        )
    }
}

@Composable
private fun GenreChipsRow(
    genres: List<String>,
    selected: String?,
    onSelect: (String?) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        genres.forEach { genre ->
            FilterChip(
                selected = selected == genre,
                onClick = { onSelect(if (selected == genre) null else genre) },
                label = { StyledText(text = genre) }
            )
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    StyledText(
        text = text,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        style = MaterialTheme.typography.titleMedium
    )
}

/** Pulse placeholder shown while the first catalog page loads. */
@Composable
private fun LoadingGrid() {
    Column(
        modifier = Modifier.padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(GRID_COLUMNS) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(0.68f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    )
                }
            }
        }
    }
}

/**
 * One remote cover. Catalog sites guard their art behind hotlink protection:
 * a request that does not carry a browser agent and the site's own Referer is
 * refused, and the cover renders as an empty tile (LNReader wraps every image
 * fetch in imageRequestInit for exactly this reason).
 *
 * These requests deliberately skip the shared application loader: that one
 * rewrites the agent on every request to identify the app — precisely what
 * hotlink checks refuse.
 */
@Composable
private fun RemoteCover(
    coverUrl: String,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val model = remember(coverUrl) {
        ImageRequest.Builder(context)
            .data(coverUrl)
            .addHeader("User-Agent", CoverFetch.USER_AGENT)
            .apply { CoverFetch.referer(coverUrl)?.let { addHeader("Referer", it) } }
            .crossfade(true)
            .build()
    }
    AsyncImage(
        model = model,
        imageLoader = remember { CoverLoader.get(context) },
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = ContentScale.Crop
    )
}

/** The single loader every [RemoteCover] uses; see there for why it exists. */
private object CoverLoader {
    @Volatile private var instance: ImageLoader? = null

    /** Composition runs on one thread; the guard only closes lazy races. */
    fun get(context: android.content.Context): ImageLoader =
        instance ?: synchronized(this) {
            instance ?: ImageLoader.Builder(context.applicationContext)
                .crossfade(true)
                .build()
                .also { instance = it }
        }
}

/** One cover in the discover grid; tap opens the detail sheet. */
@Composable
private fun CoverCard(
    entry: OnlineBookUi,
    state: OnlineState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val book = entry.book
    val downloading = entry.key == state.downloadingKey
    val imported = entry.key in state.importedKeys

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .aspectRatio(0.68f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            if (book.coverUrl != null) {
                RemoteCover(
                    coverUrl = book.coverUrl,
                    contentDescription = book.title,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                StyledText(
                    text = book.title,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 3,
                    modifier = Modifier.padding(8.dp)
                )
            }

            // Bottom scrim so overlaid text stays readable over any cover art.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0.5f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.65f)
                        )
                    )
                    .align(Alignment.BottomCenter)
                    .padding(top = 22.dp, bottom = 6.dp, start = 6.dp, end = 6.dp)
            ) {
                Column {
                    StyledText(
                        text = book.title,
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = Color.White
                        ),
                        maxLines = 1
                    )
                    StyledText(
                        text = book.author,
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = Color.White.copy(alpha = 0.7f)
                        ),
                        maxLines = 1
                    )
                }
            }

            if (imported) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(18.dp)
                        .background(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                            RoundedCornerShape(50)
                        )
                        .padding(3.dp)
                )
            }

            if (downloading) {
                LinearProgressIndicator(
                    progress = { state.downloadProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        StyledText(
            text = book.title,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1
        )
    }
}

/** The personalised rail: same covers, slightly larger, its own scroll. */
@Composable
private fun RecommendedRail(
    entries: List<OnlineBookUi>,
    state: OnlineState,
    onOpen: (String?) -> Unit
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(entries, key = { it.key }) { entry ->
            Column(
                modifier = Modifier
                    .width(104.dp)
                    .clickable { onOpen(entry.key) },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.68f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    if (entry.book.coverUrl != null) {
                        RemoteCover(
                            coverUrl = entry.book.coverUrl,
                            contentDescription = entry.book.title,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        StyledText(
                            text = entry.book.title,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 3,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                    if (entry.key in state.importedKeys) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .size(18.dp)
                                .background(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                    RoundedCornerShape(50)
                                )
                                .padding(3.dp)
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                StyledText(
                    text = entry.book.title,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 2
                )
            }
        }
    }
}

/**
 * Everything worth knowing before pulling a whole novel onto the shelf:
 * big cover, credits, and the one action that matters.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookDetailSheet(
    entry: OnlineBookUi,
    state: OnlineState,
    onDismiss: () -> Unit,
    onDownload: (OnlineBook) -> Unit,
    onImportMetadata: () -> Unit,
    onReadChapter: (Int) -> Unit,
    onDownloadChapter: (Int) -> Unit,
    onDownloadAllChapters: () -> Unit,
    onLoadMoreChapters: () -> Unit
) {
    val book = entry.book
    val downloading = entry.key == state.downloadingKey
    val imported = entry.key in state.importedKeys

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                modifier = Modifier
                    .width(112.dp)
                    .aspectRatio(0.68f)
                    .clip(RoundedCornerShape(12.dp)),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                if (book.coverUrl != null) {
                    RemoteCover(
                        coverUrl = book.coverUrl,
                        contentDescription = book.title,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Column(Modifier.weight(1f)) {
                StyledText(
                    text = book.title,
                    style = MaterialTheme.typography.titleLarge
                )
                Spacer(Modifier.height(4.dp))
                StyledText(
                    text = book.author,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
                Spacer(Modifier.height(8.dp))
                StyledText(
                    // The catalog's display name, as the header shows it; plugin
                    // sources' ids ("plugin:dev.skald…") are not presentable.
                    text = SourceCatalog.byId[book.sourceId]?.name
                        ?: book.sourceId.replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.primary
                    )
                )
            }
        }

        Box(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
            when {
                downloading -> {
                    Column {
                        LinearProgressIndicator(
                            progress = { state.downloadProgress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        StyledText(
                            text = stringResource(
                                R.string.online_download_percent,
                                (state.downloadProgress * 100).toInt()
                            ),
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }

                imported -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        StyledText(text = stringResource(R.string.online_in_library))
                    }
                }

                else -> {
                    Column {
                        // LNReader flow: add now, read chapter by chapter.
                        FilledTonalButton(
                            onClick = onImportMetadata,
                            enabled = state.downloadingKey == null,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            StyledText(text = stringResource(R.string.online_add_to_library))
                        }
                        Spacer(Modifier.height(6.dp))
                        TextButton(
                            onClick = { onDownload(book) },
                            enabled = state.downloadingKey == null &&
                                state.chapterBusyIndex == null,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            StyledText(text = stringResource(R.string.online_download_all))
                        }
                    }
                }
            }
        }

        ChaptersSection(
            state = state,
            onReadChapter = onReadChapter,
            onDownloadChapter = onDownloadChapter,
            onDownloadAll = onDownloadAllChapters,
            onLoadMore = onLoadMoreChapters
        )
    }
}

/**
 * Paged chapter list of the detail sheet.
 *
 * Every row says which of the two states it is in — on this device, or still
 * only online — because that is the question the list exists to answer. Tapping
 * the row reads it (downloading first if needed); tapping the icon downloads it
 * and stays put.
 */
@Composable
private fun ChaptersSection(
    state: OnlineState,
    onReadChapter: (Int) -> Unit,
    onDownloadChapter: (Int) -> Unit,
    onDownloadAll: () -> Unit,
    onLoadMore: () -> Unit
) {
    SectionHeader(stringResource(R.string.online_chapters_header))

    if (state.chaptersLoading && state.detailChapters.isEmpty()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalArrangement = Arrangement.Center
        ) {
            CircularProgressIndicator(Modifier.size(22.dp))
        }
        return
    }

    // An empty list is a real answer and has to say so. It used to render
    // nothing at all, which is indistinguishable from the sheet being broken.
    if (state.detailChapters.isEmpty()) {
        StyledText(
            text = stringResource(
                if (state.chaptersError) R.string.online_chapters_failed
                else R.string.online_chapters_empty
            ),
            style = MaterialTheme.typography.bodySmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
        )
        return
    }

    val busy = state.chapterBusyIndex != null || state.downloadingKey != null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StyledText(
            text = stringResource(
                R.string.online_chapters_downloaded_count,
                state.downloadedCount,
                state.detailChapters.size
            ),
            style = MaterialTheme.typography.labelMedium.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            modifier = Modifier.weight(1f)
        )
        if (state.downloadedCount < state.detailChapters.size) {
            TextButton(onClick = onDownloadAll, enabled = !busy) {
                StyledText(text = stringResource(R.string.online_download_listed))
            }
        }
    }

    LazyColumn(Modifier.height(300.dp)) {
        itemsIndexed(state.detailChapters) { _, chapter ->
            val downloaded = chapter.index in state.downloadedPositions
            val fetching = chapter.index == state.chapterBusyIndex
            val queued = !fetching && chapter.index in state.downloadingPositions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        if (fetching) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent
                    )
                    .clickable(enabled = !busy) { onReadChapter(chapter.index) }
                    .padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    StyledText(
                        text = chapter.title,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1
                    )
                    StyledText(
                        text = stringResource(
                            when {
                                fetching -> R.string.online_chapter_fetching
                                queued -> R.string.online_chapter_queued
                                downloaded -> R.string.online_chapter_downloaded
                                else -> R.string.online_chapter_online_only
                            }
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = if (downloaded) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        ),
                        maxLines = 1
                    )
                }
                when {
                    fetching -> CircularProgressIndicator(Modifier.size(18.dp))
                    downloaded -> Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    else -> IconButton(
                        onClick = { onDownloadChapter(chapter.index) },
                        enabled = !busy
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = stringResource(R.string.online_download_option),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
        if (!state.chaptersExhausted) {
            item(key = "load-more") {
                TextButton(
                    onClick = onLoadMore,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    StyledText(text = stringResource(R.string.online_load_more))
                }
            }
        }
    }
}
