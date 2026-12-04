package com.luminatv.app.core.designsystem.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminatv.app.core.designsystem.component.ChannelLogo
import com.luminatv.app.core.designsystem.component.ChannelRowSkeleton
import com.luminatv.app.core.designsystem.component.GlassCard
import com.luminatv.app.core.designsystem.component.LanguagePill
import com.luminatv.app.core.designsystem.component.LiveDot
import com.luminatv.app.core.designsystem.component.QualityBadge
import com.luminatv.app.core.designsystem.theme.ObsidianTextStyles
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.ThemeMode

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ObsidianShowcaseContent() {
    val colors = ObsidianTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.canvas)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ChannelLogo(name = "Star Sports 1 Hindi", logoUrl = null)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "101",
                                    color = colors.accent,
                                    style = ObsidianTextStyles.channelNumber
                                )
                                Text(
                                    text = "Star Sports 1 Hindi",
                                    color = colors.textPrimary,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Text(
                                text = "19:30 – 23:00 IST • IND vs AUS Live",
                                color = colors.textSecondary,
                                style = ObsidianTextStyles.epgTime
                            )
                        }
                    }
                    LiveDot()
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QualityBadge(qualityTier = QualityTier.UHD_4K, isHevc = true, is60Fps = true)
                    QualityBadge(qualityTier = QualityTier.FHD_1080P)
                    QualityBadge(qualityTier = QualityTier.HD_720P)
                    QualityBadge(qualityTier = QualityTier.SD)
                }

                Text(
                    text = "3840x2160 • 60.0 fps • HEVC • 14.2 Mbps • Buf 2.4s",
                    color = colors.textMuted,
                    style = ObsidianTextStyles.telemetry
                )
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LanguagePill(
                language = LanguageCode.HINDI,
                count = 148,
                isSelected = true,
                isPreferred = true
            )
            LanguagePill(
                language = LanguageCode.TAMIL,
                count = 64,
                isPreferred = true
            )
            LanguagePill(
                language = LanguageCode.BENGALI,
                count = 39
            )
            LanguagePill(
                language = LanguageCode.UNSPECIFIED,
                count = 12
            )
        }

        ChannelRowSkeleton()
    }
}

@Preview(name = "Obsidian Dark", showBackground = true, widthDp = 412)
@Composable
private fun ObsidianDarkShowcasePreview() {
    ObsidianTheme(themeMode = ThemeMode.DARK) {
        ObsidianShowcaseContent()
    }
}

@Preview(name = "Obsidian Light", showBackground = true, widthDp = 412)
@Composable
private fun ObsidianLightShowcasePreview() {
    ObsidianTheme(themeMode = ThemeMode.LIGHT) {
        ObsidianShowcaseContent()
    }
}
