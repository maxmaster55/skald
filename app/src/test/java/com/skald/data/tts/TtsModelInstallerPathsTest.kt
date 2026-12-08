package com.skald.data.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class TtsModelInstallerPathsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun dest(): Pair<File, String> {
        val d = File(tmp.root, "kokoro").apply { mkdirs() }
        return d to d.canonicalPath
    }

    @Test
    fun `entry inside destination resolves`() {
        val (d, c) = dest()
        val f = resolveArchiveEntry(d, c, "espeak-ng-data/en_dict", "x/espeak-ng-data/en_dict")
        assertEquals(File(d, "espeak-ng-data/en_dict").canonicalPath, f.canonicalPath)
    }

    @Test(expected = IllegalStateException::class)
    fun `sibling directory sharing the name prefix is rejected`() {
        val (d, c) = dest()
        resolveArchiveEntry(d, c, "../kokoro-other/model.onnx", "x/../kokoro-other/model.onnx")
    }

    @Test(expected = IllegalStateException::class)
    fun `parent traversal is rejected`() {
        val (d, c) = dest()
        resolveArchiveEntry(d, c, "../../evil", "x/../../evil")
    }

    @Test
    fun `commitDownload moves the file`() {
        val part = tmp.newFile("m.onnx.part").apply { writeText("data") }
        val target = File(tmp.root, "m.onnx")
        commitDownload(part, target)
        assertTrue(target.exists())
        assertFalse(part.exists())
    }

    @Test(expected = IOException::class)
    fun `commitDownload fails loudly when the rename fails`() {
        val part = tmp.newFile("m.onnx.part").apply { writeText("data") }
        // A non-empty directory at the destination makes rename(2) fail.
        val target = tmp.newFolder("m.onnx").also { File(it, "keep").writeText("x") }
        commitDownload(part, target)
    }
}
