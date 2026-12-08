package com.skald.data.tts

import com.skald.data.tts.TtsModelInstaller.Companion.reportFailures
import com.skald.data.tts.TtsModelInstaller.Companion.requireFreeSpace
import com.skald.data.tts.TtsModelInstaller.Companion.requiredInstallBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class TtsModelInstallerTest {

    @Test
    fun `install needs room for archive, extraction and extras`() {
        assertEquals(100L + 2 * 80L, requiredInstallBytes(archiveBytes = 80, totalDownloadBytes = 100))
    }

    @Test(expected = IOException::class)
    fun `too little known space fails`() {
        requireFreeSpace(usable = 10, needed = 11)
    }

    @Test
    fun `enough or unknown space passes`() {
        requireFreeSpace(usable = 11, needed = 11)
        requireFreeSpace(usable = 0, needed = 11)
        requireFreeSpace(usable = 5, needed = 0)
    }

    @Test
    fun `upstream failure becomes Failed after earlier progress`() = runBlocking {
        val failure = IOException("disk")
        val states = flow {
            emit(TtsInstallState.Extracting(1))
            throw failure
        }.reportFailures().toList()
        assertEquals(listOf(TtsInstallState.Extracting(1), TtsInstallState.Failed(failure)), states)
    }

    @Test(expected = CancellationException::class)
    fun `cancellation is not reported as Failed`() {
        runBlocking {
            flow<TtsInstallState> { throw CancellationException("stop") }.reportFailures().toList()
        }
    }

    @Test
    fun `collector exception is not re-emitted as Failed`() {
        val seen = mutableListOf<TtsInstallState>()
        val thrown = runCatching {
            runBlocking {
                flow { emit(TtsInstallState.Installed(File("x"))) }
                    .reportFailures()
                    .collect { seen += it; error("collector bug") }
            }
        }.exceptionOrNull()
        assertTrue(thrown is IllegalStateException)
        assertEquals(1, seen.size)
    }
}
