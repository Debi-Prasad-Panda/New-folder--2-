package com.luminatv.app.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminatv.app.core.designsystem.component.GlassCard
import com.luminatv.app.core.designsystem.theme.ObsidianTextStyles
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.StreamStats
import com.luminatv.app.core.model.ThemeMode
import java.util.Locale

/**
 * Translucent "Stats for Nerds" telemetry HUD overlay displaying live Media3
 * resolution, frame rate, codecs, bitrates, buffer health, bandwidth, and dropped frames.
 */
@Composable
fun StreamStatsOverlay(
    stats: StreamStats,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    GlassCard(
        modifier = modifier.widthIn(min = 260.dp, max = 340.dp),
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Stats for Nerds",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = colors.accent
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close stats",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            HorizontalDivider(color = colors.glassBorder)

            val resolutionText = if (stats.resolutionWidth > 0 && stats.resolutionHeight > 0) {
                val fps = if (stats.frameRate > 0f) {
                    " @ ${String.format(Locale.US, "%.1f", stats.frameRate)} fps"
                } else {
                    ""
                }
                "${stats.resolutionWidth}×${stats.resolutionHeight}$fps"
            } else {
                "--"
            }

            val videoText = buildString {
                append(stats.videoCodec ?: "--")
                if (stats.videoBitrateBps > 0L) {
                    append(" • ")
                    append(formatBitrate(stats.videoBitrateBps))
                }
            }

            val audioText = buildString {
                append(stats.audioCodec ?: "--")
                if (stats.audioBitrateBps > 0L) {
                    append(" • ")
                    append(formatBitrate(stats.audioBitrateBps))
                }
            }

            StatRow(label = "Resolution", value = resolutionText)
            StatRow(label = "Video", value = videoText)
            StatRow(label = "Audio", value = audioText)
            StatRow(
                label = "Buffer",
                value = String.format(Locale.US, "%.1f s", stats.bufferedDurationMs / 1000f)
            )
            StatRow(
                label = "Bandwidth",
                value = if (stats.totalBandwidthBps > 0L) formatBitrate(stats.totalBandwidthBps) else "--"
            )
            StatRow(label = "Dropped", value = "${stats.droppedFrameCount} frames")
            StatRow(
                label = "Network",
                value = if (stats.isCellularConnection) "Metered / Cellular" else "Unmetered / Wi-Fi"
            )

            if (stats.activeUrl.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stats.activeUrl,
                    style = ObsidianTextStyles.telemetry,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun StatRow(
    label: String,
    value: String
) {
    val colors = ObsidianTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = ObsidianTextStyles.telemetry,
            color = colors.textSecondary
        )
        Text(
            text = value,
            style = ObsidianTextStyles.telemetry,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

internal fun formatBitrate(bps: Long): String {
    return when {
        bps >= 1_000_000L -> String.format(Locale.US, "%.2f Mbps", bps / 1_000_000f)
        bps >= 1_000L -> "${bps / 1_000L} kbps"
        else -> "$bps bps"
    }
}

@Preview(name = "StreamStats - Dark", showBackground = true, backgroundColor = 0xFF0A0C12)
@Composable
private fun StreamStatsOverlayDarkPreview() {
    ObsidianTheme(themeMode = ThemeMode.DARK) {
        StreamStatsOverlay(
            stats = StreamStats(
                resolutionWidth = 1920,
                resolutionHeight = 1080,
                frameRate = 50.0f,
                videoCodec = "avc1.64002a",
                audioCodec = "mp4a.40.2",
                videoBitrateBps = 6_400_000L,
                audioBitrateBps = 192_000L,
                bufferedDurationMs = 4_800L,
                totalBandwidthBps = 18_500_000L,
                droppedFrameCount = 2,
                isCellularConnection = false,
                activeUrl = "https://cdn.example.com/live/dd-national/index.m3u8"
            ),
            onDismiss = {}
        )
    }
}

@Preview(name = "StreamStats - Light", showBackground = true, backgroundColor = 0xFFF8FAFC)
@Composable
private fun StreamStatsOverlayLightPreview() {
    ObsidianTheme(themeMode = ThemeMode.LIGHT) {
        StreamStatsOverlay(
            stats = StreamStats(
                resolutionWidth = 1280,
                resolutionHeight = 720,
                frameRate = 25.0f,
                videoCodec = "hevc",
                audioCodec = "aac",
                videoBitrateBps = 2_800_000L,
                audioBitrateBps = 128_000L,
                bufferedDurationMs = 3_200L,
                totalBandwidthBps = 5_200_000L,
                droppedFrameCount = 0,
                isCellularConnection = true,
                activeUrl = "https://cdn.example.com/live/star-sports/index.m3u8"
            ),
            onDismiss = {}
        )
    }
}
