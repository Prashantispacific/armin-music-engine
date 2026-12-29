package com.armin.music.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sin

/**
 * Sharp inverted highlight stamp (0dp radius, crimson fill with dark ink).
 */
@Composable
fun ArminStamp(
    text: String,
    modifier: Modifier = Modifier,
    active: Boolean = true,
) {
    val bg = if (active) ArminColors.AccentPrimary else ArminColors.BgSurface
    val fg = if (active) ArminColors.TextOnAccent else ArminColors.TextSecondary
    Box(
        modifier = modifier
            .background(bg)
            .then(
                if (!active) Modifier.border(1.dp, ArminColors.BorderSubtle) else Modifier,
            )
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = fg,
        )
    }
}

/**
 * Minimal section header: uppercase monospace title + optional warm-sand count tag.
 */
@Composable
fun EditorialSectionHeader(
    title: String,
    count: String? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.titleMedium,
            color = ArminColors.TextHeading,
        )
        if (count != null) {
            Text(
                text = count,
                style = MaterialTheme.typography.labelMedium,
                color = ArminColors.TextSand,
            )
        }
    }
}

/**
 * Prompt guidance line prefixed by a crimson playhead triangle.
 */
@Composable
fun TerminalPromptLine(
    text: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "▸",
            style = MaterialTheme.typography.labelMedium,
            color = ArminColors.AccentPrimary,
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = text.lowercase(),
            style = MaterialTheme.typography.labelMedium,
            color = ArminColors.TextSecondary,
        )
    }
}

/**
 * Borderless uppercase underline tab bar with 2px crimson active bar on a 1px hairline baseline.
 */
@Composable
fun <T> UnderlineTabBar(
    tabs: List<T>,
    selectedTab: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    trailingAction: (@Composable () -> Unit)? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                tabs.forEach { tab ->
                    val isSelected = tab == selectedTab
                    Column(
                        modifier = Modifier
                            .semantics {
                                selected = isSelected
                            }
                            .clickable(role = Role.Tab) { onSelect(tab) }
                            .padding(top = 8.dp),
                        horizontalAlignment = Alignment.Start,
                    ) {
                        Text(
                            text = labelOf(tab).uppercase(),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) ArminColors.TextPrimary else ArminColors.TextMuted,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .height(2.dp)
                                .width(if (isSelected) 32.dp else 0.dp)
                                .background(
                                    if (isSelected) ArminColors.AccentPrimary else Color.Transparent,
                                ),
                        )
                    }
                }
            }
            if (trailingAction != null) {
                Box(modifier = Modifier.padding(bottom = 8.dp)) {
                    trailingAction()
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(ArminColors.BorderSubtle),
        )
    }
}

/**
 * Technical monochrome waveform / ruler scrubber for the Now Playing sheet.
 * Uses hairline vertical ticks in #262626/#454545 with crimson #DC1F3A playhead progress.
 */
@Composable
fun WaveformScrubber(
    fraction: Float,
    seedId: Long,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(fraction) }
    val activeFraction = (if (dragging) dragFraction else fraction).coerceIn(0f, 1f)

    // Deterministic technical amplitude envelope seeded by track ID
    val bars = remember(seedId) {
        val count = 56
        FloatArray(count) { i ->
            val phase = (seedId % 97).toFloat() * 0.13f
            val wave1 = abs(sin(i * 0.31f + phase))
            val wave2 = abs(sin(i * 0.77f + phase * 1.9f))
            (0.22f + 0.55f * wave1 + 0.23f * wave2).coerceIn(0.18f, 1f)
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .semantics { contentDescription = "Track timeline scrubber" }
            .pointerInput(seedId) {
                detectTapGestures { offset ->
                    val target = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    onSeekFraction(target)
                }
            }
            .pointerInput(seedId) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        dragFraction = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        dragFraction = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        onSeekFraction(dragFraction)
                        dragging = false
                    },
                    onDragCancel = {
                        dragging = false
                    },
                )
            },
    ) {
        val barCount = bars.size
        val step = size.width / barCount
        val centerY = size.height / 2f
        val maxHalfHeight = size.height * 0.42f
        val progressX = activeFraction * size.width

        for (i in 0 until barCount) {
            val x = i * step + step * 0.5f
            val halfH = maxHalfHeight * bars[i]
            val passed = x <= progressX
            drawLine(
                color = if (passed) ArminColors.AccentPrimary else ArminColors.BorderStrong,
                start = Offset(x, centerY - halfH),
                end = Offset(x, centerY + halfH),
                strokeWidth = 2.dp.toPx(),
            )
        }

        // Sharp playhead cursor line
        drawLine(
            color = ArminColors.AccentBright,
            start = Offset(progressX, 0f),
            end = Offset(progressX, size.height),
            strokeWidth = 1.5.dp.toPx(),
        )
    }
}

/**
 * Flat 0dp utility action button matching #131211 strip aesthetic.
 */
@Composable
fun FlatConsoleButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    enabled: Boolean = true,
) {
    val bg = if (emphasized) ArminColors.BgSurface else ArminColors.BgCanvas
    val borderColor = if (emphasized) ArminColors.AccentPrimary else ArminColors.BorderSubtle
    val textColor = when {
        !enabled -> ArminColors.TextMuted
        emphasized -> ArminColors.TextButton
        else -> ArminColors.TextBody
    }
    Box(
        modifier = modifier
            .background(bg)
            .border(1.dp, borderColor)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelLarge,
            color = textColor,
        )
    }
}

/**
 * Small crisp 3-bar crimson audio mark used next to ARMIN wordmark.
 */
@Composable
fun ArminBrandMark(
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(width = 14.dp, height = 16.dp)) {
        val w = 3.dp.toPx()
        val gap = 2.5.dp.toPx()
        // Three unequal vertical console bars
        drawRect(
            color = ArminColors.AccentPrimary,
            topLeft = Offset(0f, size.height * 0.38f),
            size = androidx.compose.ui.geometry.Size(w, size.height * 0.62f),
        )
        drawRect(
            color = ArminColors.AccentBright,
            topLeft = Offset(w + gap, 0f),
            size = androidx.compose.ui.geometry.Size(w, size.height),
        )
        drawRect(
            color = ArminColors.AccentPrimary,
            topLeft = Offset((w + gap) * 2, size.height * 0.22f),
            size = androidx.compose.ui.geometry.Size(w, size.height * 0.78f),
        )
    }
}
