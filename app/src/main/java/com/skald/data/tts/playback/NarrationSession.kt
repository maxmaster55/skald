/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts.playback

import com.skald.data.tts.TtsEngineProvider
import com.skald.data.tts.TtsPreferences
import com.skald.domain.model.reader.ReaderText
import com.skald.domain.tts.TtsVoice
import com.skald.domain.tts.narration.CharacterVoiceRegistry
import com.skald.domain.tts.narration.GenderInferrer
import com.skald.domain.tts.narration.NarrationBlock
import com.skald.domain.tts.narration.NarrationSegmenter
import com.skald.domain.tts.narration.Speaker
import com.skald.domain.tts.narration.Utterance
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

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
    private val analyzers: com.skald.data.tts.CharacterAnalyzerProvider
) {

    private val segmenter = NarrationSegmenter()
    private val genderInferrer = GenderInferrer()

    private var player: NarrationPlayer? = null
    private var registry: CharacterVoiceRegistry? = null

    private val _state = MutableStateFlow(NarrationState())
    val state: StateFlow<NarrationState> get() = player?.state ?: _state.asStateFlow()

    private val _cast = MutableStateFlow<List<CastMember>>(emptyList())
    /** Characters discovered so far, updated as the book is scanned. */
    val cast: StateFlow<List<CastMember>> = _cast.asStateFlow()

    private var currentSpeed = 1.0f
    private var voices: List<TtsVoice> = emptyList()

    private val scanScope =
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    private var scanJob: kotlinx.coroutines.Job? = null

    /**
     * Prepare a book for playback: load the engine, segment the text, detect the
     * cast, and start from [startBlockIndex]. Suspends while the engine loads.
     */
    suspend fun start(readerText: List<ReaderText>, startBlockIndex: Int) {
        val engineId = preferences.engineId.first()
        val engine = engines.loaded(engineId).getOrThrow()
        voices = engine.voices()

        val narratorVoiceId = preferences.voiceId.first()
            .coerceIn(0, (voices.size - 1).coerceAtLeast(0))
        currentSpeed = preferences.speed.first()
        val characterVoicesOn = preferences.characterVoices.first()

        val utterances = buildUtterances(readerText)
        val registry = CharacterVoiceRegistry(
            narratorVoiceId = narratorVoiceId,
            availableVoices = voices
        )
        this.registry = registry

        // Assign voices with gender in mind: a female character prefers a female
        // voice from the pool where the engine labels its voices by gender.
        if (characterVoicesOn) {
            primeCast(utterances, registry, narratorVoiceId)
            if (preferences.deepCharacterScan.first()) {
                startDeepScan(utterances, registry, narratorVoiceId)
            }
        }

        val startIndex = utterances.indexOfFirst { it.blockIndex >= startBlockIndex }
            .coerceAtLeast(0)

        val newPlayer = NarrationPlayer(
            engine = engine,
            voiceSelector = { utterance ->
                if (characterVoicesOn) registry.voiceFor(utterance.speaker)
                else narratorVoiceId
            },
            speed = { currentSpeed }
        )
        player?.release()
        player = newPlayer
        newPlayer.setPlaylist(utterances, startIndex)
        newPlayer.play()
    }

    fun play() = player?.play()
    fun pause() = player?.pause()
    fun togglePlayPause() = player?.togglePlayPause()
    fun next() = player?.next()
    fun previous() = player?.previous()
    fun seekTo(index: Int) = player?.seekTo(index)

    fun setSpeed(speed: Float) {
        currentSpeed = speed
        // Speed is a synthesis parameter, so it takes effect by re-rendering the
        // current sentence rather than resampling what is already buffered.
        player?.restartCurrent()
    }

    fun assignVoice(characterName: String, voiceId: Int) {
        registry?.assign(characterName, voiceId)
        refreshCast()
    }

    fun stop() {
        player?.stop()
    }

    fun release() {
        scanJob?.cancel()
        player?.release()
        player = null
        registry = null
        _cast.value = emptyList()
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
            val profiles = runCatching { analyzer.analyze(utterances) }.getOrNull() ?: return@launch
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
