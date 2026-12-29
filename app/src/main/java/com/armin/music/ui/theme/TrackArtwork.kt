package com.armin.music.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.armin.music.R
import com.armin.music.data.youtube.YouTubeMetadataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

@Immutable
data class ArtworkResult(
    val bitmap: ImageBitmap? = null,
    val tintColor: Color? = null,
)

private object AlbumArtCache {
    private val cache = LruCache<Long, ArtworkResult>(64)

    fun get(trackId: Long): ArtworkResult? = cache.get(trackId)

    fun put(trackId: Long, result: ArtworkResult) {
        cache.put(trackId, result)
    }
}

private val FallbackTones = listOf(
    Color(0xFF282828) to Color(0xFF1A1A1A),
    Color(0xFF2E2722) to Color(0xFF1B1816),
    Color(0xFF202D29) to Color(0xFF161D1B),
    Color(0xFF292431) to Color(0xFF19171E),
    Color(0xFF252932) to Color(0xFF17191E),
)

@Composable
fun rememberTrackArtwork(
    trackId: Long?,
    trackUri: String?,
): ArtworkResult {
    val context = LocalContext.current
    val cached = trackId?.let { AlbumArtCache.get(it) }
    val artworkState = remember(trackId, trackUri) {
        mutableStateOf(cached ?: ArtworkResult())
    }

    LaunchedEffect(trackId, trackUri) {
        if (trackId == null || trackUri.isNullOrBlank()) {
            artworkState.value = ArtworkResult()
            return@LaunchedEffect
        }
        val existing = AlbumArtCache.get(trackId)
        if (existing != null) {
            artworkState.value = existing
            return@LaunchedEffect
        }
        val loaded = loadEmbeddedArtwork(context, trackId, trackUri)
        AlbumArtCache.put(trackId, loaded)
        artworkState.value = loaded
    }

    return artworkState.value
}

@Composable
fun TrackArtwork(
    trackId: Long?,
    trackUri: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 6.dp,
    iconSize: Dp = 22.dp,
) {
    val artworkResult = rememberTrackArtwork(trackId = trackId, trackUri = trackUri)
    val toneIndex = abs((trackId ?: 0L).toInt()) % FallbackTones.size
    val (topColor, bottomColor) = FallbackTones[toneIndex]

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(Brush.verticalGradient(listOf(topColor, bottomColor))),
        contentAlignment = Alignment.Center,
    ) {
        if (artworkResult.bitmap != null) {
            Image(
                bitmap = artworkResult.bitmap,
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
): ArtworkResult = withContext(Dispatchers.IO) {
    val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return@withContext ArtworkResult()

    val bitmap: Bitmap? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        runCatching {
            context.contentResolver.loadThumbnail(uri, Size(320, 320), null)
        }.getOrNull()
    } else {
        null
    } ?: decodeRetrieverBitmap(context, uri)
        ?: decodeCachedYouTubeArt(context, trackId)

    if (bitmap == null) {
        return@withContext ArtworkResult()
    }

    val tint = extractMutedDominantColor(bitmap)
    ArtworkResult(bitmap = bitmap.asImageBitmap(), tintColor = tint)
}

private fun decodeCachedYouTubeArt(context: Context, trackId: Long): Bitmap? {
    val file: File = YouTubeMetadataStore(context).artworkFile(trackId)
    if (!file.isFile || file.length() == 0L) return null
    return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
}

private fun decodeRetrieverBitmap(context: Context, uri: Uri): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        val bytes = retriever.embeddedPicture ?: return null
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (_: Throwable) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

@Composable
fun ArminBrandMark(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
) {
    val cornerRadius = (size.value * 0.28f).dp
    Image(
        painter = painterResource(id = R.drawable.ic_armin_mark),
        contentDescription = "Armin logo",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .border(1.dp, MusicPalette.SubtleStroke, RoundedCornerShape(cornerRadius)),
    )
}

/**
 * Samples a grid of pixels to produce a rich, dark-safe backdrop tint for Now Playing & MiniPlayer.
 */
private fun extractMutedDominantColor(bitmap: Bitmap): Color {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return MusicPalette.Surface

    var rSum = 0L
    var gSum = 0L
    var bSum = 0L
    var count = 0L
    val stepX = (w / 10).coerceAtLeast(1)
    val stepY = (h / 10).coerceAtLeast(1)

    for (y in stepY until h step stepY) {
        for (x in stepX until w step stepX) {
            val px = bitmap.getPixel(x, y)
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            // Skip near-black and near-white pixels so vibrant artwork tones win
            val maxC = maxOf(r, g, b)
            val minC = minOf(r, g, b)
            if (maxC > 35 && minC < 225) {
                val weight = (maxC - minC) / 16 + 1
                rSum += r * weight
                gSum += g * weight
                bSum += b * weight
                count += weight
            }
        }
    }

    if (count == 0L) return MusicPalette.Surface
    val r = (rSum / count).toInt().coerceIn(28, 170)
    val g = (gSum / count).toInt().coerceIn(28, 170)
    val b = (bSum / count).toInt().coerceIn(28, 170)
    return Color(red = r / 255f, green = g / 255f, blue = b / 255f)
}
