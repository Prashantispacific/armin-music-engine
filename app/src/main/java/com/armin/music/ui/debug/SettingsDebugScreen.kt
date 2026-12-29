package com.armin.music.ui.debug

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.armin.music.ui.theme.ArminColors
import com.armin.music.ui.theme.EditorialSectionHeader
import com.armin.music.ui.theme.FlatConsoleButton
import com.armin.music.ui.theme.TerminalPromptLine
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
        modifier = Modifier
            .fillMaxSize()
            .background(ArminColors.BgCanvas),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(32.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                EditorialSectionHeader(
                    title = "Telemetry",
                    count = "90D WINDOW",
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    TelemetryCell(
                        label = "EARLY SKIP (<20S)",
                        value = formatPercent(metrics.earlySkipRate),
                        valueColor = ArminColors.AccentBright,
                        accentBar = ArminColors.AccentPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    TelemetryCell(
                        label = "COMPLETION (>=80%)",
                        value = formatPercent(metrics.completionRate),
                        valueColor = ArminColors.TextPrimary,
                        accentBar = ArminColors.BorderStrong,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    TelemetryCell(
                        label = "7D UNIQUE TRACKS",
                        value = String.format(Locale.US, "%02d", metrics.uniqueTracksPlayed7d),
                        valueColor = ArminColors.TextSand,
                        accentBar = ArminColors.BorderStrong,
                        modifier = Modifier.weight(1f),
                    )
                    TelemetryCell(
                        label = "BLISS V2 ANALYZED",
                        value = "${metrics.analyzedBlissTracks} / ${metrics.totalAvailableTracks}",
                        valueColor = ArminColors.TextSand,
                        accentBar = ArminColors.BorderStrong,
                        modifier = Modifier.weight(1f),
                    )
                }
                TelemetryCell(
                    label = "DECODE FAILURES",
                    value = String.format(Locale.US, "%02d", metrics.failedAnalysisTracks),
                    valueColor = if (metrics.failedAnalysisTracks > 0) {
                        ArminColors.AccentBright
                    } else {
                        ArminColors.TextSecondary
                    },
                    accentBar = ArminColors.BorderSubtle,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                EditorialSectionHeader(
                    title = "Audio Feature Engine",
                    count = "BLISS-RS · SYMPHONIA",
                )
                TerminalPromptLine(text = "upgrade metadata v1 vectors to acoustic v2 in background")
                FlatConsoleButton(
                    label = "▸ ANALYZE PENDING TRACKS",
                    onClick = onRunAudioAnalysis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                EditorialSectionHeader(
                    title = "Taste Backup",
                    count = "ARMIN_BACKUP.JSON",
                )
                TerminalPromptLine(text = "export or restore taste vectors, likes, and transitions")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FlatConsoleButton(
                        label = "EXPORT",
                        onClick = onExportBackup,
                        emphasized = true,
                        modifier = Modifier.weight(1f),
                    )
                    FlatConsoleButton(
                        label = "IMPORT",
                        onClick = onImportBackup,
                        modifier = Modifier.weight(1f),
                    )
                }
                statusMessage?.let { msg ->
                    Text(
                        text = "▸ ${msg.lowercase()}",
                        style = MaterialTheme.typography.labelMedium,
                        color = ArminColors.TextSand,
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetryCell(
    label: String,
    value: String,
    valueColor: Color,
    accentBar: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .background(ArminColors.BgSurface)
            .padding(vertical = 12.dp, horizontal = 12.dp),
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .height(36.dp)
                .background(accentBar),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = valueColor,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = ArminColors.TextSecondary,
            )
        }
    }
}

private fun formatPercent(ratio: Float): String {
    return String.format(Locale.US, "%.1f%%", (ratio * 100f).coerceIn(0f, 100f))
}
