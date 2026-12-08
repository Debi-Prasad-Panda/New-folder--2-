package com.luminatv.app.feature.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminatv.app.core.designsystem.component.ChannelLogo
import com.luminatv.app.core.designsystem.component.GlassCard
import com.luminatv.app.core.designsystem.component.LiveDot
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.ChannelPlaybackTarget
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.PlayerUiState
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.ThemeMode

@Composable
fun MiniPlayerBar(
    playerState: PlayerUiState,
    onTogglePlayPause: () -> Unit,
    onZapNext: () -> Unit,
    onStop: () -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    val channel = playerState.currentChannel ?: return
    if (!playerState.isMiniPlayerVisible) return

    val colors = ObsidianTheme.colors

    GlassCard(
        onClick = onExpand,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .testTag("mini_player_bar"),
        shape = RoundedCornerShape(22.dp),
        containerColor = colors.glassSurfaceElevated,
        borderColor = colors.accent.copy(alpha = 0.32f),
        shadowElevation = 14.dp,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChannelLogo(
                name = channel.name,
                logoUrl = channel.logoUrl,
                size = 42.dp,
                shape = RoundedCornerShape(12.dp)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (playerState.isPlaying) {
                        LiveDot(showLabel = false, dotSize = 6.dp)
                    }
                    Text(
                        text = channel.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val subtitle = playerState.errorMessage
                    ?: if (playerState.isBuffering) "Buffering stream..." else null
                    ?: channel.currentProgramTitle
                    ?: channel.category.ifBlank { channel.primaryLanguage.displayName }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (playerState.errorMessage != null) colors.error else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("mini_player_play_pause_btn")
                ) {
                    Icon(
                        imageVector = if (playerState.isPlaying || playerState.isBuffering) {
                            Icons.Rounded.Pause
                        } else {
                            Icons.Rounded.PlayArrow
                        },
                        contentDescription = if (playerState.isPlaying || playerState.isBuffering) "Pause" else "Play",
                        tint = colors.textPrimary
                    )
                }
                IconButton(
                    onClick = onZapNext,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("mini_player_next_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next channel",
                        tint = colors.textPrimary
                    )
                }
                IconButton(
                    onClick = onStop,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("mini_player_stop_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Stop playback",
                        tint = colors.textSecondary
                    )
                }
            }
        }
    }
}

private fun sampleMiniPlayerState(): PlayerUiState = PlayerUiState(
    currentChannel = ChannelPlaybackTarget(
        stableKey = "star_sports_1",
        name = "Star Sports 1 Dual",
        channelNumber = 101,
        streamUrl = "https://cdn.example.in/ss1.m3u8",
        category = "Cricket & Sports",
        primaryLanguage = LanguageCode.HINDI,
        languages = listOf(LanguageCode.HINDI, LanguageCode.ENGLISH),
        qualityTier = QualityTier.UHD_4K,
        currentProgramTitle = "IND vs AUS • Live Test Match"
    ),
    isPlaying = true,
    isMiniPlayerVisible = true
)

@Preview(name = "MiniPlayer Dark", showBackground = true, widthDp = 412)
@Composable
private fun MiniPlayerBarDarkPreview() {
    ObsidianTheme(themeMode = ThemeMode.DARK) {
        MiniPlayerBar(
            playerState = sampleMiniPlayerState(),
            onTogglePlayPause = {},
            onZapNext = {},
            onStop = {},
            onExpand = {}
        )
    }
}

@Preview(name = "MiniPlayer Light", showBackground = true, widthDp = 412)
@Composable
private fun MiniPlayerBarLightPreview() {
    ObsidianTheme(themeMode = ThemeMode.LIGHT) {
        MiniPlayerBar(
            playerState = sampleMiniPlayerState(),
            onTogglePlayPause = {},
            onZapNext = {},
            onStop = {},
            onExpand = {}
        )
    }
}
