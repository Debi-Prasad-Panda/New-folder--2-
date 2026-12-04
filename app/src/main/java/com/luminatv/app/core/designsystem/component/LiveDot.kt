package com.luminatv.app.core.designsystem.component

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminatv.app.core.designsystem.theme.ObsidianTheme

@Composable
fun LiveDot(
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
    label: String = "LIVE",
    dotSize: Dp = 7.dp
) {
    val colors = ObsidianTheme.colors
    val isPreview = LocalInspectionMode.current

    val dotAlpha = if (isPreview) {
        1f
    } else {
        val transition = rememberInfiniteTransition(label = "live_dot_pulse")
        val animated by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900),
                repeatMode = RepeatMode.Reverse
            ),
            label = "live_dot_alpha"
        )
        animated
    }

    if (showLabel) {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(999.dp),
            color = colors.liveIndicator.copy(alpha = if (colors.isDark) 0.18f else 0.12f)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(dotSize)
                        .alpha(dotAlpha)
                        .clip(CircleShape)
                        .background(colors.liveIndicator)
                )
                Text(
                    text = label,
                    color = colors.liveIndicator,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    ),
                    maxLines = 1
                )
            }
        }
    } else {
        Box(
            modifier = modifier
                .size(dotSize)
                .alpha(dotAlpha)
                .clip(CircleShape)
                .background(colors.liveIndicator)
        )
    }
}
