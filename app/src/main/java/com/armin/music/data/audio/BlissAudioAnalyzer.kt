package com.armin.music.data.audio

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import com.armin.music.data.db.TrackEntity
import com.armin.music.engine.VectorMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class BlissAudioAnalyzer(
    private val context: Context,
) : AudioAnalyzer {
    override val featureVersion: Int = TrackEntity.FEATURE_VERSION_BLISS

    override suspend fun analyze(track: TrackEntity): AudioAnalysisResult? = withContext(Dispatchers.IO) {
        if (!isNativeLoaded) return@withContext null

        val uri = runCatching { Uri.parse(track.uri) }.getOrNull() ?: return@withContext null
        val extension = resolveExtension(uri)
        val tempFile = File.createTempFile("armin_bliss_${track.id}_", ".$extension", context.cacheDir)

        try {
            val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output)
                }
                true
            } ?: false

            if (!copied || tempFile.length() == 0L) {
                return@withContext null
            }

            val rawVector = nativeAnalyzeFile(tempFile.absolutePath) ?: return@withContext null
            val normalized = VectorMath.l2NormalizeOrNull(rawVector) ?: return@withContext null
            AudioAnalysisResult(
                featureVersion = featureVersion,
                vector = normalized,
            )
        } finally {
            tempFile.delete()
        }
    }

    private fun resolveExtension(uri: Uri): String {
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val fromMime = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
        if (!fromMime.isNullOrBlank()) return fromMime.lowercase()

        return when (mime?.lowercase()) {
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/mp4", "audio/m4a", "audio/aac" -> "m4a"
            "audio/ogg", "application/ogg" -> "ogg"
            "audio/wav", "audio/x-wav" -> "wav"
            else -> "mp3"
        }
    }

    companion object {
        val isNativeLoaded: Boolean by lazy {
            runCatching {
                System.loadLibrary("armin_audio")
                true
            }.getOrElse { false }
        }

        @JvmStatic
        private external fun nativeAnalyzeFile(path: String): FloatArray?
    }
}
