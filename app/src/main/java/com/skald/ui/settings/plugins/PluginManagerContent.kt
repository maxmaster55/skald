/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.plugins

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddLink
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.R
import com.skald.domain.plugin.PluginInfo
import com.skald.presentation.mascot.SetMascotAction
import com.skald.domain.plugin.PluginKind
import com.skald.domain.plugin.SourceHealth
import com.skald.domain.plugin.SourceStatus
import com.skald.presentation.plugins.PluginsEffect
import com.skald.presentation.plugins.PluginsModel
import com.skald.ui.common.components.common.LazyColumnWithScrollbar
import com.skald.ui.common.components.common.Snackbar
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.navigator.NavigatorBackIconButton
import com.skald.ui.plugins.PluginKindTile
import com.skald.ui.plugins.SourceStatusMark
import com.skald.ui.theme.SkaldSpacing
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginManagerContent(
    model: PluginsModel,
    listState: LazyListState,
    scrollBehavior: TopAppBarScrollBehavior,
    navigateBack: () -> Unit
) {
    val plugins by model.plugins.collectAsStateWithLifecycle()
    val updating by model.updating.collectAsStateWithLifecycle()
    val install by model.install.collectAsStateWithLifecycle()
    val snackbarState = remember { SnackbarHostState() }
    val context = LocalContext.current
    var detailsId by remember { mutableStateOf<String?>(null) }
    // The floating bot owns the bottom-right corner, so installing is its
    // tap action here (and a top-bar action) rather than a FAB under it.
    SetMascotAction(R.string.plugins_install_url) { model.openInstall() }

    LaunchedEffect(model) {
        model.effects.collect { effect ->
            launch {
                when (effect) {
                    is PluginsEffect.Installed -> snackbarState.showSnackbar(
                        context.getString(R.string.plugins_installed, effect.name)
                    )
                    is PluginsEffect.Updated -> snackbarState.showSnackbar(
                        context.getString(R.string.plugins_updated, effect.name, effect.version)
                    )
                    is PluginsEffect.Failed -> snackbarState.showSnackbar(
                        context.getString(R.string.plugins_failed, effect.message)
                    )
                    // Removal is instant and undoable rather than confirmed.
                    is PluginsEffect.Uninstalled -> {
                        val result = snackbarState.showSnackbar(
                            message = context.getString(R.string.plugins_uninstalled, effect.plugin.name),
                            actionLabel = context.getString(R.string.plugins_undo),
                            duration = SnackbarDuration.Long
                        )
                        if (result == SnackbarResult.ActionPerformed) model.restore(effect.plugin)
                    }
                }
            }
        }
    }

    Scaffold(
        Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .windowInsetsPadding(WindowInsets.navigationBars),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            LargeTopAppBar(
                title = { StyledText(stringResource(R.string.plugins_settings)) },
                navigationIcon = { NavigatorBackIconButton(navigateBack = navigateBack) },
                actions = {
                    IconButton(onClick = model::openInstall) {
                        Icon(
                            Icons.Outlined.AddLink,
                            contentDescription = stringResource(R.string.plugins_install_url)
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        },
        bottomBar = { Snackbar(snackbarState = snackbarState) }
    ) { padding ->
        PluginList(
            plugins = plugins,
            updating = updating,
            listState = listState,
            padding = padding,
            onToggle = model::setEnabled,
            onUpdate = model::update,
            onOpen = { detailsId = it }
        )
    }

    PluginInstallFlow(
        flow = install,
        onUrlChange = model::onUrlChange,
        onFetch = model::fetchManifest,
        onConfirm = model::confirmInstall,
        onClose = model::closeInstall
    )

    plugins.firstOrNull { it.id == detailsId }?.let { plugin ->
        PluginDetailsSheet(
            plugin = plugin,
            onDismiss = { detailsId = null },
            onUninstall = {
                detailsId = null
                model.uninstall(plugin)
            }
        )
    }
}

@Composable
private fun PluginList(
    plugins: List<PluginInfo>,
    updating: Set<String>,
    listState: LazyListState,
    padding: PaddingValues,
    onToggle: (String, Boolean) -> Unit,
    onUpdate: (String) -> Unit,
    onOpen: (String) -> Unit
) {
    val groups = remember(plugins) { plugins.groupBy { it.kind } }
    LazyColumnWithScrollbar(
        Modifier
            .fillMaxSize()
            .padding(top = padding.calculateTopPadding()),
        state = listState,
        // Room under the last row for the floating bot, so it never covers a switch.
        contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp)
    ) {
        PluginKind.entries.forEach { kind ->
            val members = groups[kind].orEmpty()
            item(key = "header-$kind", contentType = "header") {
                GroupHeader(kind = kind, count = members.size, modifier = Modifier.animateItem())
            }
            if (members.isEmpty()) {
                item(key = "empty-$kind", contentType = "empty") {
                    StyledText(
                        text = stringResource(kind.emptyText()),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        modifier = Modifier
                            .animateItem()
                            .padding(horizontal = 24.dp, vertical = 12.dp)
                    )
                }
            }
            members.forEach { plugin ->
                item(key = plugin.id, contentType = "plugin") {
                    PluginRow(
                        plugin = plugin,
                        updating = plugin.id in updating,
                        onToggle = { onToggle(plugin.id, it) },
                        onUpdate = { onUpdate(plugin.id) },
                        onOpen = { onOpen(plugin.id) },
                        // Rows fade and grow where they land; nothing slides in sideways.
                        modifier = Modifier.animateItem(
                            fadeInSpec = tween(220),
                            fadeOutSpec = tween(120)
                        )
                    )
                }
            }
        }
    }
}

private fun PluginKind.title() = when (this) {
    PluginKind.SOURCE -> R.string.plugins_group_sources
    PluginKind.TEXT_FILTER -> R.string.plugins_group_filters
    PluginKind.WIDGET -> R.string.plugins_group_widgets
}

private fun PluginKind.emptyText() = when (this) {
    PluginKind.SOURCE -> R.string.plugins_group_empty_sources
    PluginKind.TEXT_FILTER -> R.string.plugins_group_empty_filters
    PluginKind.WIDGET -> R.string.plugins_group_empty_widgets
}

@Composable
private fun GroupHeader(kind: PluginKind, count: Int, modifier: Modifier = Modifier) {
    Row(
        modifier.padding(start = 24.dp, end = 24.dp, top = SkaldSpacing.section, bottom = SkaldSpacing.small),
    ) {
        StyledText(
            text = stringResource(kind.title()),
            modifier = Modifier.alignByBaseline(),
            style = MaterialTheme.typography.titleSmall.copy(color = MaterialTheme.colorScheme.primary)
        )
        if (count > 0) {
            Spacer(Modifier.width(8.dp))
            StyledText(
                text = count.toString(),
                modifier = Modifier.alignByBaseline(),
                style = MaterialTheme.typography.labelMedium.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }
}

@Composable
private fun PluginRow(
    plugin: PluginInfo,
    updating: Boolean,
    onToggle: (Boolean) -> Unit,
    onUpdate: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val toggleLabel = stringResource(R.string.plugins_enable, plugin.name)
    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 24.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.Top
    ) {
        PluginKindTile(kind = plugin.kind, enabled = plugin.enabled)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            StyledText(
                text = plugin.name,
                style = MaterialTheme.typography.titleMedium.copy(
                    color = if (plugin.enabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                ),
                maxLines = 1
            )
            StyledText(
                text = stringResource(R.string.plugins_version_author, plugin.version, plugin.author),
                style = MaterialTheme.typography.labelMedium.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 1
            )
            // Only trouble earns a line here; a working source needs no badge.
            if (plugin.kind == PluginKind.SOURCE && plugin.health == SourceHealth.BROKEN && plugin.enabled) {
                SourceStatusMark(
                    SourceStatus(
                        pluginId = plugin.id,
                        pluginName = plugin.name,
                        // The update button below already offers the fix.
                        health = plugin.health
                    )
                )
            }
            AnimatedVisibility(
                visible = plugin.updateVersion != null,
                enter = fadeIn(tween(200)) + expandVertically(expandFrom = Alignment.Top),
                exit = fadeOut(tween(120)) + shrinkVertically(tween(180), shrinkTowards = Alignment.Top)
            ) {
                UpdateAction(
                    version = plugin.updateVersion.orEmpty(),
                    note = plugin.updateNote,
                    updating = updating,
                    onUpdate = onUpdate
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = plugin.enabled,
            onCheckedChange = onToggle,
            modifier = Modifier.semantics { contentDescription = toggleLabel }
        )
    }
}

@Composable
private fun UpdateAction(version: String, note: String?, updating: Boolean, onUpdate: () -> Unit) {
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FilledTonalButton(
            onClick = onUpdate,
            enabled = !updating,
            contentPadding = PaddingValues(start = 12.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
            modifier = Modifier.padding(0.dp)
        ) {
            if (updating) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(8.dp))
            StyledText(
                text = if (updating) {
                    stringResource(R.string.plugins_updating)
                } else {
                    stringResource(R.string.plugins_update_to, version)
                },
                style = MaterialTheme.typography.labelLarge
            )
        }
        if (note != null) {
            StyledText(
                text = note,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }
}
