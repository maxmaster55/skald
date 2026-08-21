/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import com.skald.materialmascot.MaterialMascot
import com.skald.materialmascot.MascotConfig
import com.skald.materialmascot.MascotExpression
import com.skald.materialmascot.MascotStyle
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.domain.model.analysis.SearchResult
import com.skald.presentation.chat.ChatBook
import com.skald.presentation.chat.ChatMessage
import com.skald.ui.common.components.common.StyledText
import com.skald.presentation.mascot.MascotColorOption
import com.skald.presentation.mascot.colorFor
import com.skald.ui.common.components.common.ThinkingIndicator

/**
 * Questions about one book, answered from its own text.
 *
 * Grounded in a single book because retrieval has no cross-book index, so the
 * book arrives as a parameter rather than being chosen here — there is nothing
 * to pick between.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatContent(
    books: List<ChatBook>,
    bookTitle: String,
    messages: List<ChatMessage>,
    generating: Boolean,
    modelAvailable: Boolean,
    onClose: () -> Unit,
    onSend: (String) -> Unit,
    onOpenSource: (SearchResult) -> Unit,
    onChooseBook: (ChatBook) -> Unit,
    onReset: () -> Unit,
    onDeleteMessage: (ChatMessage) -> Unit
) {
    val settings = com.skald.ui.common.helpers.LocalSettings.current
    val mascotConfig = MascotConfig(
        enabled = settings.mascotEnabled.value,
        color = runCatching { MascotColorOption.valueOf(settings.mascotColor.value) }.getOrDefault(MascotColorOption.THEME).colorFor(MaterialTheme.colorScheme),
        style = runCatching { MascotStyle.valueOf(settings.mascotStyle.value) }.getOrDefault(MascotStyle.BOOK_WISP),
        expression = runCatching { MascotExpression.valueOf(settings.mascotExpression.value) }.getOrDefault(MascotExpression.CURIOUS),
        motion = settings.mascotMotion.value
    )
    // Keep the companion present in the chat chrome, while letting its face
    // react to the conversation. The mascot library owns the gentle bobbing;
    // changing expression here makes sending, thinking, and receiving feel
    // like one continuous interaction instead of a static decoration.
    val chatMascotConfig = mascotConfig.copy(
        expression = when {
            generating -> MascotExpression.CURIOUS
            messages.lastOrNull() is ChatMessage.Assistant -> MascotExpression.HAPPY
            else -> mascotConfig.expression
        }
    )
    val mascotStatus = when {
        generating -> stringResource(R.string.chat_mascot_thinking)
        messages.lastOrNull() is ChatMessage.Assistant -> stringResource(R.string.chat_mascot_ready)
        else -> stringResource(R.string.chat_mascot_idle)
    }
    val listState = rememberLazyListState()
    var draft by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    // Entrance tracking, seeded once per book: the first look at a saved
    // conversation is restored history and never moves, while the messages
    // that arrive afterwards (and the first message of a brand-new thread)
    // are live arrivals that slide in. Indexes are recorded as shown once so
    // a message scrolled back into view never replays its entrance.
    var seeded by remember(bookTitle) { mutableStateOf(false) }
    var previousCount by remember(bookTitle) { mutableStateOf(0) }
    val newTailStart = remember(bookTitle, messages) {
        val size = messages.size
        val start = when {
            !seeded -> size
            size > previousCount -> previousCount
            else -> Int.MAX_VALUE
        }
        if (size > 0) seeded = true
        previousCount = size
        start
    }
    val appearedKeys = remember(bookTitle) { mutableStateMapOf<Int, Boolean>() }

    // The newest message is the one being read, and an answer that arrives
    // below the fold looks like nothing happened. Land at the latest message
    // the first time a conversation is shown, then follow new arrivals only
    // while the bottom is already in reach — never yank the list away from a
    // reader who has scrolled up to an earlier passage.
    var settledToBottom by remember(bookTitle) { mutableStateOf(false) }
    LaunchedEffect(messages.size, generating) {
        val target = if (generating) messages.size else messages.lastIndex
        if (target < 0) return@LaunchedEffect
        if (!settledToBottom) {
            settledToBottom = true
            listState.animateScrollToItem(target)
            return@LaunchedEffect
        }
        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
            ?: return@LaunchedEffect
        if (lastVisible >= target - 2) {
            listState.animateScrollToItem(target)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.go_back_content_desc)
                        )
                    }
                },
                title = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier.size(52.dp),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            MaterialMascot(
                                modifier = Modifier.padding(3.dp),
                                config = chatMascotConfig,
                                contentDescription = stringResource(R.string.chat_mascot_content_desc)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        // The book is the whole context of the conversation,
                        // so it stays visible and changeable beside the mascot.
                        Box(modifier = Modifier.weight(1f)) {
                            TextButton(
                                onClick = { picking = true },
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        StyledText(
                                            text = bookTitle.ifBlank {
                                                stringResource(R.string.chat_pick_book)
                                            },
                                            modifier = Modifier.weight(1f),
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1
                                        )
                                        Icon(
                                            imageVector = Icons.Filled.ArrowDropDown,
                                            contentDescription = null
                                        )
                                    }
                                    StyledText(
                                        text = mascotStatus,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        DropdownMenu(
                            expanded = picking,
                            onDismissRequest = { picking = false }
                        ) {
                            books.forEach { book ->
                                DropdownMenuItem(
                                    text = { StyledText(text = book.title, maxLines = 1) },
                                    onClick = {
                                        onChooseBook(book)
                                        picking = false
                                    }
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { confirmReset = true },
                        enabled = messages.isNotEmpty() || generating
                    ) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = stringResource(R.string.chat_reset))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .imePadding()
        ) {
            if (!modelAvailable) {
                ModelBanner()
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                state = listState,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp)
            ) {
                if (messages.isEmpty()) {
                    item(key = "empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            StyledText(
                                text = stringResource(R.string.chat_empty),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                            Spacer(Modifier.height(8.dp))
                            MaterialMascot(Modifier.size(76.dp), mascotConfig, null)
                            StyledText(
                                text = stringResource(R.string.chat_hint),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = MaterialTheme.colorScheme.outline
                                )
                            )
                        }
                    }
                }

                itemsIndexed(messages) { index, message ->
                    // A message that arrived while this screen was already
                    // showing the conversation — or the first message of a
                    // brand-new thread — is a live arrival: it fades and
                    // slides in once. Restored history starts fully in place.
                    val newlyArrived =
                        index >= newTailStart || (generating && index == messages.lastIndex)
                    // Record the index once it has animated, so scrolling back
                    // to an earlier message never replays its entrance.
                    LaunchedEffect(newlyArrived) {
                        if (newlyArrived) appearedKeys[index] = true
                    }
                    val shouldSlide = newlyArrived && appearedKeys[index] != true
                    val slideIn = remember { Animatable(if (shouldSlide) 1f else 0f) }
                    LaunchedEffect(shouldSlide) {
                        if (shouldSlide) {
                            slideIn.animateTo(0f, tween(400, easing = FastOutSlowInEasing))
                        }
                    }
                    val messageModifier = Modifier
                        .animateItem()
                        .graphicsLayer { translationY = slideIn.value * 10.dp.toPx() }
                    when (message) {
                        is ChatMessage.User -> Bubble(
                            modifier = messageModifier,
                            text = message.text,
                            alignment = Alignment.CenterEnd,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            textColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ) { MessageActions { onDeleteMessage(message) } }

                        is ChatMessage.Assistant -> Column(modifier = messageModifier) {
                            Bubble(
                                text = message.text,
                                alignment = Alignment.CenterStart,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                textColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ) { MessageActions { onDeleteMessage(message) } }
                            if (message.sources.isNotEmpty()) {
                                Sources(
                                    sources = message.sources,
                                    onOpenSource = onOpenSource
                                )
                            }
                        }
                    }
                    if (index == messages.lastIndex) Spacer(Modifier.height(4.dp))
                }

                if (generating) {
                    item(key = "generating") {
                        // The pending answer occupies the same space the answer
                        // will, so the indicator appearing is not followed by a
                        // layout jump when the text lands. It slides in the way
                        // a message does, using the same assistant bubble.
                        val slideIn = remember { Animatable(1f) }
                        LaunchedEffect(Unit) {
                            slideIn.animateTo(0f, tween(400, easing = FastOutSlowInEasing))
                        }
                        Bubble(
                            modifier = Modifier
                                .animateItem()
                                .graphicsLayer { translationY = slideIn.value * 10.dp.toPx() },
                            text = "",
                            alignment = Alignment.CenterStart,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            textColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                MaterialMascot(Modifier.size(42.dp), mascotConfig, null)
                                Spacer(Modifier.width(4.dp))
                                ThinkingIndicator()
                            }
                        }
                    }
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 4.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(24.dp),
                        enabled = !generating,
                        maxLines = 4,
                        singleLine = false,
                        placeholder = {
                            StyledText(
                                text = stringResource(R.string.chat_hint),
                                style = LocalTextStyle.current.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                            focusedBorderColor = MaterialTheme.colorScheme.primary
                        )
                    )

                    val sendEnabled = !generating && draft.isNotBlank()
                    val sendScale by animateFloatAsState(
                        targetValue = if (sendEnabled) 1f else 0.92f,
                        animationSpec = tween(180),
                        label = "sendButtonScale"
                    )
                    Surface(
                        modifier = Modifier
                            .size(48.dp)
                            .graphicsLayer {
                                scaleX = sendScale
                                scaleY = sendScale
                            },
                        shape = CircleShape,
                        color = if (sendEnabled) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        IconButton(
                            onClick = {
                                onSend(draft)
                                draft = ""
                            },
                            enabled = sendEnabled
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = stringResource(R.string.chat_send),
                                tint = if (sendEnabled) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { StyledText(stringResource(R.string.chat_reset)) },
            text = { StyledText(stringResource(R.string.chat_reset_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    onReset()
                }) {
                    StyledText(stringResource(R.string.chat_reset_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) {
                    StyledText(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun MessageActions(onDelete: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        IconButton(onClick = { expanded = true }, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.chat_message_actions))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { StyledText(stringResource(R.string.chat_delete_message)) },
                leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                onClick = { expanded = false; onDelete() }
            )
        }
    }
}

@Composable
private fun Bubble(
    modifier: Modifier = Modifier,
    text: String,
    alignment: Alignment,
    color: androidx.compose.ui.graphics.Color,
    textColor: androidx.compose.ui.graphics.Color,
    content: @Composable () -> Unit = {}
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        contentAlignment = alignment
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = color,
            modifier = Modifier
                .fillMaxWidth(0.85f)
                .shadow(
                    elevation = 2.dp,
                    shape = RoundedCornerShape(20.dp),
                    clip = false
                )
        ) {
            if (text.isNotBlank()) {
                StyledText(
                    text = text,
                    modifier = Modifier.padding(14.dp),
                    style = MaterialTheme.typography.bodyMedium.copy(color = textColor)
                )
            } else {
                // Empty text slot — used for the thinking indicator while generating.
                // The content (ThinkingIndicator) has its own padding, so we only need
                // to center it vertically without adding extra padding.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    content()
                }
            }
        }
    }
}

/**
 * The passages the answer was drawn from, collapsed until asked for.
 *
 * An answer you can check against the book is worth more than one you cannot,
 * and these are one tap from the page they came off.
 */
@Composable
private fun Sources(sources: List<SearchResult>, onOpenSource: (SearchResult) -> Unit) {
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(vertical = 4.dp)
    ) {
        TextButton(onClick = { expanded = !expanded }) {
            StyledText(
                text = stringResource(R.string.chat_sources, sources.size),
                style = MaterialTheme.typography.labelMedium.copy(
                    color = MaterialTheme.colorScheme.primary
                )
            )
        }
        if (expanded) {
            sources.forEach { source ->
                TextButton(
                    onClick = { onOpenSource(source) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    StyledText(
                        text = source.title,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelBanner() {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .shadow(elevation = 1.dp, shape = RoundedCornerShape(12.dp)),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer
    ) {
        StyledText(
            text = stringResource(R.string.chat_no_model),
            modifier = Modifier.padding(12.dp),
            style = MaterialTheme.typography.labelMedium.copy(
                color = MaterialTheme.colorScheme.onErrorContainer
            )
        )
    }
}
