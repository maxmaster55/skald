/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.browse.online.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.data.source.SourceKeys

/** Settings > Browse > Sources: user-supplied API keys, empty by default. */
@Composable
fun SourceKeysOption() {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.settings_source_keys), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.settings_source_keys_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        KeyField(SourceKeys.NOVELCOOL_APP_ID, stringResource(R.string.settings_source_key_novelcool_app_id))
        KeyField(SourceKeys.NOVELCOOL_SECRET, stringResource(R.string.settings_source_key_novelcool_secret))
        KeyField(SourceKeys.RULATE_KEY, stringResource(R.string.settings_source_key_rulate))
    }
}

@Composable
private fun KeyField(name: String, label: String) {
    var value by remember(name) { mutableStateOf(SourceKeys.get(name)) }
    OutlinedTextField(
        value = value,
        onValueChange = {
            value = it
            SourceKeys.set(name, it)
        },
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
    )
}
