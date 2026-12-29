package com.armin.music.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.sharp.Favorite
import androidx.compose.material.icons.sharp.FavoriteBorder
import androidx.compose.material.icons.sharp.Pause
import androidx.compose.material.icons.sharp.PlayArrow
import androidx.compose.material.icons.sharp.RepeatOne
import androidx.compose.material.icons.sharp.SkipNext
import androidx.compose.material.icons.sharp.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.armin.music.engine.QueueMode
import com.armin.music.playback.PlaybackState
import com.armin.music.ui.theme.ArminColors
import com.armin.music.ui.theme.ArminStamp
import com.armin.music.ui.theme.EditorialSectionHeader
import com.armin.music.ui.theme.FlatConsoleButton
import com.armin.music.ui.theme.WaveformScrubber
import java.util.Locale

@Composable
fun NowPlayingSheetContent(
    playback: PlaybackState,
    isCurrentLiked: Boolean,
    onToggleLike: () -> Unit,
    onToggleRepeatOne: () -> Unit,
    onStartRadioFromCurrent: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
) {
    val duration = playback.durationMs.coerceAtLeast(1L)
    val fraction = (playback.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ArminColors.BgCanvas)
            .navigationBarsPadding()
            .padding(horizontal = 24.dp)
            .padding(top = 8.dp, bottom = 24.dp),
    ) {
        // Top status bar: active engine stamp + tabular queue position
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ArminStamp(
                text = when (playback.queueMode) {
                    QueueMode.LIBRARY -> "LIBRARY"
                    QueueMode.RADIO -> "ARMIN RADIO"
                    QueueMode.MOOD_MIX -> "MOOD MIX"
                },
                active = playback.queueMode != QueueMode.LIBRARY,
            )
            if (playback.queueSize > 0 && playback.currentQueueIndex >= 0) {
                Text(
                    text = String.format(
                        Locale.US,
                        "%02d / %02d",
                        playback.currentQueueIndex + 1,
                        playback.queueSize,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = ArminColors.TextSand,
                )
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        // Left-aligned editorial track spotlight
        Text(
            text = playback.title.ifBlank { "Unknown Track" },
            style = MaterialTheme.typography.headlineSmall,
            color = ArminColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = listOf(playback.artist, playback.album)
                .filter { it.isNotBlank() }
                .joinToString(" — ")
                .lowercase(),
            style = MaterialTheme.typography.bodyMedium,
            color = ArminColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(modifier = Modifier.height(24.dp))

        // Technical monochrome waveform scrubber + tabular timecodes
        WaveformScrubber(
            fraction = fraction,
            seedId = playback.currentTrackId ?: 0L,
            onSeekFraction = { target ->
                onSeekTo((target * duration).toLong())
            },
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatPlaybackDuration(playback.positionMs),
                style = MaterialTheme.typography.labelMedium,
                color = ArminColors.TextSand,
            )
            Text(
                text = formatPlaybackDuration(playback.durationMs),
                style = MaterialTheme.typography.labelMedium,
                color = ArminColors.TextSecondary,
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        // Flat transport console row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(
                onClick = onToggleRepeatOne,
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    imageVector = Icons.Sharp.RepeatOne,
                    contentDescription = "Toggle repeat one",
                    tint = if (playback.repeatOneEnabled) {
                        ArminColors.AccentBright
                    } else {
                        ArminColors.TextMuted
                    },
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(
                onClick = onSkipPrevious,
                enabled = playback.hasPrevious,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Sharp.SkipPrevious,
                    contentDescription = "Previous track",
                    tint = if (playback.hasPrevious) ArminColors.TextPrimary else ArminColors.TextMuted,
                    modifier = Modifier.size(28.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(width = 72.dp, height = 52.dp)
                    .background(ArminColors.AccentPrimary)
                    .clickable(onClick = onTogglePlayPause),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (playback.isPlaying) Icons.Sharp.Pause else Icons.Sharp.PlayArrow,
                    contentDescription = if (playback.isPlaying) "Pause" else "Play",
                    tint = ArminColors.TextOnAccent,
                    modifier = Modifier.size(30.dp),
                )
            }
            IconButton(
                onClick = onSkipNext,
                enabled = playback.hasNext,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Sharp.SkipNext,
                    contentDescription = "Next track",
                    tint = if (playback.hasNext) ArminColors.TextPrimary else ArminColors.TextMuted,
                    modifier = Modifier.size(28.dp),
                )
            }
            IconButton(
                onClick = onToggleLike,
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    imageVector = if (isCurrentLiked) Icons.Sharp.Favorite else Icons.Sharp.FavoriteBorder,
                    contentDescription = if (isCurrentLiked) "Unlike track" else "Like track",
                    tint = if (isCurrentLiked) ArminColors.AccentPrimary else ArminColors.TextMuted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        if (playback.queueMode == QueueMode.LIBRARY) {
            Spacer(modifier = Modifier.height(18.dp))
            FlatConsoleButton(
                label = "▸ SEED RADIO FROM TRACK",
                onClick = onStartRadioFromCurrent,
                emphasized = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (playback.upcomingPreview.isNotEmpty()) {
            Spacer(modifier = Modifier.height(26.dp))
            EditorialSectionHeader(
                title = "Up Next",
                count = String.format(Locale.US, "%02d", playback.upcomingPreview.size),
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp),
            ) {
                itemsIndexed(
                    items = playback.upcomingPreview,
                    key = { _, item -> "${item.trackId}_${item.isCurrent}" },
                ) { index, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (item.isCurrent) {
                                    Modifier
                                        .background(ArminColors.BgSurface)
                                        .border(1.dp, ArminColors.BorderSubtle)
                                } else {
                                    Modifier
                                },
                            )
                            .padding(vertical = 8.dp, horizontal = if (item.isCurrent) 10.dp else 0.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (item.isCurrent) "▸" else String.format(Locale.US, "%02d", index + 1),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (item.isCurrent) ArminColors.AccentPrimary else ArminColors.TextMuted,
                            modifier = Modifier.width(26.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title.ifBlank { "Track ${item.trackId}" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (item.isCurrent) ArminColors.AccentBright else ArminColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = item.artist.lowercase(),
                                style = MaterialTheme.typography.bodySmall,
                                color = ArminColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

fun formatPlaybackDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}
