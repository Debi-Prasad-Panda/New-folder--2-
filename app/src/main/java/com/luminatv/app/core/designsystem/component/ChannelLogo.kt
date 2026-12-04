package com.luminatv.app.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.LocalPlatformContext
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import kotlin.math.abs

private val MonogramPalette = listOf(
    Color(0xFF0284C7),
    Color(0xFF0D9488),
    Color(0xFF7C3AED),
    Color(0xFFD97706),
    Color(0xFFE11D48),
    Color(0xFF2563EB),
    Color(0xFF059669),
    Color(0xFF9333EA)
)

@Composable
fun ChannelLogo(
    name: String,
    logoUrl: String?,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    shape: Shape = RoundedCornerShape(12.dp)
) {
    val colors = ObsidianTheme.colors
    val monogram = remember(name) { extractMonogram(name) }
    val accent = remember(name) {
        val index = abs(name.hashCode()) % MonogramPalette.size
        MonogramPalette[index]
    }

    Surface(
        modifier = modifier.size(size),
        shape = shape,
        color = colors.surfaceVariant,
        border = BorderStroke(1.dp, colors.glassBorder)
    ) {
        if (logoUrl.isNullOrBlank()) {
            MonogramPlaceholder(
                monogram = monogram,
                accent = accent,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val platformContext = LocalPlatformContext.current
            val request = remember(logoUrl, platformContext) {
                ImageRequest.Builder(platformContext)
                    .data(logoUrl)
                    .crossfade(true)
                    .build()
            }
            SubcomposeAsyncImage(
                model = request,
                contentDescription = "$name logo",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape)
                    .padding(4.dp),
                loading = {
                    MonogramPlaceholder(
                        monogram = monogram,
                        accent = accent,
                        modifier = Modifier.fillMaxSize()
                    )
                },
                error = {
                    MonogramPlaceholder(
                        monogram = monogram,
                        accent = accent,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            )
        }
    }
}

@Composable
private fun MonogramPlaceholder(
    monogram: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.background(
            Brush.linearGradient(
                colors = listOf(
                    accent.copy(alpha = 0.90f),
                    accent.copy(alpha = 0.65f)
                )
            )
        ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = monogram,
            color = Color.White,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.Bold
            ),
            maxLines = 1
        )
    }
}

internal fun extractMonogram(channelName: String): String {
    val words = channelName
        .trim()
        .split(Regex("[\\s\\-_|:]+"))
        .map { word -> word.filter { it.isLetterOrDigit() } }
        .filter { it.isNotEmpty() }

    return when {
        words.isEmpty() -> "TV"
        words.size == 1 -> words[0].take(2).uppercase()
        else -> "${words[0].first()}${words[1].first()}".uppercase()
    }
}
