package com.skald.data.tts.playback

import com.skald.domain.tts.TtsEngine
import com.skald.domain.tts.TtsModel
import com.skald.domain.tts.TtsRequest
import com.skald.domain.tts.TtsVoice
import com.skald.domain.tts.narration.Speaker
import com.skald.domain.tts.narration.Utterance
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SpeedChangeResumeTest {

    private val rate = 1_000

    @Test
    fun `speed change mid-utterance resumes at the words being heard, not at offset 0`() {
        // Track began at utterance 2 at 1.0x; the listener is 1.5 s into it.
        val heard = SpeechPosition(2, 0L).heard(audibleIndex = 2, framesIntoAudible = 1_500, speed = 1f)
        assertEquals(SpeechPosition(2, 1_500), heard)

        // At 1.5x the same words sit 1.0 s into the new render.
        val skip = heard.framesAt(1.5f)
        assertEquals(1_000L, skip)

        // New render: loud speech with a word gap at 0.90-0.91 s, streamed in chunks.
        val render = FloatArray(3_000) { if (it in 900 until 910) 0f else 0.5f }
        val trim = ResumeTrim(skip, lookbackFrames = 250, blockFrames = 10)
        val played = render.toList().chunked(137).flatMap { trim.trim(it.toFloatArray()).toList() }

        // Resumes in the gap 100 ms before the mapped point: no restart from 0.
        assertEquals(render.size - 900, played.size)
        assertEquals(0f, played.first())
    }

    @Test
    fun `chained changes accumulate the heard position across tracks`() {
        val first = SpeechPosition(4, 0L).heard(audibleIndex = 4, framesIntoAudible = 2_000, speed = 1f)
        // Second track started 2 s (unit speed) into utterance 4, rendered at 2.0x.
        val second = first.heard(audibleIndex = 4, framesIntoAudible = 500, speed = 2f)
        assertEquals(SpeechPosition(4, 3_000), second)
        // Playback moved on to the next utterance before the change.
        assertEquals(SpeechPosition(5, 600), first.heard(audibleIndex = 5, framesIntoAudible = 300, speed = 2f))
        // A change before the new track played a frame keeps the same point.
        assertEquals(first, first.heard(audibleIndex = -1, framesIntoAudible = 0, speed = 2f))
    }

    @Test
    fun `pitch change at unchanged speed resumes at the same frame`() {
        val heard = SpeechPosition(0, 0L).heard(audibleIndex = 0, framesIntoAudible = 1_234, speed = 1.25f)
        assertEquals(1_234L, heard.framesAt(1.25f))
    }

    @Test
    fun `trim with nothing to skip passes audio through`() {
        val chunk = floatArrayOf(0.1f, 0.2f)
        assertEquals(chunk.toList(), ResumeTrim(0L, 250, 10).trim(chunk).toList())
    }

    @Test
    fun `five rapid changes re-render once at the last value`() = runBlocking {
        val scope = CoroutineScope(Job())
        var speed = 1f
        val rendered = mutableListOf<Float>()
        val action = SettledAction(scope, settleMs = 100) { rendered += speed }
        for (value in listOf(1.1f, 1.2f, 1.3f, 1.4f, 1.5f)) {
            speed = value
            action.request()
            delay(10)
        }
        delay(400)
        scope.cancel()
        assertEquals(listOf(1.5f), rendered)
    }

    @Test
    fun `speed and duration estimate update at once, and an idle player stays idle`() = runBlocking {
        var speed = 1f
        var pitch = 1f
        val player = NarrationPlayer(FakeEngine(), voiceSelector = { 0 }, speed = { speed }, pitch = { pitch })
        player.setPlaylist(List(3) { Utterance("x".repeat(140), Speaker.Narrator, it, 0, 140) })
        val durationAt1x = player.state.value.durationMs

        speed = 2f
        player.applySpeedAndPitch()
        assertEquals(2f, player.state.value.speed)
        assertEquals(durationAt1x / 2, player.state.value.durationMs)

        pitch = 1.3f
        player.applySpeedAndPitch()
        assertEquals(2f, player.state.value.speed)
        assertEquals(durationAt1x / 2, player.state.value.durationMs)

        delay(600)
        assertEquals(NarrationStatus.IDLE, player.state.value.status)
        assertTrue(player.state.value.audibleIndex < 0)
    }

    private class FakeEngine : TtsEngine() {
        override val model: TtsModel get() = error("not used")
        override val sampleRate = 1_000
        override fun voices(): List<TtsVoice> = emptyList()
        override suspend fun synthesize(request: TtsRequest, onAudio: (FloatArray) -> Boolean) =
            error("an idle player must not synthesize")
        override suspend fun onLoad(modelDir: File): Result<Unit> = Result.success(Unit)
        override suspend fun onRelease() = Unit
    }
}
