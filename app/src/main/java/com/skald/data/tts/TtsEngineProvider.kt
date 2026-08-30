/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import com.skald.domain.tts.TtsEngine
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsModel
import com.skald.domain.tts.TtsRequest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The single place that knows which engines exist.
 *
 * Settings shows [available] and stores a [TtsEngineId]; the player asks for
 * [engine] and never learns which backend it got. Adding Piper or Matcha later
 * means writing one [TtsEngine] subclass and adding one line to the map in
 * `TtsModule` — nothing else in the app changes.
 */
@Singleton
class TtsEngineProvider @Inject constructor(
    private val engines: Map<TtsEngineId, @JvmSuppressWildcards TtsEngine>,
    private val installer: TtsModelInstaller,
    private val preferences: TtsPreferences,
    private val reports: com.skald.data.compute.ComputeReports
) {

    /** Every engine Skald ships, for the settings picker. */
    val available: List<TtsModel>
        get() = TtsEngineId.entries.mapNotNull { id -> engines[id]?.model }

    fun engine(id: TtsEngineId): TtsEngine =
        engines[id] ?: error("No TTS engine registered for $id")

    fun isInstalled(id: TtsEngineId): Boolean {
        val model = engine(id).model
        // VENDOR has no downloadable weights, but unlike SYSTEM it is not
        // guaranteed to exist. Treating every built-in model as installed made
        // fallback select a nonexistent OEM engine before a downloaded neural
        // voice, then stop without trying the actually usable choices.
        if (id == TtsEngineId.VENDOR) {
            return (engine(id) as? VendorTtsEngine)?.isAvailable() == true
        }
        return model.isBuiltIn || installer.isInstalled(model)
    }

    /**
     * The best stand-in when [excluding] cannot be loaded — a downloaded
     * neural voice first, the OS voice only as a last resort.
     *
     * Order matters, and a plain `entries.firstOrNull { isInstalled(it) }`
     * gets it wrong: [TtsEngineId.SYSTEM] is declared first and is always
     * "installed" (it is built in), so that scan hands back the robotic OS
     * voice even when the reader has a neural engine sitting on disk. Since
     * the default engine became MATCHA — which ships undownloaded — that
     * scan would have made SYSTEM the de-facto voice for anyone who
     * downloaded a different engine and never opened the voice picker.
     *
     * Null means nothing else is usable and the caller should surface the
     * original failure rather than silently substituting.
     */
    fun bestInstalledAlternative(excluding: TtsEngineId): TtsEngineId? =
        TtsEngineId.entries.firstOrNull {
            it != excluding &&
                it != TtsEngineId.SYSTEM &&
                it != TtsEngineId.VENDOR &&
                isInstalled(it)
        } ?: TtsEngineId.VENDOR.takeIf { it != excluding && isInstalled(it) }
            ?: TtsEngineId.SYSTEM.takeIf { it != excluding && isInstalled(it) }

    /**
     * Returns the effective real-time factor for [id]: measured value from
     * [probeSystemEngines] if available, otherwise the model's built-in estimate.
     */
    suspend fun effectiveRealTimeFactor(id: TtsEngineId): Float {
        val measured = when (id) {
            TtsEngineId.SYSTEM -> preferences.systemRtf.first()
            TtsEngineId.VENDOR -> preferences.vendorRtf.first()
            else -> 0f
        }
        return if (measured > 0f) measured else engine(id).model.realTimeFactor
    }

    /**
     * Which engine is currently loaded, so switching to a different one can
     * release it first. Every [TtsEngine] is a `@Singleton` (see `TtsModule`),
     * so an engine left loaded after a switch stays resident indefinitely —
     * this is what keeps voice comparison in the picker from piling up two or
     * three ONNX sessions at once.
     */
    @Volatile
    private var loadedId: TtsEngineId? = null

    /** Serializes cross-engine release/load transitions and provider reloads. */
    private val loadMutex = Mutex()

    /** Prevents two hardware-test taps from racing the same native sessions. */
    private val probeMutex = Mutex()

    /**
     * Returns a loaded, ready-to-use engine, or a failure if its model has not
     * been downloaded yet — the caller is expected to send the user to the
     * download prompt rather than silently pulling 150 MB over mobile data.
     */
    suspend fun loaded(id: TtsEngineId): Result<TtsEngine> = loadMutex.withLock {
        loadedUnlocked(id)
    }

    private suspend fun loadedUnlocked(id: TtsEngineId): Result<TtsEngine> {
        val engine = engine(id)
        // The execution provider is fixed when the ONNX session is created, so
        // it has to be set before load rather than after. Same for thread
        // count — see probeThreads for where this value comes from.
        (engine as? SherpaTtsEngine)?.provider = resolveProvider(engine)
        (engine as? SherpaTtsEngine)?.threadCount = preferences.ttsThreadCount.first()
        if (engine.model.isBuiltIn) {
            // No files to point at; the engine sources everything from the OS.
            releasePrevious(id)
            return engine.load(installer.modelDir(engine.model)).map { engine }
                .onSuccess { loadedId = id }
        }
        if (!installer.isInstalled(engine.model)) {
            return Result.failure(TtsModelNotInstalled(engine.model))
        }
        releasePrevious(id)
        return engine.load(installer.modelDir(engine.model)).map { engine }
            .onSuccess { loadedId = id }
    }

    /**
     * Recreates the currently loaded session with the latest provider/thread
     * preferences. The singleton engine object stays the same, so an existing
     * NarrationPlayer safely uses the new native session on its next sentence.
     */
    suspend fun reloadLoaded(): Result<Unit> = loadMutex.withLock {
        val id = loadedId ?: return@withLock Result.success(Unit)
        val current = engine(id)
        current.release()
        loadedId = null
        loadedUnlocked(id).map { Unit }
    }

    /**
     * Frees the previously active engine before switching to [id], mirroring
     * the release-before-switch discipline `EmbeddingEngineProvider.selectModel`
     * already uses — otherwise the outgoing engine's ONNX session (and its
     * couple hundred MB of weights) simply stays resident alongside the new one.
     */
    private suspend fun releasePrevious(id: TtsEngineId) {
        val previous = loadedId
        if (previous != null && previous != id) {
            engines[previous]?.release()
        }
    }

    /**
     * Times every installed voice, not only the one currently selected.
     *
     * A hardware test that only measured the active voice left every other
     * installed model on "Not tested" no matter how many times it was run —
     * indistinguishable from a feature that does not work. Auto-selection
     * (see [com.skald.ui.settings.ai.AiSettingsModel.applyModelPriority]) also
     * needs a number for every candidate, not just the incumbent, or "Speed"
     * can never recommend switching away from whatever is already chosen.
     */
    suspend fun probeAllInstalled() = probeMutex.withLock {
        // Probes repeatedly release sessions to change providers. Remember the
        // user's loaded voice and rebuild it afterwards; otherwise opening the
        // hardware report during narration leaves the player holding an engine
        // whose native session has been freed.
        val restoreId = loadedId
        try {
            TtsEngineId.entries.filter { isInstalled(it) }.forEach { id ->
                runCatching { probeSpeech(id) }
            }
            runCatching { probeThreads() }
            runCatching { probeSystemEngines() }
        } finally {
            if (restoreId != null) {
                runCatching { loaded(restoreId).getOrThrow() }
                    .onFailure {
                        android.util.Log.e(
                            "SkaldTts",
                            "Could not restore $restoreId after hardware probe",
                            it
                        )
                    }
            }
        }
    }

    /**
     * Measures the real-time factor for SYSTEM and VENDOR engines by synthesizing
     * a test sentence and comparing wall-clock time to audio duration.
     * Results are stored in preferences and used for conversion time estimates.
     */
    private suspend fun probeSystemEngines() {
        listOf(TtsEngineId.SYSTEM, TtsEngineId.VENDOR).forEach { id ->
            if (!isInstalled(id)) return@forEach
            val engine = engine(id)
            val model = engine.model
            val loadResult = engine.load(installer.modelDir(model))
            if (loadResult.isFailure) return@forEach

            try {
                // Warm-up
                engine.synthesize(
                    TtsRequest(text = "Test.", voiceId = 0)
                ) { true }.getOrThrow()

                // Measure 3 sentences and average
                val testSentences = listOf(
                    "This is a test sentence for benchmarking.",
                    "Another sentence to measure synthesis speed.",
                    "Final test to compute real-time factor."
                )
                var totalMs = 0L
                var totalAudioMs = 0L
                for (sentence in testSentences) {
                    val start = System.nanoTime()
                    var audioSamples = 0
                    engine.synthesize(
                        TtsRequest(text = sentence, voiceId = 0)
                    ) { samples ->
                        audioSamples = samples.size
                        true
                    }.getOrThrow()
                    val elapsedMs = (System.nanoTime() - start) / 1_000_000
                    totalMs += elapsedMs
                    // Estimate audio duration from sample count and sample rate
                    totalAudioMs += (audioSamples * 1000L / engine.sampleRate)
                }
                if (totalAudioMs > 0) {
                    val measuredRtf = (totalMs.toFloat() / totalAudioMs.toFloat())
                        .coerceIn(0.1f, 20f) // Sanity bounds
                    when (id) {
                        TtsEngineId.SYSTEM -> preferences.setSystemRtf(measuredRtf)
                        TtsEngineId.VENDOR -> preferences.setVendorRtf(measuredRtf)
                        else -> {}
                    }
                    android.util.Log.i("SkaldTts", "Measured RTF for $id: ${"%.2f".format(measuredRtf)}x")
                }
            } catch (e: Exception) {
                android.util.Log.w("SkaldTts", "Failed to probe $id", e)
            } finally {
                engine.release()
            }
        }
    }

    /**
     * Finds the fastest ONNX Runtime thread count for CPU synthesis on this
     * device, once, and caches it for every engine to reuse.
     *
     * Thread scheduling — synchronisation overhead, big.LITTLE placement,
     * memory bandwidth — is a property of this CPU, not of any one model, so
     * probing with the cheapest installed voice is enough to answer it; there
     * is no need to re-run this per engine, and no need to download anything
     * just to measure it. A no-op until at least one neural voice is on disk.
     *
     * Mobile inference typically peaks at 2-4 threads; more threads can add
     * synchronisation overhead without useful compute.
     */
    private suspend fun probeThreads() {
        val cheapest = TtsEngineId.entries
            .filter { isInstalled(it) && it != TtsEngineId.SYSTEM }
            .mapNotNull { id -> (engine(id) as? SherpaTtsEngine)?.let { id to it } }
            .minByOrNull { (_, engine) -> engine.model.installedBytes }
            ?: return
        val (_, engine) = cheapest

        val cores = Runtime.getRuntime().availableProcessors()
        // Mobile inference typically peaks at 2-4 threads; higher counts add overhead.
        val candidates = listOf(1, 2, 3, 4, cores).filter { it in 1..cores }.distinct()

        var best = SherpaTtsEngine.AUTO_THREADS
        var bestMs = Double.MAX_VALUE
        try {
            engine.provider = SherpaTtsEngine.PROVIDER_CPU
            for (threads in candidates) {
                val ms = runCatching {
                    engine.release()
                    engine.threadCount = threads
                    engine.load(installer.modelDir(engine.model)).getOrThrow()
                    // Discarded: the first call after a load pays for lazy
                    // graph initialisation, which is not what playback costs.
                    synthesizeOnce(engine)
                    synthesizeOnce(engine)
                }.getOrNull() ?: continue
                if (ms < bestMs) {
                    bestMs = ms
                    best = threads
                }
            }
        } finally {
            runCatching {
                engine.release()
                engine.threadCount = SherpaTtsEngine.AUTO_THREADS
            }
        }
        if (best != SherpaTtsEngine.AUTO_THREADS) preferences.setTtsThreadCount(best)
    }

    /**
     * Times one sentence on CPU and NNAPI (if available), and reports which won.
     *
     * Speech is the job with the best claim on an accelerator and the only one
     * that had never been measured. A sentence encoder is mostly the ops vendor
     * drivers are worst at, but a vocoder is convolutions, which is what they are
     * built for — so "the accelerator is useless here" was never a safe thing to
     * conclude from the embedding results alone.
     *
     * NNAPI can partition unsupported ops
     * back to CPU without exposing that split, so it wins only by a repeatable,
     * meaningful measured speedup over the CPU baseline.
     *
     * The execution provider is fixed when the ONNX session is created, so each
     * side needs its own load. That is why this runs only when the user asks for
     * it and not at startup, and why the engine is put back on the user's own
     * setting before returning: a hardware test that quietly changes the voice
     * pipeline is not a test.
     */
    private suspend fun probeSpeech(id: TtsEngineId) {
        val engine = engine(id) as? SherpaTtsEngine ?: return
        if (!isInstalled(id)) return
        val chosen = runCatching { preferences.ttsProvider.first() }
            .getOrDefault(SherpaTtsEngine.PROVIDER_CPU)
        val timings = mutableMapOf<com.skald.data.compute.Backend, Result<Double>>()
        val notes = mutableMapOf<com.skald.data.compute.Backend, String>()

        try {
            timings[com.skald.data.compute.Backend.CPU] =
                timeProvider(engine, SherpaTtsEngine.PROVIDER_CPU)

            // sherpa can accept an NNAPI request and still partition unsupported
            // operators back to CPU. There is no public API exposing that split,
            // so the timing — including the meaningful-speedup margin in
            // ComputeReports — is the authority, not the requested provider name.
            val nnapi = timeProvider(engine, SherpaTtsEngine.PROVIDER_NNAPI)
            if (nnapi.isSuccess) {
                timings[com.skald.data.compute.Backend.NNAPI] = nnapi
                notes[com.skald.data.compute.Backend.NNAPI] =
                    "NNAPI requested; selected only when measured faster than CPU"
            } else {
                notes[com.skald.data.compute.Backend.NNAPI] =
                    "NNAPI session failed"
            }
        } finally {
            runCatching {
                engine.release()
                engine.provider = chosen
            }
        }

        reports.publish(
            com.skald.data.compute.ComputeReports.from(
                job = com.skald.data.compute.ComputeJob.SPEECH,
                engineId = engine.model.displayName,
                runtime = "ONNX Runtime",
                timings = timings,
                unavailable = buildMap {
                    put(
                        com.skald.data.compute.Backend.GPU,
                        "sherpa-onnx ships no GPU execution provider for Android"
                    )
                    if (com.skald.data.compute.Backend.NNAPI !in timings) {
                        put(
                            com.skald.data.compute.Backend.NNAPI,
                            notes.remove(com.skald.data.compute.Backend.NNAPI)
                                ?: "NNAPI session rejected or fell back to CPU"
                        )
                    }
                },
                notes = notes
            )
        )
    }

    /** One warm-up plus a median of timed sentences for [provider]. */
    private suspend fun timeProvider(
        engine: SherpaTtsEngine,
        provider: String
    ): Result<Double> = runCatching {
        engine.release()
        engine.provider = provider
        engine.load(installer.modelDir(engine.model)).getOrThrow()
        // Discarded: the first utterance after a load pays for lazy graph
        // initialisation, which is not what playback costs.
        synthesizeOnce(engine)
        List(PROVIDER_TIMED_RUNS) { synthesizeOnce(engine) }.sorted()[PROVIDER_TIMED_RUNS / 2]
    }

    /** Milliseconds of wall clock spent synthesising one fixed sentence. */
    private suspend fun synthesizeOnce(engine: SherpaTtsEngine): Double {
        val startedAt = System.nanoTime()
        engine.synthesize(
            com.skald.domain.tts.TtsRequest(text = PROBE_SENTENCE, voiceId = 0)
        ) { true }.getOrThrow()
        return (System.nanoTime() - startedAt) / 1e6
    }

    /**
     * Turns the stored provider preference into a real one.
     *
     * [TtsPreferences.PROVIDER_AUTO] is not itself a valid ONNX Runtime
     * provider — it means "whatever the last hardware test measured faster for
     * this voice". Reads the SPEECH report [probeSpeech] already publishes
     * rather than running a fresh race on every load, which would turn opening
     * the player into another benchmark.
     */
    private suspend fun resolveProvider(engine: TtsEngine): String {
        val stored = runCatching { preferences.ttsProvider.first() }
            .getOrDefault(SherpaTtsEngine.PROVIDER_CPU)
        if (stored != TtsPreferences.PROVIDER_AUTO) {
            // DataStore survives upgrades and can be externally restored. Never
            // pass an old/corrupt string into native provider selection.
            return stored.takeIf {
                it == SherpaTtsEngine.PROVIDER_CPU ||
                    it == SherpaTtsEngine.PROVIDER_NNAPI
            } ?: SherpaTtsEngine.PROVIDER_CPU
        }
        val report = reports.reports.value[engine.model.displayName]
        return if (report?.chosen == com.skald.data.compute.Backend.NNAPI) {
            SherpaTtsEngine.PROVIDER_NNAPI
        } else {
            // No report, or CPU won it: CPU is always correct to fall back to,
            // since every engine here already outruns real-time playback on it.
            SherpaTtsEngine.PROVIDER_CPU
        }
    }

    private companion object {
        /** One ordinary sentence of narration — the work this engine actually does. */
        const val PROBE_SENTENCE =
            "The lamplighter walked the length of the street, and every window " +
                "he passed held a face he had known for thirty years."
        const val PROVIDER_TIMED_RUNS = 3
    }
}

class TtsModelNotInstalled(val model: TtsModel) :
    IllegalStateException("Voice model '${model.displayName}' is not installed")
