package com.luminatv.app.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Dark Mode ("Obsidian Broadcast" default)
val DarkCanvas = Color(0xFF0A0C12)
val DarkSurface = Color(0xFF131722)
val DarkSurfaceVariant = Color(0xFF1B2132)
val DarkSurfaceHigh = Color(0xFF232A3E)
val DarkGlassSurface = Color(0xCC121622)
val DarkGlassBorder = Color(0x14FFFFFF)
val DarkTextPrimary = Color(0xFFF8FAFC)
val DarkTextSecondary = Color(0xFF94A3B8)
val DarkTextMuted = Color(0xFF64748B)
val DarkShimmerBase = Color(0xFF1B2132)
val DarkShimmerHighlight = Color(0xFF2A3248)

// Light Mode
val LightCanvas = Color(0xFFF8FAFC)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFF1F5F9)
val LightSurfaceHigh = Color(0xFFE2E8F0)
val LightGlassSurface = Color(0xD9FFFFFF)
val LightGlassBorder = Color(0x140F172A)
val LightTextPrimary = Color(0xFF0F172A)
val LightTextSecondary = Color(0xFF475569)
val LightTextMuted = Color(0xFF64748B)
val LightShimmerBase = Color(0xFFE2E8F0)
val LightShimmerHighlight = Color(0xFFF1F5F9)

// Shared Brand & Broadcast Accents
val AccentCyan = Color(0xFF38BDF8)
val AccentCyanOnLight = Color(0xFF0284C7)
val LiveCrimson = Color(0xFFF43F5E)
val LiveCrimsonOnLight = Color(0xFFE11D48)

// Quality Badge Palette (Dark luminous + Light high-contrast text)
val Quality4K = Color(0xFFF59E0B)
val Quality4KOnLight = Color(0xFFB45309)
val QualityFhd = Color(0xFF10B981)
val QualityFhdOnLight = Color(0xFF047857)
val QualityHd = Color(0xFF38BDF8)
val QualityHdOnLight = Color(0xFF0369A1)
val QualitySd = Color(0xFF94A3B8)
val QualitySdOnLight = Color(0xFF475569)

val SuccessGreen = Color(0xFF10B981)
val WarningAmber = Color(0xFFF59E0B)
val ErrorRed = Color(0xFFEF4444)

@Immutable
data class ObsidianExtendedColors(
    val isDark: Boolean,
    val canvas: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val surfaceHigh: Color,
    val glassSurface: Color,
    val glassBorder: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val liveIndicator: Color,
    val quality4k: Color,
    val qualityFhd: Color,
    val qualityHd: Color,
    val qualitySd: Color,
    val shimmerBase: Color,
    val shimmerHighlight: Color,
    val success: Color,
    val warning: Color,
    val error: Color
)

val DarkObsidianColors = ObsidianExtendedColors(
    isDark = true,
    canvas = DarkCanvas,
    surface = DarkSurface,
    surfaceVariant = DarkSurfaceVariant,
    surfaceHigh = DarkSurfaceHigh,
    glassSurface = DarkGlassSurface,
    glassBorder = DarkGlassBorder,
    textPrimary = DarkTextPrimary,
    textSecondary = DarkTextSecondary,
    textMuted = DarkTextMuted,
    accent = AccentCyan,
    liveIndicator = LiveCrimson,
    quality4k = Quality4K,
    qualityFhd = QualityFhd,
    qualityHd = QualityHd,
    qualitySd = QualitySd,
    shimmerBase = DarkShimmerBase,
    shimmerHighlight = DarkShimmerHighlight,
    success = SuccessGreen,
    warning = WarningAmber,
    error = ErrorRed
)

val LightObsidianColors = ObsidianExtendedColors(
    isDark = false,
    canvas = LightCanvas,
    surface = LightSurface,
    surfaceVariant = LightSurfaceVariant,
    surfaceHigh = LightSurfaceHigh,
    glassSurface = LightGlassSurface,
    glassBorder = LightGlassBorder,
    textPrimary = LightTextPrimary,
    textSecondary = LightTextSecondary,
    textMuted = LightTextMuted,
    accent = AccentCyanOnLight,
    liveIndicator = LiveCrimsonOnLight,
    quality4k = Quality4KOnLight,
    qualityFhd = QualityFhdOnLight,
    qualityHd = QualityHdOnLight,
    qualitySd = QualitySdOnLight,
    shimmerBase = LightShimmerBase,
    shimmerHighlight = LightShimmerHighlight,
    success = QualityFhdOnLight,
    warning = Quality4KOnLight,
    error = Color(0xFFDC2626)
)

val LocalObsidianColors = staticCompositionLocalOf { DarkObsidianColors }
