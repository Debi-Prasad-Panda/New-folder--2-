package com.luminatv.app.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.QualityTier

@Composable
fun QualityBadge(
    qualityTier: QualityTier,
    modifier: Modifier = Modifier,
    isHevc: Boolean = false,
    is60Fps: Boolean = false
) {
    if (qualityTier == QualityTier.UNKNOWN && !isHevc && !is60Fps) {
        return
    }

    val colors = ObsidianTheme.colors
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (qualityTier != QualityTier.UNKNOWN) {
            val tint = when (qualityTier) {
                QualityTier.UHD_4K -> colors.quality4k
                QualityTier.FHD_1080P -> colors.qualityFhd
                QualityTier.HD_720P -> colors.qualityHd
                QualityTier.SD -> colors.qualitySd
                QualityTier.UNKNOWN -> colors.textMuted
            }
            BadgeTag(
                text = qualityTier.shortLabel,
                tint = tint
            )
        }
        if (isHevc) {
            BadgeTag(
                text = "HEVC",
                tint = colors.accent
            )
        }
        if (is60Fps) {
            BadgeTag(
                text = "60FPS",
                tint = colors.qualityFhd
            )
        }
    }
}

@Composable
private fun BadgeTag(
    text: String,
    tint: Color
) {
    val bgAlpha = if (ObsidianTheme.colors.isDark) 0.16f else 0.12f
    val borderAlpha = if (ObsidianTheme.colors.isDark) 0.35f else 0.28f
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = tint.copy(alpha = bgAlpha),
        border = BorderStroke(1.dp, tint.copy(alpha = borderAlpha))
    ) {
        Text(
            text = text,
            color = tint,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp
            ),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            maxLines = 1
        )
    }
}
