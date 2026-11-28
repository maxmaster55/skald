/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.skald.domain.tts.TtsEngineId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Application.ttsDataStore: DataStore<Preferences> by preferencesDataStore("tts")

/**
 * Narration preferences, kept in their own store rather than mixed into the
 * reader's so that voice settings survive independently of theme and layout.
 */
@Singleton
class TtsPreferences @Inject constructor(
    private val application: Application
) {

    private val store get() = application.ttsDataStore

    /**
     * Defaults to Matcha: a neural voice is what this app is for, and the
     * device's own engine is a fallback rather than an ambition.
     *
     * Matcha needs its model downloaded, so on a first run this points at a
     * voice that is not there yet. That is deliberate and safe —
     * [com.skald.data.tts.playback.NarrationSession.loadEngineWithFallback]
     * falls back to an installed engine (SYSTEM is built in, so one always
     * exists) without persisting the fallback, so playback still works on day
     * one and quietly upgrades itself the moment Matcha finishes downloading.
     */
    val engineId: Flow<TtsEngineId> = store.data.map { prefs ->
        prefs[ENGINE]?.let { runCatching { TtsEngineId.valueOf(it) }.getOrNull() }
            ?: TtsEngineId.MATCHA
    }

    val voiceId: Flow<Int> = store.data.map { it[VOICE] ?: 0 }

    val speed: Flow<Float> = store.data.map { it[SPEED] ?: 1.0f }

    /**
     * Voice pitch, 1.0 being the engine's natural pitch. Only the system engine
     * honours this — [AndroidSystemTtsEngine] wraps Android's own
     * [android.speech.tts.TextToSpeech], which supports pitch shifting
     * natively. The neural engines synthesize a fixed voice timbre per model
     * and have no pitch knob to turn, so the setting quietly has no effect
     * there rather than pretending to resample audio it was never asked to.
     */
    val pitch: Flow<Float> = store.data.map { it[PITCH] ?: 1.0f }

    val sleepTimerMinutes: Flow<Int> = store.data.map { it[SLEEP_TIMER] ?: 0 }

    /**
     * Whether to give each detected character their own voice. Off by default:
     * it only helps on a multi-speaker engine and some readers prefer a single
     * narrator.
     */
    val characterVoices: Flow<Boolean> = store.data.map { it[CHARACTER_VOICES] ?: false }

    /**
     * Whether to run the on-device LLM deep scan for more accurate speaker and
     * gender detection. Needs the model downloaded; off by default.
     */
    val deepCharacterScan: Flow<Boolean> = store.data.map { it[DEEP_SCAN] ?: false }

    /** Tone is prepared privately in small chapter batches by default. */
    val toneNarration: Flow<Boolean> = store.data.map { it[TONE_NARRATION] ?: true }
    val toneAnalysisScope: Flow<com.skald.domain.tts.narration.ToneAnalysisScope> = store.data.map {
        runCatching {
            com.skald.domain.tts.narration.ToneAnalysisScope.valueOf(it[TONE_ANALYSIS_SCOPE] ?: "CHAPTER_BUFFER")
        }.getOrDefault(com.skald.domain.tts.narration.ToneAnalysisScope.CHAPTER_BUFFER)
    }
    /** Number of future chapters prepared in chapter-buffer tone mode. */
    val toneBufferChapters: Flow<Int> = store.data.map { it[TONE_BUFFER_CHAPTERS] ?: 2 }

    /**
     * Which of the available deep-scan models is selected. The model itself is
     * downloaded independently of this; the choice only decides which file the
     * scan loads.
     */
    val deepScanModelId: Flow<String> = store.data.map {
        it[DEEP_SCAN_MODEL_ID] ?: com.skald.data.tts.DeepScanModel.DEFAULT.id
    }

    suspend fun setEngine(id: TtsEngineId) = store.edit { prefs ->
        prefs[ENGINE] = id.name
        // Speaker indices mean different things to different models, so a
        // carried-over voice id would silently select the wrong narrator.
        prefs[VOICE] = 0
    }

    suspend fun setVoice(id: Int) = store.edit { it[VOICE] = id }

    suspend fun setSpeed(value: Float) = store.edit { it[SPEED] = value }

    suspend fun setPitch(value: Float) = store.edit { it[PITCH] = value }

    suspend fun setSleepTimerMinutes(minutes: Int) = store.edit { it[SLEEP_TIMER] = minutes }

    suspend fun setCharacterVoices(enabled: Boolean) =
        store.edit { it[CHARACTER_VOICES] = enabled }

    /**
     * Whether to look a book's cover and blurb up online. On by default: it only
     * ever fills gaps, never overwrites, and a library of blank covers is the
     * first thing people ask about.
     */
    val onlineMetadata: Flow<Boolean> = store.data.map { it[ONLINE_METADATA] ?: true }

    /**
     * Which model answers questions. Blank means "whatever the deep scan uses",
     * which is the sane default — most people want one model, and anyone who
     * wants a bigger one for answers can say so.
     */
    val qaModelId: Flow<String> = store.data.map { it[QA_MODEL_ID] ?: "" }

    /**
     * Whether to offload model layers to the GPU.
     *
     * On by default now that Vulkan initialises on 1.1 drivers, but kept
     * switchable: Mali drivers on older Android builds are the flakiest part of
     * this path, and a user seeing garbage output or a hang needs a way back to
     * the CPU that does not involve reinstalling.
     */
    val gpuAcceleration: Flow<Boolean> = store.data.map { it[GPU_ACCELERATION] ?: true }

    suspend fun setGpuAcceleration(enabled: Boolean) =
        store.edit { it[GPU_ACCELERATION] = enabled }

    /**
     * Whether fixed-shape AI judgements (genre, "is this a character",
     * gender) are made System One style — one forward pass reading option
     * probabilities — instead of asking the full model to write an answer and
     * parsing it. On by default: faster, and it cannot produce unparsable
     * output. Off restores the old generation path.
     */
    val fastDecisions: Flow<Boolean> = store.data.map { it[FAST_DECISIONS] ?: true }

    suspend fun setFastDecisions(enabled: Boolean) =
        store.edit { it[FAST_DECISIONS] = enabled }

    /**
     * Whether coming back to a book after a few days opens a "Previously on…"
     * recap. On by default; the recap is also always one tap away from the
     * reader's companion.
     */
    val offerRecap: Flow<Boolean> = store.data.map { it[OFFER_RECAP] ?: true }

    suspend fun setOfferRecap(enabled: Boolean) = store.edit { it[OFFER_RECAP] = enabled }

    suspend fun setQaModelId(id: String) = store.edit { it[QA_MODEL_ID] = id }

    /**
     * The model that makes fast decisions (genre, character checks). Empty
     * means "same as the character model" — the small, fast one — since a
     * decision is one forward pass and rarely benefits from a bigger model.
     */
    val decisionModelId: Flow<String> = store.data.map { it[DECISION_MODEL_ID] ?: "" }

    suspend fun setDecisionModelId(id: String) = store.edit { it[DECISION_MODEL_ID] = id }

    /**
     * Whether the user has been through the AI part of first-run setup and
     * made a choice for every required option. Lets the welcome flow insist on
     * a decision once, without nagging on every launch.
     */
    val aiSetupDone: Flow<Boolean> = store.data.map { it[AI_SETUP_DONE] ?: false }

    suspend fun setAiSetupDone(done: Boolean) = store.edit { it[AI_SETUP_DONE] = done }

    /**
     * ONNX Runtime execution provider for speech synthesis: "cpu", "nnapi", or "auto".
     * Legacy "xnnpack" values are migrated to Auto: the bundled ORT contains
     * XNNPACK code, but sherpa's provider wrapper does not expose a branch that
     * attaches that execution provider. Auto selects a measured real backend.
     */
    val ttsProvider: Flow<String> = store.data.map {
        when (val stored = it[TTS_PROVIDER]) {
            PROVIDER_XNNPACK, null -> PROVIDER_AUTO
            else -> stored
        }
    }

    suspend fun setTtsProvider(provider: String) =
        store.edit { it[TTS_PROVIDER] = provider }

    /**
     * ONNX Runtime thread count for CPU synthesis, found once by
     * [com.skald.data.tts.TtsEngineProvider.probeThreads] and reused for every
     * engine after that — thread scheduling is a property of this CPU, not of
     * any one model. 0 ([SherpaTtsEngine.AUTO_THREADS]) means no probe has run
     * yet; the engine falls back to its own `cores - 2` heuristic.
     */
    val ttsThreadCount: Flow<Int> = store.data.map { it[TTS_THREAD_COUNT] ?: 0 }

    suspend fun setTtsThreadCount(count: Int) =
        store.edit { it[TTS_THREAD_COUNT] = count }

    /**
     * Which model wins when more than one is installed for a job: the one
     * measured fastest, the one picked for quality, or left to the user.
     *
     * One switch for every job rather than one each — a device with an
     * accelerator either has one worth chasing everywhere or nowhere, and a
     * user does not think about "prioritise search" and "prioritise
     * characters" as different questions.
     *
     * Manual by default: auto-selection overrides an explicit choice the user
     * may have made for a reason a benchmark cannot see, and should only start
     * doing that once asked.
     */
    val modelPriority: Flow<String> = store.data.map { it[MODEL_PRIORITY] ?: PRIORITY_MANUAL }

    suspend fun setModelPriority(priority: String) =
        store.edit { it[MODEL_PRIORITY] = priority }

    /** Which embedder semantic search uses. */
    val embeddingModelId: Flow<String> = store.data.map {
        it[EMBEDDING_MODEL_ID] ?: com.skald.data.embeddings.EmbeddingModel.DEFAULT.id
    }

    suspend fun setEmbeddingModelId(id: String) =
        store.edit { it[EMBEDDING_MODEL_ID] = id }

    suspend fun setOnlineMetadata(enabled: Boolean) =
        store.edit { it[ONLINE_METADATA] = enabled }

    suspend fun setDeepCharacterScan(enabled: Boolean) =
        store.edit { it[DEEP_SCAN] = enabled }

    suspend fun setToneNarration(enabled: Boolean) = store.edit { it[TONE_NARRATION] = enabled }
    suspend fun setToneAnalysisScope(scope: com.skald.domain.tts.narration.ToneAnalysisScope) =
        store.edit { it[TONE_ANALYSIS_SCOPE] = scope.name }
    suspend fun setToneBufferChapters(count: Int) =
        store.edit { it[TONE_BUFFER_CHAPTERS] = count.coerceIn(0, 24) }

    suspend fun setDeepScanModelId(id: String) =
        store.edit { it[DEEP_SCAN_MODEL_ID] = id }

    val vulkanIsolateFailed: Flow<Boolean> = store.data.map { it[VULKAN_ISOLATE_FAILED] ?: false }

    suspend fun setVulkanIsolateFailed(failed: Boolean) =
        store.edit { it[VULKAN_ISOLATE_FAILED] = failed }

    /**
     * Whether model downloads (voice engines, deep-scan/QA models, the search
     * embedder) should refuse to start on a metered connection. Off by default
     * — the app already never downloads without an explicit tap, so the risk
     * this guards against is only someone tapping download while on mobile
     * data without meaning to burn 100+ MB of it.
     */
    val wifiOnlyDownloads: Flow<Boolean> = store.data.map { it[WIFI_ONLY_DOWNLOADS] ?: false }

    suspend fun setWifiOnlyDownloads(enabled: Boolean) =
        store.edit { it[WIFI_ONLY_DOWNLOADS] = enabled }

    /**
     * How many seconds to skip when using rewind/fast-forward controls during
     * audiobook playback. Default is 10 seconds.
     */
    val skipIntervalSeconds: Flow<Int> = store.data.map { it[SKIP_INTERVAL_SECONDS] ?: 10 }

    suspend fun setSkipIntervalSeconds(seconds: Int) =
        store.edit { it[SKIP_INTERVAL_SECONDS] = seconds }

    val systemRtf: Flow<Float> = store.data.map { it[TTS_RTF_SYSTEM] ?: 0f }
    val vendorRtf: Flow<Float> = store.data.map { it[TTS_RTF_VENDOR] ?: 0f }

    suspend fun setSystemRtf(rtf: Float) = store.edit { it[TTS_RTF_SYSTEM] = rtf }
    suspend fun setVendorRtf(rtf: Float) = store.edit { it[TTS_RTF_VENDOR] = rtf }

    companion object {
        val ENGINE = stringPreferencesKey("engine")
        val VOICE = intPreferencesKey("voice")
        val SPEED = floatPreferencesKey("speed")
        val PITCH = floatPreferencesKey("pitch")
        val WIFI_ONLY_DOWNLOADS = booleanPreferencesKey("wifi_only_downloads")
        val SLEEP_TIMER = intPreferencesKey("sleep_timer")
        val CHARACTER_VOICES = booleanPreferencesKey("character_voices")
        val DEEP_SCAN = booleanPreferencesKey("deep_character_scan")
        val TONE_NARRATION = booleanPreferencesKey("tone_narration")
        val TONE_ANALYSIS_SCOPE = stringPreferencesKey("tone_analysis_scope")
        val TONE_BUFFER_CHAPTERS = intPreferencesKey("tone_buffer_chapters")
        val ONLINE_METADATA = booleanPreferencesKey("online_metadata")
        val EMBEDDING_MODEL_ID = stringPreferencesKey("embedding_model_id")
        val QA_MODEL_ID = stringPreferencesKey("qa_model_id")
        val DECISION_MODEL_ID = stringPreferencesKey("decision_model_id")
        val AI_SETUP_DONE = booleanPreferencesKey("ai_setup_done")
        val GPU_ACCELERATION = booleanPreferencesKey("gpu_acceleration")
        val FAST_DECISIONS = booleanPreferencesKey("fast_decisions")
        val OFFER_RECAP = booleanPreferencesKey("offer_recap")
        val TTS_PROVIDER = stringPreferencesKey("tts_provider")
        val TTS_THREAD_COUNT = intPreferencesKey("tts_thread_count")
        val MODEL_PRIORITY = stringPreferencesKey("model_priority")

        const val PRIORITY_MANUAL = "manual"
        const val PRIORITY_SPEED = "speed"
        const val PRIORITY_QUALITY = "quality"

        /** [TTS_PROVIDER] value meaning "whichever the last hardware test measured faster". */
        const val PROVIDER_AUTO = "auto"
        const val PROVIDER_CPU = "cpu"
        const val PROVIDER_XNNPACK = "xnnpack"
        const val PROVIDER_NNAPI = "nnapi"
        val DEEP_SCAN_MODEL_ID = stringPreferencesKey("deep_scan_model_id")
        val VULKAN_ISOLATE_FAILED = booleanPreferencesKey("vulkan_isolate_failed")
        val SKIP_INTERVAL_SECONDS = intPreferencesKey("skip_interval_seconds")
        val TTS_RTF_SYSTEM = floatPreferencesKey("tts_rtf_system")
        val TTS_RTF_VENDOR = floatPreferencesKey("tts_rtf_vendor")
    }
}
