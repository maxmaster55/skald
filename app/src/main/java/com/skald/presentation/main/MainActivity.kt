/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:Suppress("UnusedVariable", "unused")

package com.skald.presentation.main

import android.annotation.SuppressLint
import android.content.Intent
import android.database.CursorWindow
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.withCreationCallback
import kotlinx.collections.immutable.persistentListOf
import com.skald.R
import com.skald.data.analysis.service.NovelAnalysisService
import com.skald.data.settings.SettingsManager
import com.skald.data.tts.playback.NarrationService
import com.skald.domain.repository.AnalysisRepository
import com.skald.presentation.book_info.BookInfoScreen
import com.skald.presentation.browse.BrowseModel
import com.skald.presentation.browse.BrowseScreen
import com.skald.presentation.history.HistoryModel
import com.skald.presentation.history.HistoryScreen
import com.skald.presentation.library.LibraryModel
import com.skald.presentation.library.LibraryScreen
import com.skald.presentation.chat.ChatScreen
import com.skald.presentation.navigator.NavigatorItem
import com.maxmaster.materialmascot.live.LocalShakeDizzy
import com.maxmaster.materialmascot.live.LocalMascotStatus
import com.skald.presentation.mascot.MascotStatusController
import com.skald.presentation.mascot.MascotAction
import com.skald.presentation.mascot.LocalMascotActionSink
import com.maxmaster.materialmascot.live.ShakeDizzyController
import com.maxmaster.materialmascot.live.ShakeDizzyEffect
import com.skald.presentation.navigator.StackEvent
import com.skald.ui.main.MascotStatusHost
import com.skald.presentation.player.PlayerScreen
import com.skald.presentation.reader.ReaderScreen
import com.skald.presentation.settings.MascotSettingsScreen
import com.skald.presentation.settings.SettingsModel
import com.skald.presentation.start.StartScreen
import com.skald.presentation.audiobooks.AudiobooksScreen
import com.skald.ui.common.components.navigation_bar.NavigationBar
import com.skald.ui.common.components.navigation_rail.NavigationRail
import com.skald.ui.common.helpers.ProvideSettings
import com.skald.ui.main.MainActivityKeyboardManager
import com.skald.ui.splash.BotSplashOverlay
import com.skald.ui.navigator.LocalNavigator
import com.skald.ui.navigator.Navigator
import com.skald.ui.navigator.NavigatorTabs
import com.skald.ui.settings.SettingsEffects
import com.skald.ui.theme.BookStoryTheme
import com.skald.ui.theme.Transitions
import java.lang.reflect.Field
import javax.inject.Inject


@SuppressLint("DiscouragedPrivateApi")
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject
    lateinit var settings: SettingsManager

    @Inject
    lateinit var mascotStatusController: MascotStatusController

    @Inject
    lateinit var analysisRepository: AnalysisRepository

    @Inject
    lateinit var audiobookRepository: com.skald.domain.audiobook.AudiobookRepository

    private val settingsModel: SettingsModel by viewModels()

    /** The activity-scoped stack navigator, shared with the Navigator composable. */
    private val navigator: com.skald.presentation.navigator.Navigator by viewModels(
        extrasProducer = {
            defaultViewModelCreationExtras
                .withCreationCallback<com.skald.presentation.navigator.Navigator.Factory> { factory ->
                    factory.create(HistoryScreen)
                }
        }
    )

    /** Set when this launch came from the media notification. */
    private val pendingOpenPlayer = mutableStateOf(false)

    /** Set to a book id when this launch came from an analysis notification. */
    private val pendingOpenAnalysisBookId = mutableStateOf<Int?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {

        super.onCreate(savedInstanceState)

        // A notification tap lands here with an explicit action; route it to the
        // full player once the UI composes.
        if (intent?.action == NarrationService.ACTION_OPEN_PLAYER) {
            pendingOpenPlayer.value = true
        }
        // Same deal for the analysis notification: land on the book it is
        // about, not wherever the app happens to open by default.
        if (intent?.action == NovelAnalysisService.ACTION_OPEN_ANALYSIS) {
            intent?.getIntExtra(NovelAnalysisService.EXTRA_BOOK_ID, -1)
                ?.takeIf { it != -1 }
                ?.let { pendingOpenAnalysisBookId.value = it }
        }

        // Bigger Cursor size for Room
        try {
            val field: Field = CursorWindow::class.java.getDeclaredField("sCursorWindowSize")
            field.isAccessible = true
            field.set(null, 100 * 1024 * 1024)
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // Edge to edge
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)

        setContent {
            // Initializing Screen Models
            val libraryModel = hiltViewModel<LibraryModel>()
            val historyModel = hiltViewModel<HistoryModel>()
            val browseModel = hiltViewModel<BrowseModel>()

            SettingsEffects(
                effects = settingsModel.effects
            )

            // Shake the phone and the companion gets dizzy (with a light
            // buzz back, unless the user muted it). One activity-wide
            // controller; hosts opt in below.
            val shakeBuzzEnabled = rememberUpdatedState(settings.mascotShakeBuzz.value)
            val shakeDizzy = remember {
                ShakeDizzyController(
                    this@MainActivity,
                    vibrationEnabled = { shakeBuzzEnabled.value }
                )
            }
            ShakeDizzyEffect(shakeDizzy)

            // One status bus for every bot instance: provided here, consumed
            // by CompanionBot wherever a companion is on stage.
            CompositionLocalProvider(
                LocalShakeDizzy provides shakeDizzy,
                LocalMascotStatus provides mascotStatusController.mascotBus
            ) {
                ProvideSettings(settings) {
                val tabs = persistentListOf(
                    NavigatorItem(
                        screen = HistoryScreen,
                        title = R.string.listen_screen,
                        tooltip = R.string.listen_content_desc,
                        selectedIcon = R.drawable.listen_screen_filled,
                        unselectedIcon = R.drawable.listen_screen_outlined
                    ),
                    NavigatorItem(
                        screen = LibraryScreen,
                        title = R.string.library_screen,
                        tooltip = R.string.library_content_desc,
                        selectedIcon = R.drawable.library_screen_filled,
                        unselectedIcon = R.drawable.library_screen_outlined
                    ),
                    NavigatorItem(
                        screen = BrowseScreen,
                        title = R.string.browse_screen,
                        tooltip = R.string.browse_content_desc,
                        selectedIcon = R.drawable.browse_screen_filled,
                        unselectedIcon = R.drawable.browse_screen_outlined
                    ),
                    NavigatorItem(
                        screen = AudiobooksScreen,
                        title = R.string.audiobooks_screen,
                        tooltip = R.string.audiobooks_content_desc,
                        selectedIcon = R.drawable.audiobooks_screen_filled,
                        unselectedIcon = R.drawable.audiobooks_screen_outlined
                    )
                )

                MainActivityKeyboardManager()

                if (settings.initialized.collectAsStateWithLifecycle().value) {
                    BookStoryTheme(
                        theme = settings.theme.value,
                        isDark = settings.darkTheme.value.isDark(),
                        isPureDark = settings.pureDark.value.isPureDark(this),
                        themeContrast = settings.themeContrast.value
                    ) {
                        Navigator(
                            initialScreen = if (settings.showStartScreen.value) StartScreen
                            else HistoryScreen,
                            transitionSpec = { lastEvent ->
                                when (lastEvent) {
                                    StackEvent.DEFAULT -> {
                                        Transitions.SlidingTransitionIn
                                            .togetherWith(Transitions.SlidingTransitionOut)
                                    }

                                    StackEvent.POP -> {
                                        Transitions.BackSlidingTransitionIn
                                            .togetherWith(Transitions.BackSlidingTransitionOut)
                                    }
                                }
                            },
                            contentKey = {
                                when (it) {
                                    is LibraryScreen, is HistoryScreen, is BrowseScreen, is AudiobooksScreen -> "tabs"
                                    else -> it
                                }
                            },
                            backHandlerEnabled = { it != StartScreen }
                        ) { screen ->
                            // A cold start from the notification: wait for the
                            // navigator to exist, then surface the full player.
                            if (pendingOpenPlayer.value) {
                                val navigatorNow = LocalNavigator.current
                                LaunchedEffect(Unit) {
                                    pendingOpenPlayer.value = false
                                    navigatorNow.push(PlayerScreen)
                                }
                            }
                            // Same for a cold start from the analysis notification.
                            pendingOpenAnalysisBookId.value?.let { bookId ->
                                val navigatorNow = LocalNavigator.current
                                LaunchedEffect(bookId) {
                                    pendingOpenAnalysisBookId.value = null
                                    navigatorNow.push(BookInfoScreen(bookId))
                                }
                            }

                            when (screen) {
                                is LibraryScreen, is HistoryScreen, is BrowseScreen, is AudiobooksScreen -> {
                                    NavigatorTabs(
                                        currentTab = screen,
                                        transitionSpec = {
                                            Transitions.FadeTransitionIn
                                                .togetherWith(Transitions.FadeTransitionOut)
                                        },
                                        navigationBar = {
                                            NavigationBar(
                                                tabs = tabs,
                                                showLabels = settings.showNavigationLabels.value
                                            )
                                        },
                                        navigationRail = {
                                            NavigationRail(
                                                tabs = tabs,
                                                showLabels = settings.showNavigationLabels.value
                                            )
                                        },
                                        mascotStatusController = mascotStatusController,
                                        showMascot = true
                                    ) { tab ->
                                        tab.Content()
                                    }
                                }

                                else -> {
                                    Box(Modifier.fillMaxSize()) {
                                        // Every pushed screen (Player, BookInfo, Reader,
                                        // Chapters...) gets its own action holder here,
                                        // the same way NavigatorTabs.kt does for the four
                                        // tabs — without this, SetMascotAction on any
                                        // non-tab screen was a silent no-op and the bot
                                        // was decoration everywhere outside the tab bar.
                                        val mascotAction = remember { mutableStateOf<MascotAction?>(null) }
                                        val screenNavigator = LocalNavigator.current
                                        CompositionLocalProvider(LocalMascotActionSink provides mascotAction) {
                                            screen.Content()
                                            // Reading is an immersive surface and the
                                            // mascot settings page already contains a
                                            // large live preview. Do not float another
                                            // companion over either screen's content.
                                            // Reader included now: narration failures were invisible there.
                                            if (screen !is MascotSettingsScreen) {
                                                MascotStatusHost(
                                                    mascotStatusController,
                                                    Modifier.align(Alignment.BottomEnd).padding(12.dp),
                                                    defaultAction = MascotAction(R.string.mascot_action_chat) {
                                                        screenNavigator.push(ChatScreen())
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // The companion winks at you while settings load, then fades
                // into the app. Inside ProvideSettings so it renders YOUR
                // customized bot via CompanionBot.
                val appInitialized = settings.initialized.collectAsStateWithLifecycle(false).value
                var splashBeatElapsed by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    kotlinx.coroutines.delay(1200)
                    splashBeatElapsed = true
                }
                BotSplashOverlay(
                    visible = !appInitialized || !splashBeatElapsed
                )
                }
            }
        }

    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)

        // A media-notification tap while the activity is already up (e.g. the
        // reader is open and playing): surface the full player on the existing
        // stack rather than the cold-start path above.
        if (intent.action == NarrationService.ACTION_OPEN_PLAYER) {
            navigator.push(PlayerScreen)
        }
        // Same deal for an analysis-notification tap arriving while already open.
        if (intent.action == NovelAnalysisService.ACTION_OPEN_ANALYSIS) {
            intent.getIntExtra(NovelAnalysisService.EXTRA_BOOK_ID, -1)
                .takeIf { it != -1 }
                ?.let { navigator.push(BookInfoScreen(it)) }
        }
    }

    override fun onStart() {
        super.onStart()
        // Anything the pipeline was part-way through when the process last died —
        // or when the background service was stopped while we were away — gets
        // picked up here, from the stage it reached rather than the start. On
        // every foreground return, not just cold start, so a device that stops
        // the background service does not leave the queue dead until the app is
        // fully restarted. Idempotent: the service skips books already queued.
        analysisRepository.resumeUnfinished()
        // Same deal for audiobooks a previous process died mid-render: only rows
        // still marked GENERATING are resumed; a run the user stopped stays paused.
        audiobookRepository.resumeUnfinished()
        // Every open or return: the companion lights up to see you again.
        mascotStatusController.greet()
    }

    override fun onDestroy() {
        // The activity can be destroyed while foreground work is still running
        // (rotation, task removal, or Android reclaiming the UI process). The
        // analysis and TTS services deliberately outlive this activity and use
        // application.cacheDir for model delegates, copied input files, and
        // temporary audio. Clearing the whole directory here races those
        // services and makes an otherwise resumable analysis fail with missing
        // files. Android owns cache eviction; service-owned temporary files
        // are cleaned up by their respective operations.
        super.onDestroy()
    }
}
