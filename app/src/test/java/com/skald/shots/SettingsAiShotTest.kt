/*
 * Skald — Stage 5 settings rows and AI screen states, light and dark.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.shots

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DisplaySettings
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.LocalLibrary
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.skald.ui.common.components.chat.ChatBubble
import com.skald.ui.common.components.chat.ChatRole
import com.skald.ui.common.components.search.SkaldSearchField
import com.skald.ui.common.components.settings_row.RowTrailing
import com.skald.ui.common.components.settings_row.SettingsGroup
import com.skald.ui.common.components.settings_row.SettingsRow
import com.skald.ui.common.components.settings_row.rowPosition
import com.skald.ui.states.AskEmpty
import com.skald.ui.states.AskError
import com.skald.ui.states.AskNoModel
import com.skald.ui.states.AskThinking
import com.skald.ui.states.CharacterLoading
import com.skald.ui.states.ModelSearchEmpty
import com.skald.ui.states.ModelSearchError
import com.skald.ui.states.ModelSearchLoading
import com.skald.ui.states.RankingEmpty
import com.skald.ui.states.RankingError
import com.skald.ui.states.RankingTesting
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = PHONE)
class SettingsAiShotTest {

    @Test
    fun settings() = shoot("Settings-Content") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val reading = listOf(
                Triple(Icons.Outlined.LocalLibrary, "Reader", "Fonts, spacing, page turns"),
                Triple(Icons.Outlined.AutoAwesome, "AI & Voice", "Models, voices, hardware ranking")
            )
            val look = listOf(
                Triple(Icons.Outlined.Palette, "Appearance", "Theme, colors, contrast"),
                Triple(Icons.Outlined.Face, "Companion", "Mascot style and motion")
            )
            val app = listOf(
                Triple(Icons.Outlined.Explore, "Browse", "Files and folders"),
                Triple(Icons.Outlined.DisplaySettings, "General", "Language, haptics, updates")
            )
            listOf("Reading" to reading, "Look and feel" to look, "App" to app).forEach { (title, rows) ->
                SettingsGroup(title = title) {
                    rows.forEachIndexed { i, (icon, name, sub) ->
                        SettingsRow(name, {}, rowPosition(i, rows.size), subtitle = sub, leading = icon)
                    }
                }
            }
        }
    }

    @Test
    fun aiVoiceFeatures() = shoot("AiVoiceSettings-Content") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SettingsGroup(title = "Models") {
                SettingsRow("Answering questions", {}, rowPosition(0, 3), subtitle = "Qwen2.5 1.5B", trailing = RowTrailing.Value("96 ms"))
                SettingsRow("Semantic search", {}, rowPosition(1, 3), subtitle = "MiniLM L6 · 6 MB", trailing = RowTrailing.Value("18 ms"))
                SettingsRow("Reading aloud", {}, rowPosition(2, 3), subtitle = "Kokoro 82M", trailing = RowTrailing.Value("142 ms"))
            }
            SettingsGroup(title = "Features") {
                SettingsRow("Deep character scan (AI)", {}, rowPosition(0, 3), subtitle = "Requires the character AI model", trailing = RowTrailing.Toggle(false))
                SettingsRow("Book details online", {}, rowPosition(1, 3), subtitle = "Look up a cover and description from Open Library", trailing = RowTrailing.Toggle(true))
                SettingsRow("Wi-Fi only downloads", {}, rowPosition(2, 3), subtitle = "Refuse to download voice and AI models on mobile data", trailing = RowTrailing.Toggle(true))
            }
        }
    }

    @Test
    fun askContent() = shoot("Ask-Content") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ChatBubble(ChatRole.User, "Who is the Fool, really?")
            ChatBubble(
                ChatRole.Ai,
                "The Fool is the identity Klein takes on above the grey fog — a figure he invents to gather the Tarot Club."
            )
        }
    }

    @Test
    fun askEmpty() = shoot("Ask-Empty") { AskEmpty(onSuggestion = {}) }

    @Test
    fun askThinking() = shoot("Ask-Thinking") { AskThinking() }

    @Test
    fun askNoModel() = shoot("Ask-NoModel") { AskNoModel(onGetModel = {}) }

    @Test
    fun askError() = shoot("Ask-Error") {
        AskError(
            "llama_decode failed: ggml_backend_cpu_alloc: not enough memory (requested 512 MiB)",
            onRetry = {},
            onChangeModel = {},
            initiallyShowDetail = true
        )
    }

    @Test
    fun characterLoading() = shoot("Character-Loading") { CharacterLoading() }

    @Test
    fun modelBrowserLoading() = shoot("ModelBrowser-Loading") {
        Column {
            SkaldSearchField("qwen 0.5b", {}, {}, hint = "Search Hugging Face", modifier = Modifier.padding(16.dp))
            ModelSearchLoading()
        }
    }

    @Test
    fun modelBrowserEmpty() = shoot("ModelBrowser-Empty") {
        Column {
            SkaldSearchField("tinystories-ggml", {}, {}, hint = "Search Hugging Face", modifier = Modifier.padding(16.dp))
            ModelSearchEmpty()
        }
    }

    @Test
    fun modelBrowserError() = shoot("ModelBrowser-Error") {
        ModelSearchError("UnknownHostException: huggingface.co", onRetry = {})
    }

    @Test
    fun rankingTesting() = shoot("HardwareRanking-Loading") { RankingTesting() }

    @Test
    fun rankingEmpty() = shoot("HardwareRanking-Empty") { RankingEmpty(onRun = {}) }

    @Test
    fun rankingError() = shoot("HardwareRanking-Error") { RankingError("Vulkan probe crashed", onRetry = {}) }
}
