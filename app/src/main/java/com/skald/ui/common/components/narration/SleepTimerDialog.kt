package com.skald.ui.common.components.narration

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.common.StyledText

/**
 * Sleep-timer picker shared by the full player and the reader's narration bar.
 * [defaultMinutes] is the default saved in voice settings, shown preselected.
 */
@Composable
fun SleepTimerDialog(defaultMinutes: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                StyledText(stringResource(id = android.R.string.cancel))
            }
        },
        title = { StyledText(stringResource(id = R.string.tts_sleep_timer)) },
        text = {
            Column {
                listOf(0, 5, 15, 30, 45, 60).forEach { minutes ->
                    TextButton(
                        onClick = { onPick(minutes) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        RadioButton(selected = minutes == defaultMinutes, onClick = null)
                        StyledText(
                            text = if (minutes == 0) stringResource(id = R.string.off)
                            else "$minutes min",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    )
}
