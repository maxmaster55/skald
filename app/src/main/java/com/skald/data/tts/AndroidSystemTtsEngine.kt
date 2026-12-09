/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import android.app.Application
import android.media.AudioAttributes
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.skald.domain.tts.TtsEngine
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsModel
import com.skald.domain.tts.TtsRequest
import com.skald.domain.tts.TtsVoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The device's own text-to-speech engine — the zero-download tier.
 *
 * Unlike the neural engines this is not sherpa/ONNX at all; it wraps Android's
 * [TextToSpeech]. It exists because it needs no model download and works the
 * instant the app is installed, so someone can hear their book before deciding
 * whether a 23 MB voice is worth fetching. Quality is whatever engine the user
 * has installed (usually Google's), which is decent but not neural-flagship.
 *
 * To feed Skald's single PCM playback pipeline it renders each sentence to a
 * WAV with [TextToSpeech.synthesizeToFile] and reads the samples back, rather
 * than letting the system play audio through its own path. That keeps speed,
 * the sleep timer and sentence highlighting working identically for every
 * engine, at the cost of a whole-sentence render before playback — acceptable
 * for the fallback tier.
 */
@Singleton
class AndroidSystemTtsEngine @Inject constructor(
    private val application: Application
) : TtsEngine() {

    // One utterance at a time: the progress listener is engine-global, a null
    // utteranceId is accepted as a match, and cancel calls the global stop().
    // All three are only safe when no other request is in flight.
    private val synthesisMutex = Mutex()

    override val model = SYSTEM_TTS

    // Written on the TextToSpeech init callback (main thread) and on
    // release (main thread), but read from synthesize() on Dispatchers.IO —
    // without @Volatile the IO thread can observe a stale null/empty value
    // (a JMM visibility race), which is what made the device-voice tier
    // intermittently fail to play or throw "System TTS is not loaded".
    @Volatile
    private var tts: TextToSpeech? = null
    @Volatile
    private var availableVoices: List<Voice> = emptyList()

    // System engines vary their output rate, so it is probed once at load from
    // a real synthesis rather than assumed.
    @Volatile
    private var probedSampleRate: Int = DEFAULT_SAMPLE_RATE

    // The voice the engine selected for itself, captured before we ever
    // override it. Restored when a sentence asks for the narrator again —
    // engine.voice is sticky, so without this one line of dialogue would
    // leave every later narration line in that character's voice.
    @Volatile
    private var defaultVoice: Voice? = null

    // True only while an explicit character voice is applied; the restore in
    // synthesize() then hands back [defaultVoice] once and stops touching the
    // engine (some OEM engines hang when handed an explicit Voice).
    @Volatile
    private var voiceOverrideActive: Boolean = false

    /**
     * Sentences in a row that produced no audio. OEM engines (HiAI in
     * particular) can report success for every utterance while writing empty
     * or unparsable files, which surfaced as a whole book "read" in silence.
     */
    private val silentRun = java.util.concurrent.atomic.AtomicInteger(0)

    /** Engine package, so the error names the thing the user has to change. */
    private val engineLabel: String
        get() = runCatching { tts?.defaultEngine }.getOrNull() ?: "system TTS"

    private val cacheDir: File
        get() = File(application.cacheDir, "tts-system").apply { mkdirs() }

    override val sampleRate: Int get() = probedSampleRate

    override fun voices(): List<TtsVoice> = availableVoices.mapIndexed { index, voice ->
        TtsVoice(
            id = index,
            displayName = voice.name
                .removePrefix(voice.locale.toLanguageTag() + "-")
                .replace('-', ' ')
                .replaceFirstChar { it.uppercase() },
            language = voice.locale.toLanguageTag()
        )
    }

    override suspend fun onLoad(modelDir: File): Result<Unit> = runCatching {
        val engine = awaitInit()

        // awaitInit() resumes on whatever thread TextToSpeech's init callback
        // ran on (the main thread), so hop back to IO before doing the file
        // I/O below (probing the sample rate renders and reads a WAV) — this
        // used to run on the main thread and could jank/ANR the first load.
        withContext(Dispatchers.IO) {
            // Prefer real Voice objects (each is a distinct speaker); fall back to
            // languages on engines that expose no voices. Sorted for a stable index,
            // since our voice ids are positions in this list.
            availableVoices = runCatching {
                engine.voices
                    ?.filterNot { it.isNetworkConnectionRequired || it.features.orEmpty()
                        .contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
                    ?.sortedBy { it.name }
                    .orEmpty()
            }.getOrDefault(emptyList())

            // Match the attributes NarrationPlayer's AudioTrack plays back
            // with, so engines that inspect their own routing see the same
            // kind of stream the rendered output does.
            runCatching {
                engine.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
            }

            defaultVoice = runCatching { engine.voice }.getOrNull()
            voiceOverrideActive = false

            // A device with no speech data at all would otherwise fail every
            // sentence one by one mid-book with opaque engine errors; fail the
            // load instead, so the message reaches the same narration error
            // state the neural engines use. An engine that exposes voices but
            // no default language can still speak, so only warn there.
            val hasDefaultLanguage = runCatching { engine.language != null }.getOrDefault(false)
            if (!hasDefaultLanguage && availableVoices.isEmpty()) {
                error(
                    "No system text-to-speech voice data installed — install a " +
                        "voice in the device's text-to-speech settings"
                )
            }
            if (runCatching {
                    engine.isLanguageAvailable(Locale.getDefault())
                }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED) < TextToSpeech.LANG_AVAILABLE
            ) {
                Log.w(
                    TAG,
                    "System TTS cannot speak ${Locale.getDefault()}; nearest voice will be used"
                )
            }

            probedSampleRate = probeSampleRate(engine)
                ?: throw SystemTtsProducesNoAudio(
                    runCatching { engine.defaultEngine }.getOrNull() ?: "system TTS"
                )
        }
    }.onFailure {
        // A failed load must not leave the connection open: TtsEngine.release()
        // skips onRelease() when load never succeeded, so a leaked engine here
        // would stay resident for the life of the process.
        teardownConnection()
    }

    override suspend fun synthesize(
        request: TtsRequest,
        onAudio: (samples: FloatArray) -> Boolean
    ): Result<Unit> = synthesisMutex.withLock { withContext(Dispatchers.IO) {
        runCatching {
            val engine = tts ?: error("System TTS is not loaded")
            if (request.text.isBlank()) return@runCatching

            // Some system engines (seen on Huawei HiAI) hang when handed an
            // explicit Voice, so only override for a non-default selection and
            // never let it break synthesis. engine.voice is sticky, so once a
            // character voice has been applied the narrator (voiceId <= 0)
            // gets the engine's own default back — otherwise every later
            // narration line stays in the last character's voice.
            if (request.voiceId > 0) {
                runCatching {
                    availableVoices.getOrNull(request.voiceId)?.let {
                        if (engine.setVoice(it) == TextToSpeech.SUCCESS) {
                            voiceOverrideActive = true
                        }
                    }
                }
            } else {
                // Narrator line: never trust stickiness. Voice previews,
                // alternate-API retries or a mid-override teardown can leave
                // any voice applied; re-pin the captured default whenever it
                // differs so narration stays ONE voice even with character
                // voices disabled (the diff-check keeps HiAI hangs away).
                voiceOverrideActive = false
                runCatching {
                    val want = defaultVoice ?: return@runCatching
                    if (runCatching { engine.voice }.getOrNull() != want) {
                        engine.voice = want
                    }
                }
            }
            // Android's rate is a multiplier where 1.0 is normal, matching ours.
            engine.setSpeechRate(request.speed)
            // Same for pitch — this is the one engine of the three that can
            // actually shift it; see TtsRequest.pitch.
            engine.setPitch(request.pitch)

            val wav = File(cacheDir, "${UUID.randomUUID()}.wav")
            try {
                // A system engine that never reports completion must not hang
                // the whole book; bound each sentence generously.
                withTimeout(SYNTH_TIMEOUT_MS) { renderToFile(engine, request.text, wav) }
                var (samples, fileRate) = try {
                    readWavMono16(wav)
                } catch (badHeader: Exception) {
                    // Some OEM engines (HiAI among them) write the payload but
                    // botch or omit the RIFF header. Retry once through the
                    // OTHER synthesis API before salvaging raw PCM — engines
                    // that mangle one path often produce a clean WAV via the
                    // other. If both fail, salvage treats the file as bare
                    // mono 16-bit PCM at the probed rate rather than dropping
                    // the sentence.
                    Log.e(TAG, "WAV parse failed (${badHeader.message}); retrying other synthesis API", badHeader)
                    wav.delete()
                    withTimeout(SYNTH_TIMEOUT_MS) {
                        renderToFile(engine, request.text, wav, forceFileApi = true)
                    }
                    try {
                        readWavMono16(wav)
                    } catch (stillBad: Exception) {
                        Log.e(TAG, "Retry also failed (${stillBad.message}); salvaging raw PCM")
                        val bytes = wav.readBytes()
                        logFileHead(wav)
                        // An unsalvageable sentence yields NO audio rather than
                        // an exception. The player deliberately never advances
                        // past a *failed* sentence, so throwing here would end
                        // the whole audiobook on one bad line — the opposite of
                        // skipping it, which is what this salvage path is for.
                        if (bytes.size < 2 || bytes.size % 2 != 0) {
                            Log.e(TAG, "Unusable TTS output: ${bytes.size} bytes; skipping sentence")
                            FloatArray(0) to probedSampleRate
                        } else {
                            val out = FloatArray(bytes.size / 2)
                            var i = 0
                            var p = 0
                            while (i < out.size) {
                                out[i] = ((bytes[p].toInt() and 0xFF) or
                                    ((bytes[p + 1].toInt()) shl 8)).toShort() / 32768f
                                i++
                                p += 2
                            }
                            // All-zero payloads are HiAI's way of failing a
                            // sentence while still writing bytes. Dead air is
                            // not worth playing, so skip it.
                            if (out.all { it == 0f }) {
                                Log.e(TAG, "System TTS wrote silence; skipping sentence")
                                FloatArray(0) to probedSampleRate
                            } else {
                                out to probedSampleRate
                            }
                        }
                    }
                }
                // The playback track is built once at [probedSampleRate]; when a
                // sentence's real rate differs (probe failed on this OEM engine,
                // or per-utterance rates vary), resample here so pitch, speed and
                // every position calculation stay honest.
                if (fileRate != probedSampleRate && samples.isNotEmpty()) {
                    Log.d(TAG, "resampling $fileRate -> $probedSampleRate")
                    samples = resampleLinear(samples, fileRate, probedSampleRate)
                }
                Log.d(TAG, "synthesize ready bytes=${wav.length()} samples=${samples.size}")
                if (samples.isEmpty()) {
                    // One dud sentence is skipped in silence. A run of them
                    // means this device's engine is not producing audio at
                    // all, and silently reading nothing is worse than saying
                    // so — otherwise the listener watches a progress bar
                    // advance through a book they cannot hear.
                    if (silentRun.incrementAndGet() >= MAX_SILENT_RUN) {
                        throw IllegalStateException(
                            "The system voice ($engineLabel) produced no audio for " +
                                "$MAX_SILENT_RUN sentences in a row. Pick another " +
                                "narration voice in AI & Voice settings."
                        )
                    }
                } else {
                    silentRun.set(0)
                }
                onAudio(samples)
                Unit
            } finally {
                wav.delete()
            }
        }.onFailure { error ->
            Log.e(TAG, "synthesize failed", error)
        }
    } }

    override suspend fun onRelease() = teardownConnection()

    /** Tear the system connection down; safe to call when already released. */
    private suspend fun teardownConnection() = withContext(Dispatchers.Main) {
        // Stop first, so shutdown is not racing an utterance still rendering.
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        availableVoices = emptyList()
        defaultVoice = null
        voiceOverrideActive = false
        probedSampleRate = DEFAULT_SAMPLE_RATE
    }

    /**
     * Bring up [TextToSpeech], which reports readiness on a callback.
     *
     * A broken OEM engine can simply never deliver the callback (and a fresh
     * AOSP build may have no engine at all), which would hang [onLoad] for
     * ever and leave the player stuck preparing — so bound the wait and tear
     * the connection down when it expires.
     */
    private suspend fun awaitInit(): TextToSpeech {
        var engine: TextToSpeech? = null
        try {
            return withTimeout(INIT_TIMEOUT_MS) {
                suspendCancellableCoroutine { cont ->
                    engine = TextToSpeech(application) { status ->
                        val created = engine
                        if (status == TextToSpeech.SUCCESS && created != null) {
                            tts = created
                            cont.resume(created)
                        } else {
                            // A failed bind still opened a service connection.
                            runCatching { created?.shutdown() }
                            cont.resumeWithException(
                                IllegalStateException("System TTS unavailable (status $status)")
                            )
                        }
                    }
                    cont.invokeOnCancellation { runCatching { engine?.shutdown() } }
                }
            }
        } catch (timedOut: TimeoutCancellationException) {
            runCatching { engine?.shutdown() }
            throw IllegalStateException(
                "System TTS did not initialise within ${INIT_TIMEOUT_MS / 1000} s"
            )
        }
    }

    /**
     * Render [text] to [file], suspending until the utterance completes.
     *
     * The file descriptor is opened here, in Skald's own process, and handed to
     * the TTS engine — rather than passing a [File] path for the engine (a
     * separate, differently-privileged process) to open itself. On some devices
     * (Huawei's HiAI engine among them) letting the engine open an app-private
     * path fails mid-write with ClosedChannelException; owning the descriptor
     * sidesteps that entirely.
     */
    private suspend fun renderToFile(
        engine: TextToSpeech,
        text: String,
        file: File,
        forceFileApi: Boolean = false
    ) = suspendCancellableCoroutine { cont ->
            val id = UUID.randomUUID().toString()
            Log.d(TAG, "synthesizeToFile start id=$id chars=${text.length}")
            var pfd: ParcelFileDescriptor? = null

            // Completion must be delivered exactly once. The engine's
            // callbacks arrive on its own thread while the File-API settle
            // poll below runs on ours; both raced isActive and could resume
            // the continuation twice ("Already resumed, but proposed with
            // update kotlin.Unit"), killing the whole narration session.
            val delivered = java.util.concurrent.atomic.AtomicBoolean(false)

            fun finish(block: () -> Unit) {
                runCatching { pfd?.close() }
                if (delivered.compareAndSet(false, true)) block()
            }

            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    Log.d(TAG, "onStart expected=$id actual=$utteranceId")
                }
                override fun onDone(utteranceId: String?) {
                    Log.d(TAG, "onDone expected=$id actual=$utteranceId bytes=${file.length()}")
                    if ((utteranceId == id || utteranceId == null) && cont.isActive) {
                        finish {
                            // An empty file is NOT a fatal error: resume
                            // normally and let the salvage path downstream
                            // turn it into a skipped sentence. Throwing here
                            // ended the whole book — the "reading aloud
                            // stopped unexpectedly" the user sees — on one
                            // bad utterance from a flaky OEM engine.
                            if (!waitForFileToSettle(file)) {
                                Log.e(TAG, "onDone with no WAV; skipping sentence")
                            }
                            cont.resume(Unit)
                        }
                    }
                }

                @Deprecated("Deprecated in Java", ReplaceWith(""))
                override fun onError(utteranceId: String?) {
                    Log.e(TAG, "onError expected=$id actual=$utteranceId")
                    if (cont.isActive) finish {
                        cont.resumeWithException(IllegalStateException("System TTS failed"))
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    Log.e(TAG, "onError expected=$id actual=$utteranceId code=$errorCode")
                    if (cont.isActive) finish {
                        cont.resumeWithException(
                            IllegalStateException("System TTS failed ($errorCode)")
                        )
                    }
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    Log.d(TAG, "onStop expected=$id actual=$utteranceId")
                    // A stopped utterance never sends onDone; resume now rather
                    // than sit out the whole synthesis timeout. When the stop
                    // came from our own cancellation the continuation is
                    // already inactive and this is a no-op.
                    if (cont.isActive) finish {
                        cont.resumeWithException(IllegalStateException("System TTS was stopped"))
                    }
                }
            })

            // Closing the descriptor alone leaves the engine rendering the
            // abandoned sentence, and its late onDone — often carrying a null
            // id on OEM engines — could then be mistaken for the *next*
            // sentence's completion. Flush the queue so nothing stale fires.
            cont.invokeOnCancellation {
                runCatching { pfd?.close() }
                runCatching { engine.stop() }
            }

            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id)
            }
            var usesFileApi = false
            // Huawei's framework TTS on this device does not expose the newer
            // ParcelFileDescriptor overload at runtime. A direct invocation
            // compiles against the SDK but throws NoSuchMethodError, which the
            // player used to mistake for a successful empty sentence. Resolve
            // the overload at runtime and use the File API on older OEM builds.
            val result = synthesizeToFileCompat(
                engine,
                text,
                params,
                file,
                id,
                onDescriptor = { pfd = it },
                onFileApi = { usesFileApi = true },
                forceFileApi = forceFileApi
            )
            Log.d(TAG, "synthesizeToFile result=$result id=$id")
            if (result != TextToSpeech.SUCCESS && cont.isActive) {
                finish { cont.resumeWithException(IllegalStateException("synthesizeToFile refused")) }
            } else if (usesFileApi) {
                // Huawei's File overload writes the WAV correctly but omits
                // onDone entirely. The file itself is the completion signal.
                // MUST go through finish(): a late engine callback can arrive
                // while we poll, and only the delivered-CAS keeps completion
                // exactly-once (a raw resume here raced it and crashed).
                finish {
                    // Same reasoning as the onDone path: no WAV means skip
                    // this sentence, not end the session.
                    if (!waitForFileToSettle(file)) {
                        Log.e(TAG, "file-API completion with no WAV; skipping sentence")
                    }
                    cont.resume(Unit)
                }
            }
        }

    private fun synthesizeToFileCompat(
        engine: TextToSpeech,
        text: String,
        params: Bundle,
        file: File,
        id: String,
        onDescriptor: (ParcelFileDescriptor) -> Unit,
        onFileApi: () -> Unit,
        forceFileApi: Boolean = false
    ): Int {
        val pfdSignature = arrayOf(
            CharSequence::class.java,
            Bundle::class.java,
            ParcelFileDescriptor::class.java,
            String::class.java
        )
        val pfdMethod = if (forceFileApi) null else TextToSpeech::class.java.methods.firstOrNull {
            it.name == "synthesizeToFile" && it.parameterTypes.contentEquals(pfdSignature)
        }
        if (pfdMethod != null) {
            val descriptor = ParcelFileDescriptor.open(
                file,
                ParcelFileDescriptor.MODE_CREATE or
                    ParcelFileDescriptor.MODE_READ_WRITE or
                    ParcelFileDescriptor.MODE_TRUNCATE
            )
            onDescriptor(descriptor)
            Log.d(TAG, "using ParcelFileDescriptor synthesis API")
            return pfdMethod.invoke(engine, text, params, descriptor, id) as Int
        }

        val fileMethod = TextToSpeech::class.java.methods.firstOrNull {
            it.name == "synthesizeToFile" && it.parameterTypes.contentEquals(
                arrayOf(
                    CharSequence::class.java,
                    Bundle::class.java,
                    File::class.java,
                    String::class.java
                )
            )
        } ?: error("System TTS exposes no synthesizeToFile API")
        onFileApi()
        Log.d(TAG, "using File synthesis API (ParcelFileDescriptor unavailable)")
        return fileMethod.invoke(engine, text, params, file, id) as Int
    }

    /**
     * OEM TTS implementations can dispatch onDone before the descriptor's
     * final bytes are visible to this process. Huawei's engine also often
     * reports a null utterance id. Wait for a non-empty, stable file after
     * closing our descriptor so readWavMono16 never races the writer.
     */
    private fun waitForFileToSettle(file: File): Boolean {
        val deadline = android.os.SystemClock.uptimeMillis() + FILE_SETTLE_TIMEOUT_MS
        var previous = -1L
        var stableReads = 0
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            val length = file.length()
            if (length > WAV_HEADER_BYTES && length == previous) {
                stableReads++
                if (stableReads >= FILE_STABLE_READS) return true
            } else {
                stableReads = 0
            }
            previous = length
            try {
                Thread.sleep(FILE_SETTLE_POLL_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        return file.length() > WAV_HEADER_BYTES
    }

    /** Hex of the first bytes of an unparsable output, for diagnosing OEM formats. */
    private fun logFileHead(file: File) {
        runCatching {
            val head = file.inputStream().use { input ->
                val buf = ByteArray(24)
                val n = input.read(buf)
                buf.copyOf(n.coerceAtLeast(0))
            }
            Log.e(TAG, "TTS output head (${file.length()}B): " +
                head.joinToString(" ") { "%02X".format(it) })
        }
    }

    /**
     * Linear-interpolation resampler for the OEM engines whose output rate
     * differs from the rate the playback track was created with. Speech
     * tolerates linear resampling fine; the alternative — playing 16 kHz
     * content through a 24 kHz track — is slowed-down chipmunk-free mush.
     */
    private fun resampleLinear(input: FloatArray, from: Int, to: Int): FloatArray {
        if (from <= 0 || to <= 0 || from == to || input.isEmpty()) return input
        val ratio = from.toDouble() / to.toDouble()
        val outLength = (input.size / ratio).toInt().coerceAtLeast(1)
        val out = FloatArray(outLength)
        var position = 0.0
        for (i in out.indices) {
            val index = position.toInt()
            val frac = position - index
            val a = input[index.coerceAtMost(input.lastIndex)]
            val b = input[(index + 1).coerceAtMost(input.lastIndex)]
            out[i] = (a + (b - a) * frac).toFloat()
            position += ratio
        }
        return out
    }

    /**
     * Probes the engine's output rate with one real synthesis — and doubles as
     * the health check that catches an engine which reports success while
     * producing nothing. Returns null when this engine cannot be used at all,
     * so the caller can fall back before the listener hears a silent book.
     */
    private suspend fun probeSampleRate(engine: TextToSpeech): Int? = runCatching {
        val probe = File(cacheDir, "probe.wav")
        try {
            renderToFile(engine, PROBE_TEXT, probe)
            val (samples, rate) = readWavMono16(probe)
            if (samples.none { it != 0f }) null else rate
        } finally {
            probe.delete()
        }
    }.getOrElse { error ->
        // An unreadable probe is not proof of a dead engine — several OEM
        // engines botch the header yet synthesise fine, and synthesize() has a
        // salvage path for exactly that. Only silence is disqualifying.
        Log.w(TAG, "Sample-rate probe failed (${error.message}); assuming default")
        DEFAULT_SAMPLE_RATE
    }

    /**
     * Reads a mono 16-bit PCM WAV into floats in -1..1, returning the samples
     * and the file's sample rate. System engines emit exactly this format.
     */
    private fun readWavMono16(file: File): Pair<FloatArray, Int> {
        val bytes = file.readBytes()
        require(bytes.size > 44) { "WAV too short: ${bytes.size} bytes" }

        fun le16(offset: Int) = (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8)
        fun le32(offset: Int) = (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

        require(String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(bytes, 8, 4, Charsets.US_ASCII) == "WAVE") { "Not a RIFF/WAVE file" }

        // Walk the chunk list to find "data"; some engines insert a LIST/fact
        // chunk before it, so a fixed offset of 44 is not safe.
        var offset = 12
        var dataOffset = -1
        var dataLength = 0
        var foundData = false
        var fmtOffset = -1
        var fmtSize = 0
        var fmtRate = 0
        var fmtValid = false
        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = le32(offset + 4)
            if (id == "fmt " && offset + 8 + 16 <= bytes.size) {
                val format = le16(offset + 8)
                val channels = le16(offset + 10)
                val candidateRate = le32(offset + 12)
                val byteRate = le32(offset + 16)
                val blockAlign = le16(offset + 20)
                val bits = le16(offset + 22)
                // Keep a candidate even when its following chunk marker/size is
                // corrupt; the standard PCM fmt fields themselves must agree.
                if (size in 16..40 && candidateRate in 8_000..192_000 &&
                    byteRate == candidateRate * 2 &&
                    format == 1 && channels == 1 && bits == 16 && blockAlign == 2 &&
                    offset + 8 + size <= bytes.size) {
                    fmtOffset = offset
                    fmtSize = size
                    fmtRate = candidateRate
                    fmtValid = true
                }
            }
            if (id == "data") {
                dataOffset = offset + 8
                dataLength = if (size >= 0) {
                    size.coerceAtMost(bytes.size - dataOffset)
                } else {
                    bytes.size - dataOffset
                }
                foundData = true
                break
            }
            // A few OEM engines emit a corrupt LIST/fact chunk size. Never
            // trust it to advance the cursor: scan on a four-byte boundary so
            // a valid data chunk later in the file can still be recovered.
            if (size < 0 || size > bytes.size - offset - 8) {
                offset += 4
                continue
            }
            offset += 8 + size + (size and 1)
        }

        if (!foundData && fmtValid) {
            // A few OEM writers emit a valid standard PCM fmt chunk followed by
            // eight bytes whose data marker/length are corrupt or absent. The
            // PCM payload then begins at the normal fmt-end + chunk-header
            // boundary (44 for the canonical 12+8+16-byte header).
            val fallbackOffset = fmtOffset + 8 + fmtSize + 8
            val fallbackLength = bytes.size - fallbackOffset
            val maxSamples = fmtRate.toLong() * 60L * 10L
            if (fallbackOffset >= 0 && fallbackLength >= 2 && fallbackLength % 2 == 0 &&
                fallbackLength / 2 <= maxSamples) {
                dataOffset = fallbackOffset
                dataLength = fallbackLength
                foundData = true
            }
        }

        require(foundData && dataOffset >= 0 && dataOffset <= bytes.size) { "WAV data chunk missing" }
        val sampleCount = dataLength / 2
        val out = FloatArray(sampleCount)
        var i = 0
        var p = dataOffset
        while (i < sampleCount) {
            val s = le16(p).toShort()
            out[i] = s / 32768f
            i++
            p += 2
        }
        return out to (if (fmtValid) fmtRate else le32(24))
    }

    private companion object {
        const val TAG = "SkaldSystemTts"
        const val DEFAULT_SAMPLE_RATE = 24_000
        const val INIT_TIMEOUT_MS = 10_000L
        const val WAV_HEADER_BYTES = 44L
        const val FILE_SETTLE_POLL_MS = 20L
        const val FILE_STABLE_READS = 2

        /**
         * Silent sentences tolerated before the engine itself is blamed.
         * Long enough that a genuinely odd line (pure punctuation, an emoji)
         * is skipped quietly; short enough that a broken engine is reported
         * within a few seconds instead of a whole chapter.
         */
        const val MAX_SILENT_RUN = 3

        /** Short, unambiguously voiceable probe text. */
        const val PROBE_TEXT = "a"
        const val FILE_SETTLE_TIMEOUT_MS = 2_000L
        const val SYNTH_TIMEOUT_MS = 20_000L

        val SYSTEM_TTS = TtsModel(
            engineId = TtsEngineId.SYSTEM,
            displayName = "Device voice",
            summary = "Your phone's built-in voice. No download, works instantly. " +
                "Quality depends on the TTS engine installed on your device.",
            installDirName = "",
            // Empty URL marks this as built-in: never downloaded, never deleted.
            downloadUrl = "",
            downloadBytes = 0L,
            installedBytes = 0L,
            license = "System",
            // Local synthesis-to-file is fast; the real cost is per-sentence
            // latency, not throughput. Comfortably ahead of playback.
            realTimeFactor = 0.5f
        )
    }
}
