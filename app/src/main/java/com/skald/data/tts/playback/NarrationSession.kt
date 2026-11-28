/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts.playback

import com.skald.data.tts.TtsEngineProvider
import com.skald.data.tts.TtsPreferences
import com.skald.domain.model.library.Book
import com.skald.domain.model.reader.ReaderText
import com.skald.domain.tts.TtsVoice
import com.skald.domain.tts.narration.CharacterVoiceRegistry
import com.skald.domain.tts.narration.GenderInferrer
import com.skald.domain.tts.narration.NarrationBlock
import com.skald.domain.tts.narration.NarrationSegmenter
import com.skald.domain.tts.narration.Speaker
import com.skald.domain.tts.narration.Utterance
import com.skald.domain.tts.narration.HeuristicToneAnalyzer
import com.skald.domain.tts.narration.NarrationTone
import com.skald.domain.tts.narration.ToneAnalysisScope
import com.skald.presentation.mascot.MascotOperation
import com.skald.presentation.mascot.MascotStatusController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import com.skald.domain.tts.TtsEngine
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsRequest
import com.skald.data.tts.SystemTtsProducesNoAudio
import com.skald.data.tts.TtsModelNotInstalled

/** A single character discovered in the current book, for the cast screen. */
data class CastMember(
    val name: String,
    val gender: com.skald.domain.tts.narration.Gender,
    val voiceId: Int,
    val displayVoiceName: String
)

/**
 * The brains behind playback: turns a book into an utterance stream, loads the
 * chosen engine, wires up character voices, and owns the [NarrationPlayer].
 *
 * A singleton because exactly one book plays at a time and the engine holds a
 * few hundred megabytes of weights; the foreground service drives it, the reader
 * observes it.
 */
@Singleton
class NarrationSession @Inject constructor(
    private val engines: TtsEngineProvider,
    private val preferences: TtsPreferences,
    private val analyzers: com.skald.data.tts.CharacterAnalyzerProvider,
    private val mascotStatus: MascotStatusController,
    private val textFilters: com.skald.domain.plugin.TextFilters
) {

    private val segmenter = NarrationSegmenter()
    private val genderInferrer = GenderInferrer()

    private var player: NarrationPlayer? = null
    private var registry: CharacterVoiceRegistry? = null

    /**
     * The single, stable playback state for the whole app.
     *
     * This used to be `player?.state ?: placeholder`, which handed out a
     * *different* flow depending on whether a player existed yet. Anything that
     * captured it before playback started — the reader's mini player does,
     * because its view model is built when the reader opens — kept collecting the
     * placeholder for ever and never saw a single update. One flow, owned here,
     * mirrored from the player, is what makes every surface agree.
     */
    private val _state = MutableStateFlow(NarrationState())
    val state: StateFlow<NarrationState> = _state.asStateFlow()

    private val sessionScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default
    )
    private var mirrorJob: kotlinx.coroutines.Job? = null

    /**
     * Bumped by [start] and by [stop]/[release], so a preparation that was
     * interrupted by a stop can tell that its player must never be started.
     */
    @Volatile
    private var startGeneration = 0

    /** Reader-index/title pairs for the book being read, for chapter navigation. */
    private var chapters: List<ChapterMark> = emptyList()
    private var utterances: List<Utterance> = emptyList()
    private var book: Book = Book.default
    /** Kept so a live voice switch can rebuild at the current sentence. */
    private var readerText: List<ReaderText> = emptyList()

    /** Where a chapter starts, in reader-list terms. */
    private data class ChapterMark(val readerIndex: Int, val title: String)

    private val _cast = MutableStateFlow<List<CastMember>>(emptyList())
    /** Characters discovered so far, updated as the book is scanned. */
    val cast: StateFlow<List<CastMember>> = _cast.asStateFlow()

    private var currentSpeed = 1.0f
    private var currentPitch = 1.0f
    private var voices: List<TtsVoice> = emptyList()
    private var toneByUtterance: Map<Utterance, NarrationTone> = emptyMap()

    private val scanScope =
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    private var scanJob: kotlinx.coroutines.Job? = null

    /**
     * Prepare a book for playback: load the engine, segment the text, detect the
     * cast, and start from [startBlockIndex]. Suspends while the engine loads.
     */
    suspend fun start(book: Book, readerText: List<ReaderText>, startBlockIndex: Int) {
        val preparationToken = mascotStatus.begin(MascotOperation.NARRATION)
        try {
        val generation = ++startGeneration
        // Retire the previous mirror before any book state below is replaced:
        // a late emission from the old player would otherwise be decorated
        // with the new book's chapters and flash wrong metadata.
        mirrorJob?.cancel()
        this.book = book
        this.readerText = readerText
        chapters = readerText.mapIndexedNotNull { index, entry ->
            if (entry is ReaderText.Chapter) ChapterMark(index, entry.title) else null
        }

        val requestedEngine = preferences.engineId.first()
        val (engineId, engine) = loadEngineWithFallback(requestedEngine)
        voices = engine.voices()

        val narratorVoiceId = preferences.voiceId.first()
            .coerceIn(0, (voices.size - 1).coerceAtLeast(0))
        currentSpeed = preferences.speed.first()
        currentPitch = preferences.pitch.first()
        val characterVoicesOn = preferences.characterVoices.first()

        // Segmenting a whole book is CPU-heavy; this is called from the main
        // dispatcher, where it would freeze the UI for the duration.
        val utterances = withContext(Dispatchers.Default) { buildUtterances(readerText) }
            .also { this.utterances = it }
        android.util.Log.i("SkaldNar", "readerText=${readerText.size} utterances=${utterances.size} engine=$engineId voices=${voices.size} narrator=$narratorVoiceId")
        val registry = CharacterVoiceRegistry(
            narratorVoiceId = narratorVoiceId,
            availableVoices = voices
        )
        this.registry = registry

        // Assign voices with gender in mind: a female character prefers a female
        // voice from the pool where the engine labels its voices by gender.
        if (characterVoicesOn) {
            withContext(Dispatchers.Default) { primeCast(utterances, registry, narratorVoiceId) }
            if (preferences.deepCharacterScan.first()) {
                startDeepScan(utterances, registry, narratorVoiceId)
            }
        }

        val startIndex = utterances.indexOfFirst { it.blockIndex >= startBlockIndex }
            .coerceAtLeast(0)
        toneByUtterance = if (preferences.toneNarration.first()) {
            analyseTone(
                utterances,
                startIndex,
                preferences.toneAnalysisScope.first(),
                preferences.toneBufferChapters.first()
            )
        } else {
            emptyMap()
        }

        val newPlayer = NarrationPlayer(
            engine = engine,
            voiceSelector = { utterance ->
                if (characterVoicesOn) registry.voiceFor(utterance.speaker)
                else narratorVoiceId
            },
            speed = { currentSpeed },
            pitch = { currentPitch },
            toneSelector = { utterance -> toneByUtterance[utterance] ?: NarrationTone.NEUTRAL },
            // The page may still be waiting for its display filters, so run them here too.
            speechText = { text -> textFilters.forSpeech(book.id, text, includeDisplay = true) }
        )
        // The user stopped while the engine was loading: abandon preparation.
        // Checked before touching `player` so a stale start can neither begin
        // speaking afterwards nor release a newer start's active player.
        if (generation != startGeneration) {
            newPlayer.release()
            mascotStatus.cancel(preparationToken)
            return
        }

        player?.releaseAndJoin()
        player = newPlayer

        // Mirror the player's state into the session's, adding the media
        // metadata the player has no business knowing about.
        mirrorJob = sessionScope.launch {
            var previousStatus: NarrationStatus? = null
            newPlayer.state.collect { playerState ->
                _state.value = playerState.withMetadata()
                if (playerState.status == NarrationStatus.ERROR && previousStatus != NarrationStatus.ERROR) {
                    mascotStatus.begin(MascotOperation.NARRATION).also(mascotStatus::error)
                }
                previousStatus = playerState.status
            }
        }
        android.util.Log.i("SkaldNar", "startIndex=$startIndex, starting playback")
        newPlayer.setPlaylist(utterances, startIndex)
        newPlayer.play()
        mascotStatus.success(preparationToken)
        } catch (cancelled: CancellationException) {
            mascotStatus.cancel(preparationToken)
            throw cancelled
        } catch (failure: Throwable) {
            mascotStatus.error(preparationToken)
            throw failure
        }
    }

    /**
     * Warm the preferred engine before the user taps Play, so the wait for a
     * cold model load — hundreds of megabytes of weights, up to a couple of
     * seconds — happens while they are still just looking at the reader, not
     * after they have already asked to listen.
     *
     * Safe to call repeatedly: [TtsEngine.load] is idempotent, and this reuses
     * the exact instance [start] would load anyway. Skipped for an engine that
     * is not installed — nothing to warm, and [start]'s own fallback is what
     * decides the stand-in once the user actually presses play.
     */
    fun preload() {
        sessionScope.launch {
            val id = preferences.engineId.first()
            if (!engines.isInstalled(id)) return@launch
            val engine = engines.loaded(id).getOrNull() ?: return@launch
            // A loaded model still pays for first-inference cost — lazy ONNX
            // graph init, thread-pool spin-up — on whichever sentence asks
            // first. Pay it now with the cheapest possible call (one short
            // word, audio discarded) instead of on the user's actual first
            // sentence. Safe to race a real synthesize() call: the engine
            // serialises both through its own lock, so this just queues.
            runCatching {
                engine.synthesize(TtsRequest(text = WARMUP_TEXT, voiceId = 0)) { true }
            }
        }
    }

    fun play() = player?.play()
    fun pause() = player?.pause()
    fun togglePlayPause() = player?.togglePlayPause()
    fun next() = player?.next()
    fun previous() = player?.previous()
    fun seekTo(index: Int) = player?.seekTo(index)

    /** Immediately stop playback and release resources (synchronous). */
    fun stopImmediately() = player?.stopImmediately()

    /** Seek by time, which is what a progress bar and the media session speak. */
    fun seekToMs(positionMs: Long) {
        val player = player ?: return
        player.seekTo(player.indexForPositionMs(positionMs))
    }

    /**
     * Jump a whole chapter rather than a sentence.
     *
     * This is what the notification's and the full player's skip buttons do —
     * skipping one sentence from a lock screen is not a useful gesture. The
     * reader's mini bar keeps sentence-level next/previous, where it is.
     */
    fun nextChapter() {
        val current = currentChapterIndex()
        val target = chapters.getOrNull(current + 1) ?: return
        seekToReaderIndex(target.readerIndex)
    }

    /**
     * Back to the start of this chapter, or to the previous one when already
     * near the top — the same behaviour as a music player's previous-track.
     */
    fun previousChapter() {
        val current = currentChapterIndex()
        val currentMark = chapters.getOrNull(current)
        val currentStartUtterance = currentMark?.let { mark ->
            utterances.indexOfFirst { it.blockIndex >= mark.readerIndex }
        } ?: 0

        val atChapterStart = _state.value.index - currentStartUtterance < RESTART_WINDOW
        val target = if (atChapterStart) chapters.getOrNull(current - 1) else currentMark
        seekToReaderIndex((target ?: return).readerIndex)
    }

    /** Jump straight to the chapter at [chapterIndex] (from a chapter picker). */
    fun seekToChapter(chapterIndex: Int) {
        val mark = chapters.getOrNull(chapterIndex) ?: return
        seekToReaderIndex(mark.readerIndex)
    }

    /**
     * Jumps to the sentence a reader tap landed on.
     *
     * [Utterance] already records the block it came from and its character
     * range inside that block, so the tap position maps straight onto a
     * sentence. Falls back to the start of the block when the offset lands in
     * a gap between sentences (whitespace, a stripped quote mark).
     */
    fun seekToText(readerIndex: Int, charOffset: Int) {
        val exact = utterances.indexOfFirst {
            it.blockIndex == readerIndex && charOffset in it.startInBlock until it.endInBlock
        }
        val target = if (exact >= 0) {
            exact
        } else {
            utterances.indexOfFirst { it.blockIndex == readerIndex }
        }
        if (target >= 0) player?.seekTo(target)
    }

    private fun seekToReaderIndex(readerIndex: Int) {
        val target = utterances.indexOfFirst { it.blockIndex >= readerIndex }
        if (target >= 0) player?.seekTo(target)
    }

    private fun currentChapterIndex(): Int {
        val blockIndex = utterances.getOrNull(_state.value.index)?.blockIndex ?: return -1
        return chapters.indexOfLast { it.readerIndex <= blockIndex }
    }

    /** Attach book, chapter and artwork to a player-level state snapshot. */
    private fun NarrationState.withMetadata(): NarrationState {
        // The reader highlight follows what is actually audible, so it stays
        // glued to the voice instead of racing ahead of the synthesis buffer.
        val blockIndex = if (audibleIndex >= 0) {
            utterances.getOrNull(audibleIndex)?.blockIndex ?: -1
        } else -1

        // Chapter navigation and the notification, by contrast, follow the
        // synthesis position: they describe where the book is, not which frame
        // the speaker is on, and staying on `index` keeps them populated even
        // during the moment it takes the engine to render the first sentence.
        val navIndex = index.coerceIn(0, utterances.lastIndex.coerceAtLeast(0))
        val navBlock = utterances.getOrNull(navIndex)?.blockIndex ?: -1
        val chapterIndex = chapters.indexOfLast { it.readerIndex <= navBlock }

        return copy(
            bookId = book.id,
            bookTitle = book.title,
            author = book.author.getAsString().orEmpty(),
            chapterTitle = chapters.getOrNull(chapterIndex)?.title.orEmpty(),
            chapterIndex = chapterIndex,
            chapterCount = chapters.size,
            chapterTitles = chapters.map { it.title },
            coverUri = book.coverImage,
            readingBlockIndex = blockIndex
        )
    }

    /**
     * Loads the chosen engine, falling back to another installed one when the
     * chosen voice cannot actually narrate.
     *
     * Two ways that happens, and they want different follow-through:
     *
     * - The device's own engine synthesises silence. Some OEM engines report
     *   success for every utterance while producing no audio, so "it loaded" is
     *   not the same as "it works". That is a permanent property of the device,
     *   so the new choice is persisted and the discovery is never repeated.
     * - The chosen model has not been downloaded yet. This is the first-run
     *   state for the default voice (see [TtsPreferences.engineId]), and it is
     *   temporary — so the fallback is deliberately NOT persisted, or finishing
     *   the download would leave the user pinned to the stand-in forever.
     */
    private suspend fun loadEngineWithFallback(
        requested: TtsEngineId
    ): Pair<TtsEngineId, TtsEngine> {
        val loaded = engines.loaded(requested)
        loaded.getOrNull()?.let { return requested to it }

        val failure = loaded.exceptionOrNull()
        val missingModel = failure is TtsModelNotInstalled
        val recoverableNeuralFailure = requested != TtsEngineId.SYSTEM &&
            requested != TtsEngineId.VENDOR && failure != null
        if (failure !is SystemTtsProducesNoAudio && !missingModel && !recoverableNeuralFailure) {
            throw failure ?: IllegalStateException("TTS load failed")
        }

        // Prefers a downloaded neural voice over the OS one; see
        // TtsEngineProvider.bestInstalledAlternative for why the order is
        // load-bearing rather than incidental.
        val alternative = engines.bestInstalledAlternative(requested) ?: throw failure

        android.util.Log.w(
            "SkaldNar",
            "Voice $requested unusable (${failure::class.simpleName}); falling back to $alternative"
        )
        val engine = engines.loaded(alternative).getOrElse { throw failure }
        if (!missingModel) preferences.setEngine(alternative)
        return alternative to engine
    }

    fun setSpeed(speed: Float) {
        currentSpeed = speed
        // Persisted, or the next session reads the old value straight back out
        // of preferences and the change looks like it never happened.
        sessionScope.launch { preferences.setSpeed(speed) }
        // Speed is a synthesis parameter, so it takes effect by re-rendering the
        // current sentence rather than resampling what is already buffered.
        player?.restartCurrent()
    }

    fun setPitch(pitch: Float) {
        currentPitch = pitch
        sessionScope.launch { preferences.setPitch(pitch) }
        // Same reasoning as setSpeed: pitch is baked in at synthesis, not
        // resampled after the fact.
        player?.restartCurrent()
    }

    /**
     * Switches narrator engines without losing the listener's book position.
     * A native TTS engine cannot change models under an active audio track, so
     * pause first and rebuild at the current reader block.
     */
    suspend fun switchEngine(id: TtsEngineId) {
        if (preferences.engineId.first() == id) return

        val resumeAtBlock = utterances.getOrNull(_state.value.index)?.blockIndex ?: 0
        val source = readerText
        if (source.isEmpty() || _state.value.bookId < 0) {
            preferences.setEngine(id)
            return
        }

        val resumePlayback = _state.value.status == NarrationStatus.PLAYING
        // The provider releases the outgoing native engine while loading the
        // selected one. Wait for its producer to stop first; otherwise a
        // sentence render can race its own model being freed.
        player?.releaseAndJoin()
        player = null
        preferences.setEngine(id)
        start(book, source, resumeAtBlock)
        if (!resumePlayback) player?.pause()
    }

    fun assignVoice(characterName: String, voiceId: Int) {
        registry?.assign(characterName, voiceId)
        refreshCast()
    }

    fun stop() {
        startGeneration++
        player?.stop()
        // The mirror would otherwise leave the last playing snapshot on screen.
        mirrorJob?.cancel()
        _state.value = NarrationState()
    }

    /** Set the playback state to ERROR with a user-facing message. */
    fun setError(message: String) {
        player?.stop()
        mirrorJob?.cancel()
        _state.value = _state.value.copy(
            status = NarrationStatus.ERROR,
            errorMessage = message
        )
    }

    fun release() {
        startGeneration++
        scanJob?.cancel()
        mirrorJob?.cancel()
        player?.release()
        player = null
        registry = null
        readerText = emptyList()
        _cast.value = emptyList()
        _state.value = NarrationState()
    }

    /**
     * Refine the cast with the model in the background. Playback is already
     * running on the heuristic assignments; when the slower model pass finishes,
     * genders (and therefore gender-matched voices) are upgraded in place. New
     * assignments only apply to characters not yet given a voice, so a voice a
     * listener is currently hearing does not switch mid-book.
     */
    private fun startDeepScan(
        utterances: List<Utterance>,
        registry: CharacterVoiceRegistry,
        narratorVoiceId: Int
    ) {
        val analyzer = analyzers.deepScanAnalyzer() ?: return
        scanJob?.cancel()
        scanJob = scanScope.launch {
            val profiles = try {
                runCatching { analyzer.analyze(utterances) }.getOrNull() ?: return@launch
            } finally {
                analyzer.close()
            }
            val pools = VoiceGenderPools(voices, narratorVoiceId)
            val known = registry.assignments().keys
            profiles.forEach { profile ->
                // Only (re)assign characters the heuristic has not already voiced,
                // so the model improves coverage without yanking a live voice.
                if (profile.name !in known) {
                    registry.assign(profile.name, pools.nextVoice(profile.gender))
                }
            }
            refreshCast()
        }
    }

    /** Flatten reader blocks into sentence-level utterances. */
    private fun buildUtterances(readerText: List<ReaderText>): List<Utterance> {
        val blocks = readerText.mapIndexedNotNull { index, item ->
            when (item) {
                is ReaderText.Text -> NarrationBlock(index, item.line.text)
                is ReaderText.Chapter -> NarrationBlock(index, item.title)
                else -> null
            }
        }
        return segmenter.segment(blocks)
    }

    /**
     * Prepares only the requested region. Chapter-buffer mode covers the
     * current chapter plus the next two, keeping startup bounded while still
     * ensuring transitions do not fall back to neutral narration.
     */
    private fun analyseTone(
        items: List<Utterance>,
        startIndex: Int,
        scope: ToneAnalysisScope,
        bufferChapters: Int
    ): Map<Utterance, NarrationTone> {
        val chapter = chapters.indexOfLast { it.readerIndex <= items.getOrNull(startIndex)?.blockIndex ?: 0 }
        val lastBlock = when (scope) {
            ToneAnalysisScope.CURRENT_CHAPTER -> chapters.getOrNull(chapter + 1)?.readerIndex ?: Int.MAX_VALUE
            ToneAnalysisScope.CHAPTER_BUFFER ->
                chapters.getOrNull(chapter + bufferChapters + 1)?.readerIndex ?: Int.MAX_VALUE
            ToneAnalysisScope.WHOLE_BOOK -> Int.MAX_VALUE
        }
        return items.asSequence()
            .filter { it.blockIndex >= (items.getOrNull(startIndex)?.blockIndex ?: 0) && it.blockIndex < lastBlock }
            .associateWith { HeuristicToneAnalyzer.classify(it.text) }
    }

    /**
     * Walk the utterances once up front to seed the cast list and give each
     * character a gender-matched voice, so the very first line a character
     * speaks already sounds right.
     */
    private fun primeCast(
        utterances: List<Utterance>,
        registry: CharacterVoiceRegistry,
        narratorVoiceId: Int
    ) {
        val genderPools = VoiceGenderPools(voices, narratorVoiceId)
        val seen = LinkedHashSet<String>()

        utterances.forEach { utterance ->
            val speaker = utterance.speaker
            if (speaker is Speaker.Character && seen.add(speaker.name)) {
                val gender = genderInferrer.infer(speaker.name, utterance.text)
                val voiceId = genderPools.nextVoice(gender)
                registry.assign(speaker.name, voiceId)
            }
        }
        refreshCast()
    }

    private fun refreshCast() {
        val registry = registry ?: return
        _cast.value = registry.assignments().map { (name, voiceId) ->
            CastMember(
                name = name,
                gender = genderInferrer.infer(name, ""),
                voiceId = voiceId,
                displayVoiceName = voices.getOrNull(voiceId)?.displayName ?: "Voice ${voiceId + 1}"
            )
        }
    }
}

/** How close to a chapter's start "previous" means the one before it. */
private const val RESTART_WINDOW = 8

/** The cheapest real synthesis call [NarrationSession.preload] can make. */
private const val WARMUP_TEXT = "Hi."
