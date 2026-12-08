/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.ui.MaterialBot
import androidx.compose.ui.unit.dp
import com.skald.presentation.mascot.MascotMeaning
import com.skald.R
import com.skald.domain.model.analysis.SearchResult
import com.skald.presentation.chat.ChatBook
import com.skald.presentation.chat.ChatMessage
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.main.inSlot
import com.skald.ui.main.mascotSlot
import com.skald.ui.main.MascotSurroundings
import com.skald.ui.settings.general.components.currentMascotConfig
import com.maxmaster.materialmascot.live.LocalShakeDizzy
import com.maxmaster.materialmascot.live.dizzyWobble
import com.skald.ui.common.components.common.ThinkingIndicator
import com.skald.ui.common.helpers.LocalSettings
import kotlinx.coroutines.flow.distinctUntilChanged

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
    val settings = LocalSettings.current
    val mascotConfig = currentMascotConfig()
    val dizzy = LocalShakeDizzy.current
    // Keep the companion present in the chat chrome, while letting its face
    // react to the conversation. The mascot library owns the gentle bobbing;
    // changing expression here makes sending, thinking, and receiving feel
    // like one continuous interaction instead of a static decoration.
    val chatMascotConfig = mascotConfig.copy(
        state = when {
            dizzy != null && dizzy.level.floatValue > 0.25f -> BotState.Silly
            generating -> MascotMeaning.Thinking.state
            messages.lastOrNull() is ChatMessage.Assistant -> MascotMeaning.Pleased.state
            else -> mascotConfig.state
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
    // Long-pressing a bubble parks the message here while its action sheet
    // is up; null takes the sheet back down.
    var actionMessage by remember { mutableStateOf<ChatMessage?>(null) }
    val haptics = LocalHapticFeedback.current
    val hapticsEnabled = settings.hapticFeedback.value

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
                        // A CircleShape Surface always clips to its own bounds, so
                        // it has to be bigger than the bot inside it — the shake
                        // reaction wobbles the bot by up to 7dp of translation,
                        // and a Surface sized to the bot exactly (as this one
                        // used to be) clipped that wobble flat against the edge.
                        Surface(
                            modifier = Modifier.size(56.dp),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            MaterialBot(
                                modifier = Modifier
                                    .padding(8.dp)
                                    .dizzyWobble(dizzy, enabled = chatMascotConfig.motion)
                                    .mascotSlot(40.dp, MascotSurroundings.BesideText),
                                config = chatMascotConfig.copy(size = 40.dp).inSlot(MascotSurroundings.BesideText),
                                contentDescription = stringResource(R.string.chat_mascot_content_desc)
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        // The book is the whole context of the conversation,
                        // so it stays visible and changeable beside the mascot.
                        // A plain clickable row instead of a TextButton: the
                        // button's minimum pill size was squeezing long novel
                        // names into an early ellipsis against the rounded
                        // chrome around it.
                        Box(modifier = Modifier.weight(1f)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { picking = true }
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        StyledText(
                                            text = bookTitle.ifBlank {
                                                stringResource(R.string.chat_pick_book)
                                            },
                                            modifier = Modifier.weight(1f),
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Icon(
                                            imageVector = Icons.Filled.ArrowDropDown,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    StyledText(
                                        text = mascotStatus,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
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
                if (messages.isEmpty() && !generating) {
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
                            Spacer(Modifier.height(14.dp))
                            StyledText(
                                text = stringResource(R.string.chat_hint),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = MaterialTheme.colorScheme.outline
                                )
                            )
                        }
                    }
                }

                itemsIndexed(messages, key = { _, message -> message.id }) { index, message ->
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
                    // Both gestures lead somewhere destructive: long-press
                    // raises the action sheet, a leftward fling dismisses
                    // straight into deletion. The tick before either fires
                    // is what makes them feel deliberate.
                    val openActions = {
                        if (hapticsEnabled) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        actionMessage = message
                    }
                    when (message) {
                        is ChatMessage.User -> DeletableMessage(
                            modifier = messageModifier,
                            onDelete = { onDeleteMessage(message) },
                            onLongPress = openActions
                        ) {
                            Bubble(
                                text = message.text,
                                alignment = Alignment.CenterEnd,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                textColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                onLongPress = openActions
                            )
                        }

                        is ChatMessage.Assistant -> DeletableMessage(
                            modifier = messageModifier,
                            onDelete = { onDeleteMessage(message) },
                            onLongPress = openActions
                        ) {
                            Column {
                                Bubble(
                                    text = message.text,
                                    alignment = Alignment.CenterStart,
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    textColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    onLongPress = openActions
                                )
                                if (message.sources.isNotEmpty()) {
                                    Sources(
                                        sources = message.sources,
                                        onOpenSource = onOpenSource
                                    )
                                }
                            }
                        }
                    }
                    if (index == messages.lastIndex) Spacer(Modifier.height(4.dp))
                }

                // The bot bubble only makes sense before the first token
                // arrives; keeping it during streaming would sit behind the
                // growing answer text.
                if (generating && messages.lastOrNull() !is ChatMessage.Assistant) {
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
                                MaterialBot(
                                    modifier = Modifier.mascotSlot(42.dp, MascotSurroundings.BesideText),
                                    config = mascotConfig.copy(size = 42.dp).inSlot(MascotSurroundings.BesideText),
                                    contentDescription = null
                                )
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

    actionMessage?.let { target ->
        MessageActionSheet(
            message = target,
            onDismiss = { actionMessage = null },
            onDelete = {
                actionMessage = null
                onDeleteMessage(target)
            }
        )
    }
}

/**
 * A message you can get rid of two ways: fling it sideways and it dismisses
 * straight into deletion over a red reveal, or long-press it for the action
 * sheet. Both paths answer with a haptic tick before anything disappears.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeletableMessage(
    modifier: Modifier = Modifier,
    onDelete: () -> Unit,
    onLongPress: () -> Unit,
    content: @Composable () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    // Gesture state holders below capture these once, so route every read
    // through remembered refs to stay honest if the setting flips mid-chat.
    val hapticsEnabled by rememberUpdatedState(
        LocalSettings.current.hapticFeedback.value
    )
    val currentOnDelete by rememberUpdatedState(onDelete)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val deleteLabel = stringResource(R.string.chat_delete_message)
    val actionsLabel = stringResource(R.string.chat_message_actions)

    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                if (hapticsEnabled) {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                }
                currentOnDelete()
                true
            } else {
                false
            }
        }
    )

    // A light tick the moment a drag commits past the reveal threshold, so
    // the point of no return is felt rather than guessed.
    LaunchedEffect(dismissState) {
        snapshotFlow { dismissState.targetValue }
            .distinctUntilChanged()
            .collect { target ->
                if (target == SwipeToDismissBoxValue.EndToStart && hapticsEnabled) {
                    haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                }
            }
    }

    Box(
        modifier = modifier
            .semantics(mergeDescendants = true) {
                onLongClick(actionsLabel) { currentOnLongPress(); true }
                customActions = listOf(
                    CustomAccessibilityAction(deleteLabel) { currentOnDelete(); true }
                )
            }
    ) {
        SwipeToDismissBox(
            state = dismissState,
            enableDismissFromStartToEnd = false,
            enableDismissFromEndToStart = true,
            backgroundContent = {
                val revealed =
                    dismissState.targetValue == SwipeToDismissBoxValue.EndToStart
                val reveal by animateFloatAsState(
                    targetValue = if (revealed) 1f else 0f,
                    animationSpec = tween(200),
                    label = "deleteReveal"
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(MaterialTheme.shapes.large)
                        .background(
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = reveal)
                        ),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = reveal),
                        modifier = Modifier
                            .padding(horizontal = 28.dp)
                            .graphicsLayer {
                                scaleX = 0.6f + 0.4f * reveal
                                scaleY = 0.6f + 0.4f * reveal
                            }
                    )
                }
            }
        ) {
            content()
        }
    }
}

/**
 * What long-pressing a message raises: the message itself for context and one
 * destructive action, sliding up over a scrim like every other sheet in the
 * app. Deleting from here mirrors the swipe gesture exactly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessageActionSheet(
    message: ChatMessage,
    onDismiss: () -> Unit,
    onDelete: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        ) {
            StyledText(
                text = stringResource(R.string.chat_message_actions),
                style = MaterialTheme.typography.labelLarge.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
            Spacer(Modifier.height(8.dp))
            StyledText(
                text = when (message) {
                    is ChatMessage.User -> message.text
                    is ChatMessage.Assistant -> message.text
                },
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 6
            )
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 12.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = stringResource(R.string.chat_delete_message)
                    ) { onDelete() }
                    .padding(horizontal = 4.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.width(16.dp))
                StyledText(
                    text = stringResource(R.string.chat_delete_message),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold
                    )
                )
            }
            Spacer(Modifier.height(8.dp))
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
    onLongPress: (() -> Unit)? = null,
    content: @Composable () -> Unit = {}
) {
    // The long-press lives on the bubble surface itself rather than the whole
    // row, so resting a finger on a source chip never raises the sheet.
    val currentOnLongPress by rememberUpdatedState(onLongPress)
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
                .then(
                    if (onLongPress != null) {
                        Modifier.pointerInput(Unit) {
                            detectTapGestures(onLongPress = { currentOnLongPress?.invoke() })
                        }
                    } else {
                        Modifier
                    }
                )
        ) {
            if (text.isNotBlank()) {
                // Deletion lives on gestures now — swipe or long-press the
                // bubble — so text gets its full width back.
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
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column {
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
