package com.armin.music.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.armin.music.engine.QueueMode
import com.armin.music.playback.PlaybackState
import com.armin.music.ui.theme.MusicPalette
import com.armin.music.ui.theme.TrackArtwork
import java.util.Locale

@Composable
fun NowPlayingSheetContent(
    playback: PlaybackState,
    currentTrackUri: String?,
    isCurrentLiked: Boolean,
    onToggleLike: () -> Unit,
    onToggleRepeatOne: () -> Unit,
    onStartRadioFromCurrent: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
) {
    var showQueue by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val duration = playback.durationMs.coerceAtLeast(1L)
    val currentFraction = (playback.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    val displayedFraction = if (isDragging) dragFraction else currentFraction
    val displayedPositionMs = if (isDragging) {
        (dragFraction * duration).toLong()
    } else {
        playback.positionMs
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp)
            .padding(bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Subtle header row with mode name & Queue toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = when (playback.queueMode) {
                    QueueMode.LIBRARY -> "Playing from Library"
                    QueueMode.RADIO -> "Armin Radio"
                    QueueMode.MOOD_MIX -> "Mood Mix"
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (playback.queueMode != QueueMode.LIBRARY) {
                    MusicPalette.Accent
                } else {
                    MusicPalette.TextSecondary
                },
            )
            IconButton(onClick = { showQueue = !showQueue }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = "Toggle queue",
                    tint = if (showQueue) MusicPalette.Accent else MusicPalette.TextSecondary,
                )
            }
        }

        if (showQueue) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Up Next",
                style = MaterialTheme.typography.titleLarge,
                color = MusicPalette.TextPrimary,
                modifier = Modifier.align(Alignment.Start),
            )
            Spacer(modifier = Modifier.height(12.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(
                    items = playback.upcomingPreview,
                    key = { "${it.trackId}_${it.isCurrent}" },
                ) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (item.isCurrent) MusicPalette.SurfaceLow else MusicPalette.Canvas,
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (item.isCurrent) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = MusicPalette.Accent,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title.ifBlank { "Track ${item.trackId}" },
                                style = MaterialTheme.typography.titleSmall,
                                color = if (item.isCurrent) MusicPalette.Accent else MusicPalette.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = item.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = MusicPalette.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        } else {
            Spacer(modifier = Modifier.height(16.dp))

            // Large centered album artwork
            TrackArtwork(
                trackId = playback.currentTrackId,
                trackUri = currentTrackUri,
                cornerRadius = 20.dp,
                iconSize = 64.dp,
                modifier = Modifier.size(256.dp),
            )

            Spacer(modifier = Modifier.height(28.dp))

            // Title + Artist + Like heart
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = playback.title.ifBlank { "Unknown Track" },
                        style = MaterialTheme.typography.headlineSmall,
                        color = MusicPalette.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = listOf(playback.artist, playback.album)
                            .filter { it.isNotBlank() }
                            .joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MusicPalette.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(onClick = onToggleLike) {
                    Icon(
                        imageVector = if (isCurrentLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (isCurrentLiked) "Unlike" else "Like",
                        tint = if (isCurrentLiked) MusicPalette.Accent else MusicPalette.TextSecondary,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Smooth low-glare progress slider
            Slider(
                value = displayedFraction,
                onValueChange = { fraction ->
                    isDragging = true
                    dragFraction = fraction
                },
                onValueChangeFinished = {
                    onSeekTo((dragFraction * duration).toLong())
                    isDragging = false
                },
                colors = SliderDefaults.colors(
                    thumbColor = MusicPalette.Accent,
                    activeTrackColor = MusicPalette.Accent,
                    inactiveTrackColor = MusicPalette.SurfaceHigh,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatPlaybackDuration(displayedPositionMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MusicPalette.TextSecondary,
                )
                Text(
                    text = formatPlaybackDuration(playback.durationMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MusicPalette.TextSecondary,
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Spacious music transport controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                IconButton(onClick = onToggleRepeatOne) {
                    Icon(
                        imageVector = Icons.Rounded.RepeatOne,
                        contentDescription = "Repeat one",
                        tint = if (playback.repeatOneEnabled) {
                            MusicPalette.Accent
                        } else {
                            MusicPalette.TextMuted
                        },
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(
                    onClick = onSkipPrevious,
                    enabled = playback.hasPrevious,
                    modifier = Modifier.size(52.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "Previous",
                        tint = if (playback.hasPrevious) MusicPalette.TextPrimary else MusicPalette.TextMuted,
                        modifier = Modifier.size(34.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(MusicPalette.TextPrimary)
                        .clickable(onClick = onTogglePlayPause),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playback.isPlaying) "Pause" else "Play",
                        tint = MusicPalette.Canvas,
                        modifier = Modifier.size(36.dp),
                    )
                }
                IconButton(
                    onClick = onSkipNext,
                    enabled = playback.hasNext,
                    modifier = Modifier.size(52.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next",
                        tint = if (playback.hasNext) MusicPalette.TextPrimary else MusicPalette.TextMuted,
                        modifier = Modifier.size(34.dp),
                    )
                }
                IconButton(onClick = onStartRadioFromCurrent) {
                    Icon(
                        imageVector = Icons.Rounded.Radio,
                        contentDescription = "Start radio from this song",
                        tint = if (playback.queueMode == QueueMode.RADIO) {
                            MusicPalette.Accent
                        } else {
                            MusicPalette.TextMuted
                        },
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}

fun formatPlaybackDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}
