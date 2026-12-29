package com.armin.music.ui.debug

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.unit.dp
import com.armin.music.ui.theme.MusicPalette
import java.util.Locale

@Composable
fun SettingsDebugScreen(
    metrics: DebugMetricsSnapshot,
    statusMessage: String?,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onRunAudioAnalysis: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
                color = MusicPalette.TextPrimary,
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MusicPalette.SurfaceLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Audio Analysis",
                        style = MaterialTheme.typography.titleMedium,
                        color = MusicPalette.TextPrimary,
                    )
                    Text(
                        text = "${metrics.analyzedBlissTracks} of ${metrics.totalAvailableTracks} songs analyzed with bliss-rs",
                        style = MaterialTheme.typography.bodySmall,
                        color = MusicPalette.TextSecondary,
                    )
                    Button(
                        onClick = onRunAudioAnalysis,
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MusicPalette.Surface,
                            contentColor = MusicPalette.TextPrimary,
                        ),
                    ) {
                        Text("Analyze Pending Songs")
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MusicPalette.SurfaceLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Taste Backup",
                        style = MaterialTheme.typography.titleMedium,
                        color = MusicPalette.TextPrimary,
                    )
                    Text(
                        text = "Save or restore your likes, play counts, and listening profile.",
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
                            Text("Export")
                        }
                        OutlinedButton(
                            onClick = onImportBackup,
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Import", color = MusicPalette.TextPrimary)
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
                shape = RoundedCornerShape(18.dp),
                color = MusicPalette.SurfaceLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Listening Insights",
                        style = MaterialTheme.typography.titleMedium,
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
            color = MusicPalette.TextPrimary,
        )
    }
}

private fun formatPercent(ratio: Float): String {
    return String.format(Locale.US, "%.1f%%", (ratio * 100f).coerceIn(0f, 100f))
}
