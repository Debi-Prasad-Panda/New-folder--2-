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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.luminatv.app.core.designsystem.theme.ObsidianTextStyles
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.LanguageCode

@Composable
fun LanguagePill(
    language: LanguageCode,
    modifier: Modifier = Modifier,
    count: Int? = null,
    isSelected: Boolean = false,
    isPreferred: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val colors = ObsidianTheme.colors
    val isUnspecified = language == LanguageCode.UNSPECIFIED

    val backgroundColor = when {
        isSelected -> colors.accent.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
        isUnspecified -> colors.surfaceVariant.copy(alpha = 0.65f)
        isPreferred -> colors.surfaceHigh
        else -> colors.surfaceVariant
    }

    val borderColor = when {
        isSelected -> colors.accent.copy(alpha = 0.7f)
        isPreferred -> colors.accent.copy(alpha = 0.30f)
        else -> colors.glassBorder
    }

    val contentColor = when {
        isSelected -> colors.accent
        isUnspecified -> colors.textMuted
        else -> colors.textPrimary
    }

    val countColor = when {
        isSelected -> colors.accent
        else -> colors.textSecondary
    }

    val pillContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = language.displayName,
                color = contentColor,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (isSelected || isPreferred) FontWeight.SemiBold else FontWeight.Medium
                ),
                maxLines = 1
            )
            if (count != null) {
                Text(
                    text = count.toString(),
                    color = countColor,
                    style = ObsidianTextStyles.badgeCount,
                    maxLines = 1
                )
            }
        }
    }

    val shape = RoundedCornerShape(999.dp)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = backgroundColor,
            border = BorderStroke(1.dp, borderColor),
            content = pillContent
        )
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = backgroundColor,
            border = BorderStroke(1.dp, borderColor),
            content = pillContent
        )
    }
}
