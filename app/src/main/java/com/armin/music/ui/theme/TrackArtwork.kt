package com.armin.music.ui.theme

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

private object AlbumArtCache {
    private val cache = LruCache<Long, ImageBitmap>(64)

    fun get(trackId: Long): ImageBitmap? = cache.get(trackId)

    fun put(trackId: Long, bitmap: ImageBitmap) {
        cache.put(trackId, bitmap)
    }
}

private val FallbackTones = listOf(
    Color(0xFF2B2D36) to Color(0xFF1D1F25),
    Color(0xFF332B24) to Color(0xFF201C18),
    Color(0xFF26302E) to Color(0xFF19201F),
    Color(0xFF2F2833) to Color(0xFF1E1A21),
    Color(0xFF2D2E25) to Color(0xFF1C1D18),
)

@Composable
fun TrackArtwork(
    trackId: Long?,
    trackUri: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp,
    iconSize: Dp = 22.dp,
) {
    val context = LocalContext.current
    val cached = trackId?.let { AlbumArtCache.get(it) }

    val artwork = produceState<ImageBitmap?>(initialValue = cached, key1 = trackId, key2 = trackUri) {
        if (trackId == null || trackUri.isNullOrBlank()) {
            value = null
            return@produceState
        }
        val existing = AlbumArtCache.get(trackId)
        if (existing != null) {
            value = existing
            return@produceState
        }
        val loaded = loadEmbeddedArtwork(context, trackId, trackUri)
        if (loaded != null) {
            AlbumArtCache.put(trackId, loaded)
        }
        value = loaded
    }.value

    val toneIndex = abs((trackId ?: 0L).toInt()) % FallbackTones.size
    val (topColor, bottomColor) = FallbackTones[toneIndex]

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(Brush.verticalGradient(listOf(topColor, bottomColor))),
        contentAlignment = Alignment.Center,
    ) {
        if (artwork != null) {
            Image(
                bitmap = artwork,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = MusicPalette.TextMuted,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

private suspend fun loadEmbeddedArtwork(
    context: Context,
    trackId: Long,
    uriString: String,
): ImageBitmap? = withContext(Dispatchers.IO) {
    val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return@withContext null

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val thumb = runCatching {
            context.contentResolver.loadThumbnail(uri, Size(320, 320), null)
        }.getOrNull()
        if (thumb != null) {
            return@withContext thumb.asImageBitmap()
        }
    }

    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        val bytes = retriever.embeddedPicture ?: return@withContext null
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    } catch (_: Throwable) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}
