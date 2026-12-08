package com.luminatv.app.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.luminatv.app.core.designsystem.theme.ObsidianTheme

/**
 * BitChord-inspired frosted glass surface with subtle top-edge specular highlight,
 * soft elevation, and smooth 20dp rounded corners.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    containerColor: Color = ObsidianTheme.colors.glassSurface,
    borderColor: Color = ObsidianTheme.colors.glassBorder,
    borderWidth: Dp = 1.dp,
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 8.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val colors = ObsidianTheme.colors
    val borderBrush = Brush.verticalGradient(
        colors = listOf(
            if (borderColor == colors.glassBorder) colors.glassHighlight else borderColor,
            borderColor,
            borderColor.copy(alpha = (borderColor.alpha * 0.45f).coerceIn(0f, 1f))
        )
    )
    val glassSheen = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = if (colors.isDark) 0.05f else 0.35f),
            Color.Transparent
        )
    )

    Surface(
        modifier = modifier,
        shape = shape,
        color = containerColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        border = BorderStroke(borderWidth, borderBrush)
    ) {
        Box(
            modifier = Modifier
                .background(glassSheen)
                .padding(contentPadding),
            content = content
        )
    }
}

@Composable
fun GlassCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(20.dp),
    containerColor: Color = ObsidianTheme.colors.glassSurface,
    borderColor: Color = ObsidianTheme.colors.glassBorder,
    borderWidth: Dp = 1.dp,
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 8.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val colors = ObsidianTheme.colors
    val borderBrush = Brush.verticalGradient(
        colors = listOf(
            if (borderColor == colors.glassBorder) colors.glassHighlight else borderColor,
            borderColor,
            borderColor.copy(alpha = (borderColor.alpha * 0.45f).coerceIn(0f, 1f))
        )
    )
    val glassSheen = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = if (colors.isDark) 0.05f else 0.35f),
            Color.Transparent
        )
    )

    Surface(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = shape,
        color = containerColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        border = BorderStroke(borderWidth, borderBrush)
    ) {
        Box(
            modifier = Modifier
                .background(glassSheen)
                .padding(contentPadding),
            content = content
        )
    }
}
