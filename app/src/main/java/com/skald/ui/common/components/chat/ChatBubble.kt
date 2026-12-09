/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.common.components.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.skald.ui.theme.FigtreeFamily
import com.skald.ui.theme.LiterataFamily

enum class ChatRole { User, Ai }

private val Round = 20.dp
private val Tail = 6.dp

/** 20 dp corners with a 6 dp tail on the speaker's side. */
fun ChatRole.bubbleShape(): RoundedCornerShape = when (this) {
    ChatRole.User -> RoundedCornerShape(Round, Round, Tail, Round)
    ChatRole.Ai -> RoundedCornerShape(Round, Round, Round, Tail)
}

/** Questions are UI (Figtree); answers are book text (Literata). */
@Composable
fun ChatRole.bubbleTextStyle(): TextStyle = MaterialTheme.typography.bodyLarge.copy(
    fontFamily = if (this == ChatRole.User) FigtreeFamily else LiterataFamily
)

/**
 * Skald Chat Bubble. The user's question is UI (container, Figtree); the answer
 * is book text (surface, Literata). The 6 dp tail corner points at the speaker.
 */
@Composable
fun ChatBubble(role: ChatRole, text: String, modifier: Modifier = Modifier) {
    val user = role == ChatRole.User
    Box(modifier.fillMaxWidth(), contentAlignment = if (user) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(
            modifier = Modifier.widthIn(max = 300.dp),
            shape = role.bubbleShape(),
            color = if (user) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Text(
                text,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                style = role.bubbleTextStyle(),
                color = if (user) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
