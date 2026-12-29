package com.armin.music.data.youtube

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.coroutines.CoroutineContext

data class YouTubeImportProgress(
    val completed: Int,
    val total: Int,
    val currentTitle: String,
    val itemFraction: Float = 0f,
)

data class YouTubeImportSummary(
    val downloadedCount: Int,
    val skippedCount: Int,
    val failedCount: Int,
    val lastTitle: String?,
)

class YouTubeAudioExtractor(
    private val context: Context,
    private val metadataStore: YouTubeMetadataStore = YouTubeMetadataStore(context),
) {
    private val downloader = OkHttpDownloader()

    @Synchronized
    private fun ensureInitialized() {
        if (!initialized) {
            NewPipe.init(downloader)
            initialized = true
        }
    }

    suspend fun downloadAudioFromUrl(
        rawUrlOrText: String,
        onProgress: (YouTubeImportProgress) -> Unit = {},
    ): YouTubeImportSummary = withContext(Dispatchers.IO) {
        val cleanUrl = extractUrl(rawUrlOrText)
            ?: throw IllegalArgumentException("No valid URL found")

        val ctx = currentCoroutineContext()
        ctx.ensureActive()
        ensureInitialized()

        val youtube = ServiceList.YouTube
        val linkType = runCatching { youtube.getLinkTypeByUrl(cleanUrl) }
            .getOrDefault(StreamingService.LinkType.NONE)

        when (linkType) {
            StreamingService.LinkType.PLAYLIST -> {
                downloadPlaylist(cleanUrl, ctx, onProgress)
            }
            else -> {
                onProgress(YouTubeImportProgress(0, 1, "Fetching track info...", 0.05f))
                val info = StreamInfo.getInfo(youtube, cleanUrl)
                ctx.ensureActive()
                onProgress(YouTubeImportProgress(0, 1, info.name, 0.10f))
                val saved = downloadSingleStreamInfo(info, albumName = "YouTube", ctx = ctx) { frac ->
                    onProgress(
                        YouTubeImportProgress(
                            completed = 0,
                            total = 1,
                            currentTitle = info.name,
                            itemFraction = 0.10f + frac * 0.90f,
                        ),
                    )
                }
                onProgress(YouTubeImportProgress(1, 1, info.name, 1f))
                YouTubeImportSummary(
                    downloadedCount = if (saved) 1 else 0,
                    skippedCount = if (saved) 0 else 1,
                    failedCount = 0,
                    lastTitle = info.name,
                )
            }
        }
    }

    private fun downloadPlaylist(
        playlistUrl: String,
        ctx: CoroutineContext,
        onProgress: (YouTubeImportProgress) -> Unit,
    ): YouTubeImportSummary {
        val youtube = ServiceList.YouTube
        onProgress(YouTubeImportProgress(0, 1, "Loading playlist...", 0.05f))
        ctx.ensureActive()
        val playlist = PlaylistInfo.getInfo(youtube, playlistUrl)

        val items = ArrayList<StreamInfoItem>()
        items.addAll(playlist.relatedItems.filterIsInstance<StreamInfoItem>())

        var nextPage = playlist.nextPage
        var pageCount = 0
        while (nextPage != null && items.size < MAX_PLAYLIST_ITEMS && pageCount < MAX_PLAYLIST_PAGES) {
            ctx.ensureActive()
            val more = PlaylistInfo.getMoreItems(youtube, playlistUrl, nextPage)
            val newItems = more.items.filterIsInstance<StreamInfoItem>()
            if (newItems.isEmpty()) break
            items.addAll(newItems)
            if (more.nextPage == nextPage) break
            nextPage = more.nextPage
            pageCount++
        }

        val capped = items.distinctBy { it.url }.take(MAX_PLAYLIST_ITEMS)
        if (capped.isEmpty()) {
            throw IllegalStateException("Playlist contains no downloadable tracks")
        }

        var downloaded = 0
        var skipped = 0
        var failed = 0
        var lastTitle: String? = null
        val albumTitle = playlist.name.takeIf { it.isNotBlank() } ?: "YouTube Playlist"

        capped.forEachIndexed { index, item ->
            ctx.ensureActive()
            val label = item.name.ifBlank { "Track ${index + 1}" }
            onProgress(YouTubeImportProgress(index, capped.size, label, 0.05f))
            val result = runCatching {
                val streamInfo = StreamInfo.getInfo(youtube, item.url)
                ctx.ensureActive()
                downloadSingleStreamInfo(streamInfo, albumName = albumTitle, ctx = ctx) { frac ->
                    onProgress(
                        YouTubeImportProgress(
                            completed = index,
                            total = capped.size,
                            currentTitle = label,
                            itemFraction = frac,
                        ),
                    )
                }
            }
            ctx.ensureActive()
            result.onSuccess { wasSaved ->
                if (wasSaved) {
                    downloaded++
                    lastTitle = label
                } else {
                    skipped++
                }
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                failed++
            }
            onProgress(YouTubeImportProgress(index + 1, capped.size, label, 1f))
        }

        if (downloaded == 0 && skipped == 0 && failed > 0) {
            throw IllegalStateException("Failed to extract audio from playlist tracks")
        }

        return YouTubeImportSummary(
            downloadedCount = downloaded,
            skippedCount = skipped,
            failedCount = failed,
            lastTitle = lastTitle,
        )
    }

    private fun downloadSingleStreamInfo(
        info: StreamInfo,
        albumName: String,
        ctx: CoroutineContext,
        onByteFraction: (Float) -> Unit,
    ): Boolean {
        val stream = selectBestAudioStream(info.audioStreams)
            ?: throw IllegalStateException("No progressive audio stream available for ${info.name}")

        val format = stream.format ?: MediaFormat.M4A
        val ext = when (format) {
            MediaFormat.M4A -> "m4a"
            MediaFormat.WEBMA, MediaFormat.WEBMA_OPUS -> "webm"
            MediaFormat.MP3 -> "mp3"
            else -> format.suffix?.takeIf { it.isNotBlank() } ?: "m4a"
        }
        val mimeType = when (ext) {
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "webm" -> "audio/webm"
            else -> format.mimeType ?: "audio/mp4"
        }

        val (rawTitle, rawArtist) = resolveCleanTitleAndArtist(
            rawName = info.name,
            rawUploader = info.uploaderName,
        )
        val safeFilename = sanitizeFilename("${rawTitle}_$rawArtist").take(96) + ".$ext"

        if (alreadyExistsInArminFolder(safeFilename)) {
            return false
        }

        val durationMs = (info.duration.coerceAtLeast(0L)) * 1000L
        val streamUrl = stream.content
        val thumbnailUrl = info.thumbnails
            .maxByOrNull { it.width * it.height }
            ?.url
        var resolvedTrackId: Long? = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, safeFilename)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/$ARMIN_SUBFOLDER")
                put(MediaStore.Audio.Media.TITLE, rawTitle)
                put(MediaStore.Audio.Media.ARTIST, rawArtist)
                put(MediaStore.Audio.Media.ALBUM, albumName)
                if (durationMs > 0L) {
                    put(MediaStore.Audio.Media.DURATION, durationMs)
                }
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }

            val resolver = context.contentResolver
            val itemUri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Failed to create MediaStore audio entry")
            resolvedTrackId = runCatching { ContentUris.parseId(itemUri) }.getOrNull()

            try {
                resolver.openOutputStream(itemUri)?.use { out ->
                    downloadChunked(streamUrl, out, ctx, onByteFraction)
                } ?: throw IOException("Unable to open MediaStore output stream")

                ctx.ensureActive()
                val publishValues = ContentValues().apply {
                    put(MediaStore.Audio.Media.IS_PENDING, 0)
                }
                resolver.update(itemUri, publishValues, null, null)
            } catch (t: Throwable) {
                resolver.delete(itemUri, null, null)
                throw t
            }
        } else {
            @Suppress("DEPRECATION")
            val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
            val targetDir = File(musicDir, ARMIN_SUBFOLDER).apply { mkdirs() }
            val targetFile = File(targetDir, safeFilename)
            try {
                targetFile.outputStream().use { out ->
                    downloadChunked(streamUrl, out, ctx, onByteFraction)
                }
                ctx.ensureActive()
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(targetFile.absolutePath),
                    arrayOf(mimeType),
                    null,
                )
            } catch (t: Throwable) {
                targetFile.delete()
                throw t
            }
        }

        metadataStore.save(
            trackId = resolvedTrackId,
            displayName = safeFilename,
            metadata = PulledTrackMetadata(
                title = rawTitle,
                artist = rawArtist,
                album = albumName,
                durationMs = durationMs,
            ),
        )
        if (resolvedTrackId != null && !thumbnailUrl.isNullOrBlank()) {
            downloadThumbnailQuietly(thumbnailUrl, metadataStore.artworkFile(resolvedTrackId))
        }
        return true
    }

    private fun downloadThumbnailQuietly(thumbnailUrl: String, targetFile: File) {
        runCatching {
            val request = Request.Builder()
                .url(thumbnailUrl)
                .header("User-Agent", OkHttpDownloader.USER_AGENT)
                .build()
            downloader.client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val bytes = response.body?.bytes()
                    if (bytes != null && bytes.isNotEmpty()) {
                        targetFile.parentFile?.mkdirs()
                        targetFile.writeBytes(bytes)
                    }
                }
            }
        }
    }

    /**
     * Downloads using 512 KB HTTP Range chunks so YouTube googlevideo.com does not throttle/stall
     * single unchunked connections, while checking coroutine cancellation on every read.
     */
    private fun downloadChunked(
        streamUrl: String,
        out: OutputStream,
        ctx: CoroutineContext,
        onByteFraction: (Float) -> Unit,
    ) {
        val job = ctx[Job]
        var offset = 0L
        var totalBytes = -1L

        while (true) {
            ctx.ensureActive()
            val end = if (totalBytes > 0L) {
                minOf(offset + DOWNLOAD_CHUNK_BYTES - 1L, totalBytes - 1L)
            } else {
                offset + DOWNLOAD_CHUNK_BYTES - 1L
            }
            if (totalBytes > 0L && offset >= totalBytes) break

            val request = Request.Builder()
                .url(streamUrl)
                .header("User-Agent", OkHttpDownloader.USER_AGENT)
                .header("Range", "bytes=$offset-$end")
                .build()

            val call: Call = downloader.client.newCall(request)
            val handle = job?.invokeOnCompletion { call.cancel() }
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful && response.code != 206) {
                        throw IOException("Audio download failed with HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IOException("Empty audio response body")

                    if (response.code == 206) {
                        if (totalBytes <= 0L) {
                            totalBytes = parseTotalFromContentRange(response.header("Content-Range"))
                        }
                        val written = copyStreamCancellable(
                            input = body.byteStream(),
                            out = out,
                            ctx = ctx,
                            baseOffset = offset,
                            totalBytes = totalBytes,
                            onByteFraction = onByteFraction,
                        )
                        offset += written
                        if (written == 0L || (totalBytes > 0L && offset >= totalBytes) || written < DOWNLOAD_CHUNK_BYTES) {
                            if (totalBytes <= 0L && written < DOWNLOAD_CHUNK_BYTES) return
                            if (totalBytes > 0L && offset >= totalBytes) return
                            if (written == 0L) return
                        }
                    } else {
                        // Server ignored Range and returned 200 OK full stream
                        val fullLen = body.contentLength()
                        copyStreamCancellable(
                            input = body.byteStream(),
                            out = out,
                            ctx = ctx,
                            baseOffset = 0L,
                            totalBytes = fullLen,
                            onByteFraction = onByteFraction,
                        )
                        return
                    }
                }
            } finally {
                handle?.dispose()
            }
        }
    }

    private fun copyStreamCancellable(
        input: InputStream,
        out: OutputStream,
        ctx: CoroutineContext,
        baseOffset: Long,
        totalBytes: Long,
        onByteFraction: (Float) -> Unit,
    ): Long {
        val buffer = ByteArray(32 * 1024)
        var copied = 0L
        var lastReportedPercent = -1
        input.use { stream ->
            while (true) {
                ctx.ensureActive()
                val read = stream.read(buffer)
                if (read == -1) break
                out.write(buffer, 0, read)
                copied += read
                if (totalBytes > 0L) {
                    val pct = (((baseOffset + copied).toFloat() / totalBytes.toFloat()) * 100f)
                        .toInt()
                        .coerceIn(0, 100)
                    if (pct != lastReportedPercent && (pct - lastReportedPercent >= 2 || pct == 100)) {
                        lastReportedPercent = pct
                        onByteFraction((pct / 100f).coerceIn(0f, 1f))
                    }
                }
            }
        }
        return copied
    }

    private fun parseTotalFromContentRange(header: String?): Long {
        if (header.isNullOrBlank()) return -1L
        val slashIdx = header.lastIndexOf('/')
        if (slashIdx < 0 || slashIdx + 1 >= header.length) return -1L
        return header.substring(slashIdx + 1).trim().toLongOrNull() ?: -1L
    }

    private fun alreadyExistsInArminFolder(filename: String): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val projection = arrayOf(MediaStore.Audio.Media._ID)
            val selection = "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND " +
                "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
            val args = arrayOf(filename, "%$ARMIN_SUBFOLDER%")
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                null,
            )?.use { cursor ->
                return cursor.count > 0
            }
            return false
        } else {
            @Suppress("DEPRECATION")
            val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
            return File(File(musicDir, ARMIN_SUBFOLDER), filename).exists()
        }
    }

    internal fun selectBestAudioStream(streams: List<AudioStream>): AudioStream? {
        val progressive = streams.filter {
            it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                it.isUrl &&
                it.content.isNotBlank()
        }
        val usable = progressive.ifEmpty {
            streams.filter { it.isUrl && it.content.isNotBlank() }
        }
        if (usable.isEmpty()) return null

        // Prefer M4A (AAC) first because MediaStore, ExoPlayer, and bliss-rs Symphonia all decode it reliably
        val m4a = usable
            .filter { it.format == MediaFormat.M4A }
            .maxByOrNull { it.averageBitrate }
        if (m4a != null) return m4a

        return usable.maxByOrNull { it.averageBitrate }
    }

    companion object {
        const val ARMIN_SUBFOLDER = "Armin"
        const val MAX_PLAYLIST_ITEMS = 50
        private const val MAX_PLAYLIST_PAGES = 5
        private const val DOWNLOAD_CHUNK_BYTES = 512L * 1024L
        private val URL_REGEX = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

        @Volatile
        private var initialized = false

        fun extractUrl(rawText: String?): String? {
            if (rawText.isNullOrBlank()) return null
            val match = URL_REGEX.find(rawText.trim()) ?: return null
            return match.value.trimEnd('.', ',', ')', ']', ';')
        }

        internal fun resolveCleanTitleAndArtist(
            rawName: String?,
            rawUploader: String?,
        ): Pair<String, String> {
            val cleanName = rawName.orEmpty().trim().ifBlank { "YouTube Track" }
            val cleanUploader = rawUploader.orEmpty()
                .removeSuffix(" - Topic")
                .removeSuffix("- Topic")
                .trim()
            val dashSplit = cleanName.split(" - ", limit = 2)
            return if (dashSplit.size == 2 &&
                dashSplit[0].trim().length in 2..40 &&
                dashSplit[1].trim().isNotEmpty() &&
                (cleanUploader.isEmpty() || cleanUploader.contains("Official", ignoreCase = true) ||
                    cleanUploader.contains("VEVO", ignoreCase = true) ||
                    cleanUploader.contains("Music", ignoreCase = true) ||
                    cleanUploader.contains("Records", ignoreCase = true))
            ) {
                dashSplit[1].trim() to dashSplit[0].trim()
            } else {
                cleanName to cleanUploader.ifBlank { "Unknown Artist" }
            }
        }

        internal fun sanitizeFilename(name: String): String {
            return name
                .replace(Regex("""[\\/:*?"<>|]"""), "_")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .ifBlank { "armin_track" }
        }
    }
}
