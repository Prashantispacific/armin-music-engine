package com.armin.music.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.armin.music.data.db.TrackEntity
import com.armin.music.engine.QueueMode
import com.armin.music.engine.TrackPlayReason
import com.armin.music.playback.PlaybackState
import com.armin.music.ui.theme.MusicPalette
import com.armin.music.ui.theme.TrackArtwork
import com.armin.music.ui.theme.rememberTrackArtwork
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun NowPlayingSheetContent(
    playback: PlaybackState,
    currentTrack: TrackEntity?,
    currentTrackUri: String?,
    isCurrentLiked: Boolean,
    onDismiss: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleRepeatOne: () -> Unit,
    onStartRadioFromCurrent: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onPlayQueueItem: (Int) -> Unit,
) {
    var showQueue by remember { mutableStateOf(false) }
    var showAlgoInfo by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    BackHandler(enabled = showQueue) {
        showQueue = false
    }

    val artworkResult = rememberTrackArtwork(
        trackId = playback.currentTrackId,
        trackUri = currentTrackUri,
    )
    val topTint = lerp(
        MusicPalette.Canvas,
        artworkResult.tintColor ?: MusicPalette.Surface,
        0.58f,
    )
    val midTint = lerp(MusicPalette.Canvas, topTint, 0.35f)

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
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to topTint,
                        0.55f to midTint,
                        1.0f to MusicPalette.Canvas,
                    ),
                ),
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        // Spotify-style top header: collapse chevron, centered source title, queue toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Collapse player",
                    tint = MusicPalette.TextPrimary,
                    modifier = Modifier.size(30.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = when (playback.queueMode) {
                        QueueMode.LIBRARY -> "PLAYING FROM LIBRARY"
                        QueueMode.RADIO -> "PLAYING RADIO"
                        QueueMode.MOOD_MIX -> "PLAYING MOOD MIX"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MusicPalette.TextSecondary,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = when (playback.queueMode) {
                        QueueMode.LIBRARY -> playback.album.ifBlank { "Local Tracks" }
                        QueueMode.RADIO -> "Armin Radio"
                        QueueMode.MOOD_MIX -> "For Right Now"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MusicPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }

            IconButton(
                onClick = { showQueue = !showQueue },
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = "Toggle queue",
                    tint = if (showQueue) MusicPalette.Accent else MusicPalette.TextPrimary,
                )
            }
        }

        if (showQueue) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Up Next",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MusicPalette.TextPrimary,
            )
            Spacer(modifier = Modifier.height(12.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(
                    items = playback.upcomingPreview,
                    key = { index, item -> "${index}_${item.trackId}" },
                ) { _, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (item.isCurrent) {
                                    MusicPalette.TextPrimary.copy(alpha = 0.08f)
                                } else {
                                    Color.Transparent
                                },
                            )
                            .clickable { onPlayQueueItem(item.queueIndex) }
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
            Spacer(modifier = Modifier.weight(0.55f))

            // Full-width square album cover
            TrackArtwork(
                trackId = playback.currentTrackId,
                trackUri = currentTrackUri,
                cornerRadius = 16.dp,
                iconSize = 84.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
            )

            Spacer(modifier = Modifier.weight(0.55f))

            // Track Title + Artist + Like heart toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = playback.title.ifBlank { "Unknown Track" },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MusicPalette.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = playback.artist.ifBlank { "Unknown Artist" },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MusicPalette.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = { showAlgoInfo = true },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = "Why this track",
                        tint = MusicPalette.TextSecondary,
                        modifier = Modifier.size(21.dp),
                    )
                }
                IconButton(onClick = onToggleLike) {
                    Icon(
                        imageVector = if (isCurrentLiked) {
                            Icons.Rounded.Favorite
                        } else {
                            Icons.Rounded.FavoriteBorder
                        },
                        contentDescription = if (isCurrentLiked) "Unlike" else "Like",
                        tint = if (isCurrentLiked) MusicPalette.Accent else MusicPalette.TextPrimary,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Slim Spotify-style seek bar + timestamps
            SpotifySeekBar(
                fraction = displayedFraction,
                isDragging = isDragging,
                onDragFraction = { fraction ->
                    isDragging = true
                    dragFraction = fraction
                },
                onCommitFraction = { fraction ->
                    onSeekTo((fraction * duration).toLong())
                    isDragging = false
                },
                onCancelDrag = {
                    isDragging = false
                },
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatPlaybackDuration(displayedPositionMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MusicPalette.TextSecondary,
                )
                Text(
                    text = formatPlaybackDuration(playback.durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MusicPalette.TextSecondary,
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Main transport controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(onClick = onToggleRepeatOne) {
                        Icon(
                            imageVector = Icons.Rounded.RepeatOne,
                            contentDescription = "Repeat one",
                            tint = if (playback.repeatOneEnabled) {
                                MusicPalette.Accent
                            } else {
                                MusicPalette.TextPrimary
                            },
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    ActiveDot(active = playback.repeatOneEnabled)
                }

                IconButton(
                    onClick = onSkipPrevious,
                    enabled = playback.hasPrevious,
                    modifier = Modifier.size(52.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "Previous",
                        tint = if (playback.hasPrevious) {
                            MusicPalette.TextPrimary
                        } else {
                            MusicPalette.TextMuted
                        },
                        modifier = Modifier.size(40.dp),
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
                        imageVector = if (playback.isPlaying) {
                            Icons.Rounded.Pause
                        } else {
                            Icons.Rounded.PlayArrow
                        },
                        contentDescription = if (playback.isPlaying) "Pause" else "Play",
                        tint = MusicPalette.AccentText,
                        modifier = Modifier.size(38.dp),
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
                        tint = if (playback.hasNext) {
                            MusicPalette.TextPrimary
                        } else {
                            MusicPalette.TextMuted
                        },
                        modifier = Modifier.size(40.dp),
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(onClick = onStartRadioFromCurrent) {
                        Icon(
                            imageVector = Icons.Rounded.Radio,
                            contentDescription = "Start radio from this song",
                            tint = if (playback.queueMode == QueueMode.RADIO) {
                                MusicPalette.Accent
                            } else {
                                MusicPalette.TextPrimary
                            },
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    ActiveDot(active = playback.queueMode == QueueMode.RADIO)
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Bottom utility bar: Engine status on left + Queue shortcut on right
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showAlgoInfo = true }
                        .padding(vertical = 4.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = MusicPalette.Accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = when (playback.queueMode) {
                            QueueMode.LIBRARY -> "Local Engine · Offline"
                            QueueMode.RADIO -> "Armin Radio · Adaptive"
                            QueueMode.MOOD_MIX -> "Mood Mix · Time-Aware"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (playback.queueMode != QueueMode.LIBRARY) {
                            MusicPalette.Accent
                        } else {
                            MusicPalette.TextSecondary
                        },
                    )
                }
                IconButton(
                    onClick = { showQueue = true },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = "Open queue",
                        tint = MusicPalette.TextSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }

    if (showAlgoInfo) {
        TrackReasonDialog(
            trackTitle = playback.title.ifBlank { "Current Track" },
            artist = playback.artist,
            queueMode = playback.queueMode,
            track = currentTrack,
            reason = playback.playReason,
            onDismiss = { showAlgoInfo = false },
        )
    }
}

@Composable
fun TrackReasonDialog(
    trackTitle: String,
    artist: String,
    queueMode: QueueMode,
    track: TrackEntity?,
    reason: TrackPlayReason?,
    onDismiss: () -> Unit,
) {
    val featureVersion = reason?.featureVersion?.takeIf { it > 0 }
        ?: track?.featureVersion
        ?: TrackEntity.FEATURE_VERSION_NONE
    val featureLabel = when (featureVersion) {
        TrackEntity.FEATURE_VERSION_BLISS -> "Bliss Acoustic v2"
        TrackEntity.FEATURE_VERSION_METADATA -> "Metadata v1"
        else -> "Pending analysis"
    }
    val modeLabel = when (reason?.mode ?: queueMode) {
        QueueMode.RADIO -> if (reason?.isAlgorithmPick == true) "ARMIN RADIO PICK" else "RADIO SEED"
        QueueMode.MOOD_MIX -> "MOOD MIX PICK"
        QueueMode.LIBRARY -> "DIRECT PLAY"
    }

    val summaryPoints = buildList {
        if (reason == null || !reason.isAlgorithmPick) {
            if ((reason?.mode ?: queueMode) == QueueMode.RADIO) {
                add("You started Armin Radio from this track to seed the session taste vector.")
            } else {
                add("Selected directly by you from the library queue.")
            }
        } else {
            if (reason.usedRediscovery) {
                add("80/20 Rediscovery: unplayed for 14+ days while beating median session match.")
            }
            if (reason.usedFallback) {
                add("Fallback pick: remaining tracks were in recent cooldown or active queue, so least-recently-played was chosen.")
            }
            if (reason.sessionSimilarity >= 0.62f) {
                add("Strong session vibe alignment (${(reason.sessionSimilarity * 100).roundToInt()}%).")
            }
            if (reason.timeSimilarity >= 0.62f) {
                add("Matches your time-of-day taste profile (${(reason.timeSimilarity * 100).roundToInt()}%).")
            }
            if (reason.transitionScore >= 0.25f) {
                val anchor = reason.seedTrackTitle?.let { " \"$it\"" } ?: " previous track"
                add("Strong Markov transition flow from$anchor.")
            }
            if (reason.positiveAffinity >= 0.20f) {
                add("High 90-day time-decayed play affinity.")
            }
            if (reason.metaSimilarity >= 0.50f) {
                add("Shares genre/folder or similar track duration.")
            }
            if (isEmpty()) {
                add("Balanced top-3 softmax pick across available tracks.")
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MusicPalette.SurfaceLow,
        titleContentColor = MusicPalette.TextPrimary,
        textContentColor = MusicPalette.TextSecondary,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MusicPalette.AccentSoft,
                        border = BorderStroke(1.dp, MusicPalette.Accent.copy(alpha = 0.5f)),
                    ) {
                        Text(
                            text = modeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MusicPalette.Accent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MusicPalette.Surface,
                    ) {
                        Text(
                            text = featureLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MusicPalette.AccentGold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                Text(
                    text = trackTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MusicPalette.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (artist.isNotBlank()) {
                    Text(
                        text = artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MusicPalette.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    summaryPoints.forEach { bullet ->
                        Text(
                            text = "• $bullet",
                            style = MaterialTheme.typography.bodySmall,
                            color = MusicPalette.TextPrimary,
                        )
                    }
                }

                if (reason != null && reason.isAlgorithmPick) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MusicPalette.Surface)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Algo Signal Breakdown",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MusicPalette.TextPrimary,
                            )
                            Text(
                                text = String.format(Locale.US, "Score %.2f", reason.totalScore),
                                style = MaterialTheme.typography.labelSmall,
                                color = MusicPalette.AccentGold,
                            )
                        }
                        val isMoodMix = reason.mode == QueueMode.MOOD_MIX
                        AlgoSignalRow(
                            if (isMoodMix) "Session vibe (0.16× / fallback 0.38×)" else "Session vibe (0.38×)",
                            reason.sessionSimilarity,
                            MusicPalette.Accent,
                        )
                        AlgoSignalRow(
                            if (isMoodMix) "Time bucket (0.40×)" else "Time bucket (0.18×)",
                            reason.timeSimilarity,
                            MusicPalette.AccentGold,
                        )
                        AlgoSignalRow("Transition flow (0.10×)", reason.transitionScore, Color(0xFF6AB0FF))
                        AlgoSignalRow("90d affinity (0.12×)", reason.positiveAffinity, Color(0xFF5AD29A))
                        AlgoSignalRow("Meta & artist (0.08×)", reason.metaSimilarity, MusicPalette.TextSecondary)
                        if (reason.skipPenalty > 0.01f) {
                            AlgoSignalRow("Skip penalty (-0.25×)", reason.skipPenalty, MusicPalette.ErrorSoft)
                        }
                    }
                }

                if (track != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Plays: ${track.playCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MusicPalette.TextSecondary,
                        )
                        Text(
                            text = "Early skips: ${track.skipCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MusicPalette.TextSecondary,
                        )
                        Text(
                            text = track.folder.substringAfterLast('/').ifBlank { "Music" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MusicPalette.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = MusicPalette.Accent, fontWeight = FontWeight.Bold)
            }
        },
    )
}

@Composable
private fun AlgoSignalRow(
    label: String,
    value: Float,
    barColor: Color,
) {
    val clamped = value.coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MusicPalette.TextSecondary,
            )
            Text(
                text = "${(clamped * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = MusicPalette.TextPrimary,
            )
        }
        LinearProgressIndicator(
            progress = { clamped },
            color = barColor,
            trackColor = MusicPalette.SurfaceHigh,
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape),
        )
    }
}

@Composable
private fun ActiveDot(active: Boolean) {
    Box(
        modifier = Modifier
            .size(4.dp)
            .clip(CircleShape)
            .background(if (active) MusicPalette.Accent else Color.Transparent),
    )
}

@Composable
private fun SpotifySeekBar(
    fraction: Float,
    isDragging: Boolean,
    onDragFraction: (Float) -> Unit,
    onCommitFraction: (Float) -> Unit,
    onCancelDrag: () -> Unit,
) {
    var localDrag by remember { mutableFloatStateOf(fraction) }
    val active = (if (isDragging) localDrag else fraction).coerceIn(0f, 1f)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val target = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    localDrag = target
                    onCommitFraction(target)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val target = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        localDrag = target
                        onDragFraction(target)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val target = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        localDrag = target
                        onDragFraction(target)
                    },
                    onDragEnd = {
                        onCommitFraction(localDrag)
                    },
                    onDragCancel = {
                        onCancelDrag()
                    },
                )
            },
    ) {
        val centerY = size.height / 2f
        val trackStroke = 3.dp.toPx()
        val thumbRadius = if (isDragging) 7.dp.toPx() else 5.5.dp.toPx()
        val progressX = (active * size.width).coerceIn(0f, size.width)

        drawLine(
            color = MusicPalette.TextPrimary.copy(alpha = 0.28f),
            start = Offset(0f, centerY),
            end = Offset(size.width, centerY),
            strokeWidth = trackStroke,
            cap = StrokeCap.Round,
        )
        if (progressX > 0f) {
            drawLine(
                color = if (isDragging) MusicPalette.Accent else MusicPalette.TextPrimary,
                start = Offset(0f, centerY),
                end = Offset(progressX, centerY),
                strokeWidth = trackStroke,
                cap = StrokeCap.Round,
            )
        }
        drawCircle(
            color = if (isDragging) MusicPalette.Accent else MusicPalette.TextPrimary,
            radius = thumbRadius,
            center = Offset(progressX, centerY),
        )
    }
}

fun formatPlaybackDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}
