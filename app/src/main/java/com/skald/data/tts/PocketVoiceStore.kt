package com.skald.data.tts

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class PocketReference(
    val id: String,
    val displayName: String,
    val file: File
)

/** Persists user-provided Pocket TTS reference clips outside the model download. */
@Singleton
class PocketVoiceStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val directory = File(context.filesDir, "tts/pocket-references").apply { mkdirs() }
    private val metadata = context.getSharedPreferences("pocket_reference_voices", Context.MODE_PRIVATE)

    fun list(): List<PocketReference> = directory.listFiles { file ->
        file.isFile && file.extension.equals("wav", ignoreCase = true)
    }?.sortedBy { it.name }?.map {
        val id = it.nameWithoutExtension
        PocketReference(id, metadata.getString(id, id) ?: id, it)
    } ?: emptyList()

    suspend fun import(
        resolver: ContentResolver,
        uri: Uri,
        displayName: String?
    ): Result<PocketReference> = withContext(Dispatchers.IO) {
        runCatching {
            val id = UUID.randomUUID().toString()
            val temp = File(directory, "$id.tmp")
            resolver.openInputStream(uri)?.use { input -> temp.outputStream().use(input::copyTo) }
                ?: throw IOException("Unable to open the selected audio file")
            val parsed = runCatching { WaveReader.read(temp.absolutePath) }.getOrElse {
                temp.delete()
                throw IOException("Pocket voice samples must be valid WAV audio: ${it.message}")
            }
            val duration = parsed.samples.size.toDouble() / parsed.sampleRate
            if (duration !in MIN_SECONDS..MAX_SECONDS) {
                temp.delete()
                throw IOException("Choose a ${MIN_SECONDS.toInt()}–${MAX_SECONDS.toInt()} second WAV clip")
            }
            val target = File(directory, "$id.wav")
            check(temp.renameTo(target)) { "Unable to save the voice sample" }
            val name = displayName?.substringBeforeLast('.')?.trim().orEmpty().ifBlank { "Voice sample" }
            metadata.edit().putString(id, name.take(64)).apply()
            PocketReference(id, name.take(64), target)
        }
    }

    suspend fun delete(reference: PocketReference) = withContext(Dispatchers.IO) {
        reference.file.delete()
        metadata.edit().remove(reference.id).apply()
    }

    private companion object {
        const val MIN_SECONDS = 0.5
        const val MAX_SECONDS = 15.0
    }
}
