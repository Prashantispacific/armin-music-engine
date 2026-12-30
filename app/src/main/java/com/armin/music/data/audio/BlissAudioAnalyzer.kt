package com.armin.music.data.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.webkit.MimeTypeMap
import com.armin.music.data.db.TrackEntity
import com.armin.music.engine.VectorMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

class BlissAudioAnalyzer(
    private val context: Context,
) : AudioAnalyzer {
    override val featureVersion: Int = TrackEntity.FEATURE_VERSION_BLISS

    override suspend fun analyze(track: TrackEntity): AudioAnalysisResult? = withContext(Dispatchers.IO) {
        if (!isNativeLoaded) return@withContext null

        val uri = runCatching { Uri.parse(track.uri) }.getOrNull() ?: return@withContext null
        cleanupStaleTempFiles()
        val extension = resolveExtension(uri)
        val tempFile = File.createTempFile("armin_bliss_${track.id}_", ".$extension", context.cacheDir)
        var wavFile: File? = null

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

            // Fast path: native symphonia decoding directly on the copied file.
            var rawVector = nativeAnalyzeFile(tempFile.absolutePath)

            // Fallback path: files with giant ID3 tags, corrupt container headers, or exotic codecs
            // decode reliably through Android's MediaExtractor + MediaCodec into clean 16-bit PCM WAV.
            if (rawVector == null && context.cacheDir.usableSpace >= MIN_FREE_SPACE_FOR_WAV_BYTES) {
                wavFile = File.createTempFile("armin_bliss_wav_${track.id}_", ".wav", context.cacheDir)
                if (runCatching { decodeToPcmWav(tempFile, wavFile) }.getOrDefault(false)) {
                    rawVector = nativeAnalyzeFile(wavFile.absolutePath)
                }
            }

            val normalized = rawVector?.let { VectorMath.l2NormalizeOrNull(it) }
                ?: return@withContext null

            AudioAnalysisResult(
                featureVersion = featureVersion,
                vector = normalized,
            )
        } finally {
            tempFile.delete()
            wavFile?.delete()
        }
    }

    private fun decodeToPcmWav(sourceFile: File, wavFile: File): Boolean {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(sourceFile.absolutePath)
            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = index
                    inputFormat = format
                    break
                }
            }
            if (audioTrackIndex < 0 || inputFormat == null) return false

            extractor.selectTrack(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return false
            var sampleRate = inputFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 44_100)
            var channelCount = inputFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 1)
            var pcmEncoding = inputFormat.getIntegerOrDefault(
                MediaFormat.KEY_PCM_ENCODING,
                AudioFormat.ENCODING_PCM_16BIT,
            )

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var totalPcmBytes = 0L
            var inputDone = false
            var outputDone = false
            var tryAgainCount = 0
            val deadlineMs = System.currentTimeMillis() + DECODE_TIMEOUT_MS
            var floatScratch = FloatArray(0)
            var pcmByteScratch = ByteArray(0)

            BufferedOutputStream(FileOutputStream(wavFile), 32 * 1024).use { out ->
                out.write(ByteArray(WAV_HEADER_SIZE))

                while (!outputDone && System.currentTimeMillis() < deadlineMs) {
                    if (!inputDone) {
                        val inputIndex = codec.dequeueInputBuffer(CODEC_POLL_US)
                        if (inputIndex >= 0) {
                            val inputBuffer = codec.getInputBuffer(inputIndex)
                            if (inputBuffer != null) {
                                val sampleSize = extractor.readSampleData(inputBuffer, 0)
                                if (sampleSize < 0) {
                                    codec.queueInputBuffer(
                                        inputIndex,
                                        0,
                                        0,
                                        0L,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                    )
                                    inputDone = true
                                } else {
                                    codec.queueInputBuffer(
                                        inputIndex,
                                        0,
                                        sampleSize,
                                        extractor.sampleTime.coerceAtLeast(0L),
                                        0,
                                    )
                                    extractor.advance()
                                }
                            }
                        }
                    }

                    val outputIndex = codec.dequeueOutputBuffer(bufferInfo, CODEC_POLL_US)
                    when {
                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFormat = codec.outputFormat
                            sampleRate = outFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                            channelCount = outFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channelCount)
                            pcmEncoding = outFormat.getIntegerOrDefault(
                                MediaFormat.KEY_PCM_ENCODING,
                                AudioFormat.ENCODING_PCM_16BIT,
                            )
                        }

                        outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (inputDone && ++tryAgainCount > MAX_EOS_TRY_AGAIN) {
                                outputDone = true
                            }
                        }

                        outputIndex >= 0 -> {
                            tryAgainCount = 0
                            val outputBuffer = codec.getOutputBuffer(outputIndex)
                            if (outputBuffer != null && bufferInfo.size > 0) {
                                val slice = outputBuffer.duplicate().apply {
                                    position(bufferInfo.offset)
                                    limit(bufferInfo.offset + bufferInfo.size)
                                    order(ByteOrder.LITTLE_ENDIAN)
                                }

                                if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                    val sampleCount = bufferInfo.size / 4
                                    if (floatScratch.size < sampleCount) floatScratch = FloatArray(sampleCount)
                                    if (pcmByteScratch.size < sampleCount * 2) pcmByteScratch = ByteArray(sampleCount * 2)
                                    slice.asFloatBuffer().get(floatScratch, 0, sampleCount)
                                    var outPos = 0
                                    for (i in 0 until sampleCount) {
                                        val s = (floatScratch[i].coerceIn(-1f, 1f) * 32767f)
                                            .toInt()
                                            .coerceIn(-32768, 32767)
                                        pcmByteScratch[outPos++] = (s and 0xFF).toByte()
                                        pcmByteScratch[outPos++] = ((s ushr 8) and 0xFF).toByte()
                                    }
                                    out.write(pcmByteScratch, 0, sampleCount * 2)
                                    totalPcmBytes += sampleCount * 2L
                                } else {
                                    if (pcmByteScratch.size < bufferInfo.size) {
                                        pcmByteScratch = ByteArray(bufferInfo.size)
                                    }
                                    slice.get(pcmByteScratch, 0, bufferInfo.size)
                                    out.write(pcmByteScratch, 0, bufferInfo.size)
                                    totalPcmBytes += bufferInfo.size.toLong()
                                }
                            }
                            codec.releaseOutputBuffer(outputIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
            }

            if (totalPcmBytes <= 0L || totalPcmBytes > Int.MAX_VALUE - WAV_HEADER_SIZE) {
                return false
            }
            writeWavHeader(
                wavFile = wavFile,
                totalPcmBytes = totalPcmBytes.toInt(),
                sampleRate = sampleRate.coerceAtLeast(8_000),
                channelCount = channelCount.coerceIn(1, 8),
            )
            return true
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun writeWavHeader(
        wavFile: File,
        totalPcmBytes: Int,
        sampleRate: Int,
        channelCount: Int,
    ) {
        val byteRate = sampleRate * channelCount * 2
        val blockAlign = (channelCount * 2).toShort()
        val header = ByteBuffer.allocate(WAV_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalPcmBytes + 36)
            put("WAVEfmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1.toShort())
            putShort(channelCount.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign)
            putShort(16.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(totalPcmBytes)
        }.array()

        RandomAccessFile(wavFile, "rw").use { raf ->
            raf.seek(0L)
            raf.write(header)
        }
    }

    private fun MediaFormat.getIntegerOrDefault(key: String, default: Int): Int {
        return if (containsKey(key)) getInteger(key) else default
    }

    private fun cleanupStaleTempFiles() {
        val cutoff = System.currentTimeMillis() - STALE_TEMP_AGE_MS
        context.cacheDir.listFiles { file ->
            file.isFile &&
                file.name.startsWith("armin_bliss_") &&
                file.lastModified() < cutoff
        }?.forEach { it.delete() }
    }

    private fun resolveExtension(uri: Uri): String {
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val fromMime = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }?.lowercase()
        if (!fromMime.isNullOrBlank()) {
            return when (fromMime) {
                "mpga" -> "mp3"
                "x-flac" -> "flac"
                else -> fromMime
            }
        }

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
        private const val STALE_TEMP_AGE_MS = 10L * 60L * 1000L
        private const val MIN_FREE_SPACE_FOR_WAV_BYTES = 128L * 1024L * 1024L
        private const val WAV_HEADER_SIZE = 44
        private const val CODEC_POLL_US = 10_000L
        private const val MAX_EOS_TRY_AGAIN = 200
        private const val DECODE_TIMEOUT_MS = 60_000L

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
