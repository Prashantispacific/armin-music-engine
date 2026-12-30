package com.armin.music.ui.debug

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.armin.music.ui.home.AppUpdateUiState
import com.armin.music.ui.theme.ArminBrandMark
import com.armin.music.ui.theme.MusicPalette
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsDebugScreen(
    metrics: DebugMetricsSnapshot,
    statusMessage: String?,
    updateState: AppUpdateUiState,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onRunAudioAnalysis: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onOpenDownloadPage: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 152.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ArminBrandMark()
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MusicPalette.TextPrimary,
                )
            }
        }

        // Daily & Weekly Listening Time + 7-day bar breakdown
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MusicPalette.SurfaceLow,
                border = BorderStroke(1.dp, MusicPalette.SubtleStroke),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = "Listening Time",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MusicPalette.TextPrimary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ListeningTotalPill(
                            label = "Today",
                            value = DebugMetricsCalculator.formatDurationSummary(metrics.dailyListenedMs),
                            valueColor = MusicPalette.HealthyGreen,
                            modifier = Modifier.weight(1f),
                        )
                        ListeningTotalPill(
                            label = "This Week (7d)",
                            value = DebugMetricsCalculator.formatDurationSummary(metrics.weeklyListenedMs),
                            valueColor = MusicPalette.HealthyGreenMuted,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (metrics.dailyBreakdown.isNotEmpty()) {
                        val maxMs = metrics.dailyBreakdown.maxOf { it.listenedMs }.coerceAtLeast(60_000L)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            metrics.dailyBreakdown.forEachIndexed { idx, day ->
                                val isToday = idx == metrics.dailyBreakdown.lastIndex
                                val ratio = (day.listenedMs.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)
                                val barHeight = (8f + ratio * 52f).dp
                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = if (day.listenedMs > 0L) {
                                            DebugMetricsCalculator.formatDurationSummary(day.listenedMs)
                                        } else {
                                            ""
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isToday) MusicPalette.HealthyGreen else MusicPalette.TextSecondary,
                                        maxLines = 1,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(0.58f)
                                            .height(barHeight)
                                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                            .background(
                                                when {
                                                    day.listenedMs == 0L -> MusicPalette.SurfaceHigh
                                                    isToday -> MusicPalette.HealthyGreen
                                                    else -> MusicPalette.HealthyGreenMuted.copy(alpha = 0.78f)
                                                },
                                            ),
                                    )
                                    Text(
                                        text = day.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isToday) MusicPalette.TextPrimary else MusicPalette.TextSecondary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MusicPalette.SurfaceLow,
                border = BorderStroke(1.dp, MusicPalette.SubtleStroke),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Audio Analysis",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MusicPalette.TextPrimary,
                    )
                    Text(
                        text = "${metrics.analyzedBlissTracks} of ${metrics.totalAvailableTracks} songs analyzed with bliss-rs",
                        style = MaterialTheme.typography.bodySmall,
                        color = MusicPalette.TextSecondary,
                    )
                    if (metrics.failedAnalysisTracks > 0) {
                        Text(
                            text = "${metrics.failedAnalysisTracks} track(s) failed decoding — tap below to retry with PCM fallback.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MusicPalette.AccentGold,
                        )
                    }
                    Button(
                        onClick = onRunAudioAnalysis,
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MusicPalette.SurfaceHigh,
                            contentColor = MusicPalette.TextPrimary,
                        ),
                    ) {
                        Text("Analyze Pending Songs", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MusicPalette.SurfaceLow,
                border = BorderStroke(1.dp, MusicPalette.SubtleStroke),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Taste Backup",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MusicPalette.TextPrimary,
                    )
                    Text(
                        text = "Export or restore your likes, play counts, listening history, and taste vectors.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MusicPalette.TextSecondary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Button(
                            onClick = onExportBackup,
                            shape = RoundedCornerShape(24.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MusicPalette.Accent,
                                contentColor = MusicPalette.AccentText,
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Export", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onImportBackup,
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Import", color = MusicPalette.TextPrimary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    statusMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MusicPalette.Accent,
                        )
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MusicPalette.SurfaceLow,
                border = BorderStroke(1.dp, MusicPalette.SubtleStroke),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Listening Insights",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MusicPalette.TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    InsightRow("Early Skip Rate", formatPercent(metrics.earlySkipRate))
                    InsightRow("Completion Rate", formatPercent(metrics.completionRate))
                    InsightRow("Songs Played (7 days)", metrics.uniqueTracksPlayed7d.toString())
                    InsightRow("Analysis Failed", metrics.failedAnalysisTracks.toString())
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MusicPalette.SurfaceLow,
                border = BorderStroke(1.dp, MusicPalette.SubtleStroke),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "App Updates",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MusicPalette.TextPrimary,
                            )
                            Text(
                                text = "Installed: v${updateState.currentVersionName} (build ${updateState.currentVersionCode})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MusicPalette.TextSecondary,
                            )
                        }
                        if (updateState.availableRelease != null) {
                            Text(
                                text = "v${updateState.availableRelease.versionName} available",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MusicPalette.HealthyGreen,
                            )
                        }
                    }

                    if (updateState.lastCheckedAtMs > 0L) {
                        val checkedLabel = DateFormat.getDateTimeInstance(
                            DateFormat.SHORT,
                            DateFormat.SHORT,
                        ).format(Date(updateState.lastCheckedAtMs))
                        Text(
                            text = "Last checked: $checkedLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MusicPalette.TextMuted,
                        )
                    }

                    updateState.statusText?.let { status ->
                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (updateState.availableRelease != null) {
                                MusicPalette.HealthyGreen
                            } else {
                                MusicPalette.TextSecondary
                            },
                        )
                    }

                    updateState.errorText?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MusicPalette.ErrorSoft,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (updateState.availableRelease != null) {
                            Button(
                                onClick = onOpenUpdateDialog,
                                shape = RoundedCornerShape(24.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MusicPalette.HealthyGreen,
                                    contentColor = MusicPalette.AccentText,
                                ),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Update to v${updateState.availableRelease.versionName}", fontWeight = FontWeight.Bold)
                            }
                        }
                        Button(
                            onClick = onCheckForUpdates,
                            enabled = !updateState.isChecking,
                            shape = RoundedCornerShape(24.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MusicPalette.SurfaceHigh,
                                contentColor = MusicPalette.TextPrimary,
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = if (updateState.isChecking) "Checking..." else "Check for Updates",
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenDownloadPage,
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Open Download Site (armin-music.netlify.app)",
                            color = MusicPalette.TextSecondary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ListeningTotalPill(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MusicPalette.Surface)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = valueColor,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MusicPalette.TextSecondary,
        )
    }
}

@Composable
private fun InsightRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MusicPalette.TextSecondary,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MusicPalette.TextPrimary,
        )
    }
}

private fun formatPercent(ratio: Float): String {
    return String.format(Locale.US, "%.1f%%", (ratio * 100f).coerceIn(0f, 100f))
}
