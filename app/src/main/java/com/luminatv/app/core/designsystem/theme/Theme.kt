package com.luminatv.app.core.designsystem.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.luminatv.app.core.model.ThemeMode

private val ObsidianDarkColorScheme = darkColorScheme(
    primary = AccentCyan,
    onPrimary = Color(0xFF042130),
    primaryContainer = Color(0xFF0F3549),
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = LiveCrimson,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF4C0D1D),
    onSecondaryContainer = Color(0xFFFFD9DF),
    tertiary = Quality4K,
    onTertiary = Color(0xFF2B1900),
    background = DarkCanvas,
    onBackground = DarkTextPrimary,
    surface = DarkSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkTextSecondary,
    surfaceContainerLowest = DarkCanvas,
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurfaceVariant,
    surfaceContainerHigh = DarkSurfaceHigh,
    outline = Color(0x26FFFFFF),
    outlineVariant = DarkGlassBorder,
    error = ErrorRed,
    onError = Color.White
)

private val ObsidianLightColorScheme = lightColorScheme(
    primary = AccentCyanOnLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF075985),
    secondary = LiveCrimsonOnLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE4E6),
    onSecondaryContainer = Color(0xFF9F1239),
    tertiary = Quality4KOnLight,
    onTertiary = Color.White,
    background = LightCanvas,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightCanvas,
    surfaceContainer = LightSurfaceVariant,
    surfaceContainerHigh = LightSurfaceHigh,
    outline = Color(0x260F172A),
    outlineVariant = LightGlassBorder,
    error = Color(0xFFDC2626),
    onError = Color.White
)

@Composable
fun ObsidianTheme(
    themeMode: ThemeMode = ThemeMode.DEFAULT,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = if (isDark) ObsidianDarkColorScheme else ObsidianLightColorScheme
    val extendedColors = if (isDark) DarkObsidianColors else LightObsidianColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !isDark
                isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    CompositionLocalProvider(LocalObsidianColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ObsidianTypography,
            shapes = ObsidianShapes,
            content = content
        )
    }
}

object ObsidianTheme {
    val colors: ObsidianExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalObsidianColors.current
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
