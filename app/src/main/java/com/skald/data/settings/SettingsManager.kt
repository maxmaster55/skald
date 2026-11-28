/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:Suppress("RemoveExplicitTypeArguments")

package com.skald.data.settings

import android.app.Application
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.skald.core.data.CoreData
import com.skald.core.data.BotIconManager
import com.skald.core.language.Language
import com.skald.core.language.LanguageUtils
import com.skald.core.log.logE
import com.skald.core.log.logI
import com.skald.data.local.data_store.DataStore
import com.skald.data.settings.model.Setting
import com.skald.presentation.browse.model.BrowseLayout
import com.skald.presentation.browse.model.BrowseSortOrder
import com.skald.presentation.widget.BotWidgetProvider
import com.skald.presentation.widget.WidgetMascot
import com.skald.presentation.library.model.LibraryLayout
import com.skald.presentation.library.model.LibrarySortOrder
import com.skald.presentation.library.model.LibraryTitlePosition
import com.skald.presentation.reader.model.ReaderColorEffects
import com.skald.presentation.reader.model.ReaderFontThickness
import com.skald.presentation.reader.model.ReaderHorizontalGesture
import com.skald.presentation.reader.model.ReaderProgressCount
import com.skald.presentation.reader.model.ReaderReadingMode
import com.skald.presentation.reader.model.ReaderScreenOrientation
import com.skald.presentation.reader.model.ReaderTextAlignment
import com.skald.ui.reader.data.ReaderData
import com.skald.ui.reader.model.FontWithName
import com.skald.ui.theme.model.DarkTheme
import com.skald.ui.theme.model.HorizontalAlignment
import com.skald.ui.theme.model.PureDark
import com.skald.ui.theme.model.Theme
import com.skald.ui.theme.model.ThemeContrast
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "SettingsManager"

@Suppress("UNCHECKED_CAST")
@Singleton
class SettingsManager @Inject constructor(
    private val dataStore: DataStore,
    private val application: Application
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    // Writes go through a single-threaded view of IO: with a multi-threaded
    // dispatcher, rapid slider updates could land out of order and persist a
    // stale value.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val writeScope = CoroutineScope(Dispatchers.IO.limitedParallelism(1) + SupervisorJob())

    private val settingsCount = AtomicInteger(0)
    private val initializedSettingsCount = AtomicInteger(0)

    private val _initialized = MutableStateFlow(false)
    val initialized = _initialized.asStateFlow()


    /* ------ Settings --------------------------- */
    /* ------ General ---------------------------- */
    val language = setting<Language, String>(
        key = stringPreferencesKey("language"),
        default = LanguageUtils.findLanguage(
            languages = CoreData.languages,
            locale = Locale.getDefault(),
            defaultLanguage = CoreData.defaultLanguage
        ),
        serialize = { it.locale.toLanguageTag() },
        deserialize = { languageTag ->
            val locale = Locale.forLanguageTag(languageTag)
            LanguageUtils.findLanguage(
                languages = CoreData.languages,
                locale = locale,
                defaultLanguage = CoreData.defaultLanguage
            )
        }
    )
    val theme = setting<Theme, String>(
        key = stringPreferencesKey("theme"), default = Theme.entries().first(),
        serialize = { it.name }, deserialize = { Theme.valueOf(it) }
    )
    val darkTheme = setting<DarkTheme, String>(
        key = stringPreferencesKey("dark_theme"), default = DarkTheme.FOLLOW_SYSTEM,
        serialize = { it.name }, deserialize = { DarkTheme.valueOf(it) }
    )
    val pureDark = setting<PureDark, String>(
        key = stringPreferencesKey("pure_dark"), default = PureDark.OFF,
        serialize = { it.name }, deserialize = { PureDark.valueOf(it) }
    )
    val absoluteDark = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("absolute_dark"), default = false
    )
    val themeContrast = setting<ThemeContrast, String>(
        key = stringPreferencesKey("theme_contrast"), default = ThemeContrast.STANDARD,
        serialize = { it.name }, deserialize = { ThemeContrast.valueOf(it) }
    )
    val showStartScreen = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("guide"), default = true
    )
    val doublePressExit = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("double_press_exit"), default = false
    )
    val showNavigationLabels = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("show_navigation_labels"), default = true
    )
    val hapticFeedback = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("haptic_feedback"), default = true
    )
    val notifyAnalysisComplete = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("notify_analysis_complete"), default = true
    )

    // Active online catalog source id ("" = let the app pick its default).
    val onlineSource = setting<String, String>(
        key = stringPreferencesKey("online_source"), default = ""
    )

    /* ------ Reader ----------------------------- */
    val mascotEnabled = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("mascot_enabled"), default = true
    )
    val mascotColor = setting<String, String>(
        key = stringPreferencesKey("mascot_color"), default = "THEME"
    )
    val mascotStyle = setting<String, String>(
        key = stringPreferencesKey("mascot_style"), default = "BOOK_WISP"
    )
    val mascotExpression = setting<String, String>(
        key = stringPreferencesKey("mascot_expression"), default = "CURIOUS"
    )
    val mascotMotion = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("mascot_motion"), default = true    )
    val mascotMotionIntensity = setting<String, String>(
        key = stringPreferencesKey("mascot_motion_intensity"), default = "LIVELY"
    )
    val mascotEyeStyle = setting<String, String>(
        key = stringPreferencesKey("mascot_eye_style"), default = "CLASSIC"
    )
    /**
     * Catalogs pinned for multi-source search, as a comma-separated id list.
     * Empty means search only the selected catalog.
     */
    val pinnedSources = setting<String, String>(
        key = stringPreferencesKey("pinned_sources"), default = ""
    )

    /**
     * Whether the library's own search also asks the online catalogs.
     *
     * Off by default: searching your shelf is instant and offline, and a
     * reader who has never opened the catalogs should not start paying network
     * latency for typing in their own library.
     */
    val librarySearchOnline = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("library_search_online"), default = false
    )

    /**
     * Whether that online search sweeps EVERY catalog rather than the pinned
     * set. 170-odd sources answer at wildly different speeds, so this is the
     * user's call to make, not a default.
     */
    val librarySearchAllSources = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("library_search_all_sources"), default = false
    )

    /** Flat (the measured 2D look) or chrome (lit body, glowing eyes). */
    val mascotFinish = setting<String, String>(
        key = stringPreferencesKey("mascot_finish"), default = "CHROME"
    )
    val mascotShape = setting<String, String>(
        key = stringPreferencesKey("mascot_shape"), default = "BALL"
    )
    val mascotCatEars = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("mascot_cat_ears"), default = false
    )
    /** Where the companion lives: "FLOATING" (pill over content) or "NAV_BAR" (centered in the bottom bar). */
    val mascotPlacement = setting<String, String>(
        key = stringPreferencesKey("mascot_placement"), default = "FLOATING"
    )
    val mascotShakeBuzz = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("mascot_shake_buzz"), default = true
    )

    val mascotReactToStatus = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("mascot_react_to_status"), default = true
    )
    val fontFamily = setting<FontWithName, String>(
        key = stringPreferencesKey("font"), default = ReaderData.fonts[0],
        serialize = { it.id }, deserialize = { id ->
            ReaderData.fonts.find { it.id == id } ?: ReaderData.fonts[0]
        }
    )
    val fontThickness = setting<ReaderFontThickness, String>(
        key = stringPreferencesKey("font_thickness"), default = ReaderFontThickness.NORMAL,
        serialize = { it.name }, deserialize = { ReaderFontThickness.valueOf(it) }
    )
    val italic = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("font_style"), default = false
    )
    val fontSize = setting<Int, Int>(
        key = intPreferencesKey("font_size"), default = 16
    )
    val lineHeight = setting<Int, Int>(
        key = intPreferencesKey("line_height"), default = 4
    )
    val paragraphHeight = setting<Int, Int>(
        key = intPreferencesKey("paragraph_height"), default = 8
    )
    val paragraphIndentation = setting<Int, Int>(
        key = intPreferencesKey("paragraph_indentation_int"), default = 0
    )
    val sidePadding = setting<Int, Int>(
        key = intPreferencesKey("side_padding"), default = 6
    )
    val verticalPadding = setting<Int, Int>(
        key = intPreferencesKey("vertical_padding"), default = 0
    )
    val doubleClickTranslation = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("double_click_translation"), default = false
    )
    val fastColorPresetChange = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("fast_color_preset_change"), default = true
    )
    val textAlignment = setting<ReaderTextAlignment, String>(
        key = stringPreferencesKey("text_alignment"), default = ReaderTextAlignment.JUSTIFY,
        serialize = { it.name }, deserialize = { ReaderTextAlignment.valueOf(it) }
    )
    val letterSpacing = setting<Int, Int>(
        key = intPreferencesKey("letter_spacing"), default = 0
    )
    val cutoutPadding = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("cutout_padding"), default = false
    )
    val fullscreen = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("fullscreen"), default = true
    )
    val keepScreenOn = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("keep_screen_on"), default = true
    )
    val hideBarsOnFastScroll = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("hide_bars_on_fast_scroll"), default = false
    )
    val perceptionExpander = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("perception_expander"), default = false
    )
    val perceptionExpanderPadding = setting<Int, Int>(
        key = intPreferencesKey("perception_expander_padding"), default = 5
    )
    val perceptionExpanderThickness = setting<Int, Int>(
        key = intPreferencesKey("perception_expander_thickness"), default = 4
    )
    val horizontalLimiter = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("horizontal_limiter"), default = false
    )
    val horizontalLimiterHeight = setting<Int, Int>(
        key = intPreferencesKey("horizontal_limiter_height"), default = 6
    )
    val horizontalLimiterVerticalOffset = setting<Float, Double>(
        key = doublePreferencesKey("horizontal_limiter_vertical_offset"), default = 0.5f,
        serialize = { it.toDouble() }, deserialize = { it.toFloat() }
    )
    val horizontalLimiterRuler = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("horizontal_limiter_ruler"), default = true
    )
    val horizontalLimiterRulerThickness = setting<Int, Int>(
        key = intPreferencesKey("horizontal_limiter_ruler_thickness"), default = 4
    )
    val horizontalLimiterDimming = setting<Float, Double>(
        key = doublePreferencesKey("horizontal_limiter_dimming"), default = 0.0f,
        serialize = { it.toDouble() }, deserialize = { it.toFloat() }
    )
    val screenOrientation = setting<ReaderScreenOrientation, String>(
        key = stringPreferencesKey("screen_orientation"), default = ReaderScreenOrientation.DEFAULT,
        serialize = { it.name }, deserialize = { ReaderScreenOrientation.valueOf(it) }
    )
    val customScreenBrightness = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("custom_screen_brightness"), default = false
    )
    val screenBrightness = setting<Float, Double>(
        key = doublePreferencesKey("screen_brightness"), default = 0.5f,
        serialize = { it.toDouble() }, deserialize = { it.toFloat() }
    )
    val readerColorAutoTheme = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("reader_color_auto_theme"), default = true
    )
    val readingMode = setting<ReaderReadingMode, String>(
        key = stringPreferencesKey("reading_mode"), default = ReaderReadingMode.CONTINUOUS,
        serialize = { it.name }, deserialize = { ReaderReadingMode.valueOf(it) }
    )
    val horizontalGesture = setting<ReaderHorizontalGesture, String>(
        key = stringPreferencesKey("horizontal_gesture"), default = ReaderHorizontalGesture.OFF,
        serialize = { it.name }, deserialize = { ReaderHorizontalGesture.valueOf(it) }
    )
    val horizontalGestureScroll = setting<Float, Double>(
        key = doublePreferencesKey("horizontal_gesture_scroll"), default = 0.7f,
        serialize = { it.toDouble() }, deserialize = { it.toFloat() }
    )
    val horizontalGestureSensitivity = setting<Float, Double>(
        key = doublePreferencesKey("horizontal_gesture_sensitivity"), default = 0.6f,
        serialize = { it.toDouble() }, deserialize = { it.toFloat() }
    )
    val horizontalGestureAlphaAnim = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("horizontal_gesture_alpha_anim_bool"), default = true
    )
    val horizontalGesturePullAnim = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("horizontal_gesture_pull_anim"), default = true
    )
    val horizontalGestureDisableScrolling = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("horizontal_gesture_disable_scrolling"), default = false
    )
    val bottomBarPadding = setting<Int, Int>(
        key = intPreferencesKey("bottom_bar_padding"), default = 0
    )
    val highlightedReading = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("highlighted_reading"), default = false
    )
    val highlightedReadingThickness = setting<Int, Int>(
        key = intPreferencesKey("highlighted_reading_thickness"), default = 2
    )
    val highlightedReadingAlpha = setting<Float, Double>(
        key = doublePreferencesKey("highlighted_reading_alpha"), default = 0.18f,
        serialize = { it.toDouble() }, deserialize = { it.toFloat() }
    )
    val chapterTitleAlignment = setting<ReaderTextAlignment, String>(
        key = stringPreferencesKey("chapter_title_alignment"),
        default = ReaderTextAlignment.JUSTIFY,
        serialize = { it.name }, deserialize = { ReaderTextAlignment.valueOf(it) }
    )
    val images = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("images"), default = true
    )
    val imagesCaptions = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("images_captions"), default = true
    )
    val imagesCornersRoundness = setting<Int, Int>(
        key = intPreferencesKey("images_corners_roundness"), default = 8
    )
    val imagesAlignment = setting<HorizontalAlignment, String>(
        key = stringPreferencesKey("images_alignment"), default = HorizontalAlignment.START,
        serialize = { it.name }, deserialize = { HorizontalAlignment.valueOf(it) }
    )
    val imagesWidth = setting<Float, Double>(
        key = doublePreferencesKey("images_width"), default = 0.8f,
        serialize = { it.toDouble() }, deserialize = { it.toFloat() }
    )
    val imagesColorEffects = setting<ReaderColorEffects, String>(
        key = stringPreferencesKey("images_color_effects"), default = ReaderColorEffects.OFF,
        serialize = { it.name }, deserialize = { ReaderColorEffects.valueOf(it) }
    )
    val progressBar = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("progress_bar"), default = false
    )
    val progressBarPadding = setting<Int, Int>(
        key = intPreferencesKey("progress_bar_padding"), default = 4
    )
    val progressBarAlignment = setting<HorizontalAlignment, String>(
        key = stringPreferencesKey("progress_bar_alignment"), default = HorizontalAlignment.CENTER,
        serialize = { it.name }, deserialize = { HorizontalAlignment.valueOf(it) }
    )
    val progressBarFontSize = setting<Int, Int>(
        key = intPreferencesKey("progress_bar_font_size"), default = 8
    )
    val progressCount = setting<ReaderProgressCount, String>(
        key = stringPreferencesKey("progress_count"), default = ReaderProgressCount.PERCENTAGE,
        serialize = { it.name }, deserialize = { ReaderProgressCount.valueOf(it) }
    )
    val readerTopBarProgress = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("reader_top_bar_progress"), default = true
    )
    val readerProgressPill = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("reader_progress_pill"), default = true
    )

    /* ------ Library ---------------------------- */
    val libraryLayout = setting<LibraryLayout, String>(
        key = stringPreferencesKey("library_layout"), default = LibraryLayout.GRID,
        serialize = { it.name }, deserialize = { LibraryLayout.valueOf(it) }
    )
    val libraryAutoGridSize = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("library_auto_grid_size"), default = true
    )
    val libraryGridSize = setting<Int, Int>(
        key = intPreferencesKey("library_grid_size"), default = 0
    )
    val libraryTitlePosition = setting<LibraryTitlePosition, String>(
        key = stringPreferencesKey("library_title_position"), default = LibraryTitlePosition.BELOW,
        serialize = { it.name }, deserialize = { LibraryTitlePosition.valueOf(it) }
    )
    val libraryShowReadButton = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("library_show_read_button"), default = true
    )
    val libraryShowProgress = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("library_show_progress"), default = true
    )
    val libraryShowBookCount = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("library_show_book_count"), default = true
    )
    val libraryShowCategoryTabs = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("library_show_category_tabs"), default = true
    )
    val libraryShowDefaultTab = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("library_show_default_tab"), default = false
    )
    val librarySortOrder = setting<LibrarySortOrder, String>(
        key = stringPreferencesKey("library_sort_order"), default = LibrarySortOrder.LAST_READ,
        serialize = { it.name }, deserialize = { LibrarySortOrder.valueOf(it) }
    )
    val librarySortOrderDescending = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("library_sort_order_descending"), default = true
    )
    val libraryPerCategorySort = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("library_per_category_sort"), default = false
    )

    /* ------ Browse ----------------------------- */
    val browseLayout = setting<BrowseLayout, String>(
        key = stringPreferencesKey("browse_layout"), default = BrowseLayout.LIST,
        serialize = { it.name }, deserialize = { BrowseLayout.valueOf(it) }
    )
    val browseAutoGridSize = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("browse_auto_grid_size"), default = true
    )
    val browseGridSize = setting<Int, Int>(
        key = intPreferencesKey("browse_grid_size"), default = 0
    )
    val browseSortOrder = setting<BrowseSortOrder, String>(
        key = stringPreferencesKey("browse_sort_order"), default = BrowseSortOrder.LAST_MODIFIED,
        serialize = { it.name }, deserialize = { BrowseSortOrder.valueOf(it) }
    )
    val browseSortOrderDescending = setting<Boolean, Boolean>(
        key = booleanPreferencesKey("browse_sort_order_descending"), default = true
    )
    val browseIncludedFilterItems = setting<List<String>, Set<String>>(
        key = stringSetPreferencesKey("browse_included_filter_items"), default = emptyList(),
        serialize = { it.toSet() }, deserialize = { it.toList() }
    )
    val browsePinnedPaths = setting<List<String>, Set<String>>(
        key = stringSetPreferencesKey("browse_pinned_paths"), default = emptyList(),
        serialize = { it.toSet() }, deserialize = { it.toList() }
    )
    /* - - - - - - - - - - - - - - - - - - - - - - */


    private fun <T, P> setting(
        key: Preferences.Key<P>,
        default: T,
        serialize: (T) -> P = { it as P },
        deserialize: (P) -> T = { it as T }
    ): Setting<T, P> {
        settingsCount.incrementAndGet()

        return Setting<T, P>(
            key = key,
            default = default,
            setSetting = {
                writeScope.launch {
                    // Never let a persistence or side-effect failure kill the
                    // process (the scope has no exception handler): a failed
                    // PackageManager call or disk hiccup must not crash the app.
                    runCatching {
                        logI(TAG, "Updating setting: [${key.name}].")
                        dataStore.putData(key, it)
                        // Refresh only after persistence. Reading before putData
                        // completes races and used to redraw the previous look.
                        if (key.name in WidgetMascot.settingNames) {
                            BotWidgetProvider.refresh(application)
                            BotIconManager.customizationChanged(application, dataStore, key.name)
                        }
                    }.onFailure { error ->
                        logE(TAG, "Failed to persist setting [${key.name}]: $error")
                    }
                }
            },
            serialize = serialize,
            deserialize = deserialize,
            // First-launch default seeding persists silently: fanning the
            // widget/icon refresh out for ~8 mascot defaults on every fresh
            // install flipped launcher icons and spammed PACKAGE_CHANGED
            // broadcasts before the user touched anything.
            initSetting = { seed ->
                writeScope.launch {
                    runCatching {
                        dataStore.putData(key, seed)
                    }.onFailure { error ->
                        logE(TAG, "Failed to seed default for [${key.name}]: $error")
                    }
                }
            }
        ).also { setting ->
            scope.launch {
                try {
                    // A read error keeps the in-memory default and writes
                    // nothing; only a genuinely absent key gets seeded.
                    setting.init(dataStore.getNullableData<P>(key))
                    logI(TAG, "Successfully initialized setting: [${key.name}].")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logE(TAG, "Failed to load setting [${key.name}], using default: $e")
                } finally {
                    // Always count it, or `initialized` never flips and the
                    // splash screen stays up forever.
                    initializeSetting()
                }
            }
        }
    }

    private fun initializeSetting() {
        if (initializedSettingsCount.incrementAndGet() == settingsCount.get()) {
            logI(TAG, "Successfully initialized all $settingsCount settings.")
            _initialized.update { true }
        }
    }
}
