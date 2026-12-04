package com.luminatv.app.core.model

import androidx.compose.runtime.Immutable

@Immutable
data class RawChannel(
    val externalId: String? = null,
    val name: String,
    val streamUrl: String,
    val backupUrls: List<String> = emptyList(),
    val channelNumber: Int? = null,
    val logoUrl: String? = null,
    val category: String? = null,
    val countryHint: String? = null,
    val languageHint: String? = null,
    val qualityHint: String? = null,
    val epgChannelId: String? = null,
    val httpHeaders: Map<String, String> = emptyMap(),
    val isAdultOrLocked: Boolean = false
)

@Immutable
data class RawEpgProgram(
    val epgChannelId: String,
    val title: String,
    val description: String? = null,
    val category: String? = null,
    val startTimeEpochMs: Long,
    val endTimeEpochMs: Long,
    val iconUrl: String? = null
)

@Immutable
data class ResolvedLanguageResult(
    val languages: Set<LanguageCode>,
    val source: LanguageResolutionSource
)

@Immutable
data class EpgProgram(
    val id: Long = 0L,
    val epgChannelId: String,
    val title: String,
    val description: String? = null,
    val category: String? = null,
    val startTimeEpochMs: Long,
    val endTimeEpochMs: Long,
    val iconUrl: String? = null
) {
    fun isLiveAt(nowEpochMs: Long): Boolean =
        nowEpochMs >= startTimeEpochMs && nowEpochMs < endTimeEpochMs

    fun progressFractionAt(nowEpochMs: Long): Float {
        val duration = endTimeEpochMs - startTimeEpochMs
        if (duration <= 0L) return 0f
        return ((nowEpochMs - startTimeEpochMs).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    }
}

@Immutable
data class ChannelSummary(
    val stableKey: String,
    val profileId: String,
    val externalId: String? = null,
    val name: String,
    val channelNumber: Int? = null,
    val streamUrl: String,
    val backupUrls: List<String> = emptyList(),
    val logoUrl: String? = null,
    val category: String = "",
    val countryCode: String = "",
    val languages: List<LanguageCode> = emptyList(),
    val languageSource: LanguageResolutionSource = LanguageResolutionSource.UNSPECIFIED,
    val hasManualLanguageOverride: Boolean = false,
    val qualityTier: QualityTier = QualityTier.UNKNOWN,
    val isHevc: Boolean = false,
    val is60Fps: Boolean = false,
    val epgChannelId: String? = null,
    val currentProgram: EpgProgram? = null,
    val nextProgram: EpgProgram? = null,
    val isFavorite: Boolean = false,
    val favoriteOrder: Int? = null,
    val healthStatus: StreamHealthStatus = StreamHealthStatus.UNKNOWN,
    val isAdultOrLocked: Boolean = false,
    val httpHeaders: Map<String, String> = emptyMap(),
    val lastWatchedEpochMs: Long? = null,
    val watchCount: Int = 0
) {
    fun toPlaybackTarget(): ChannelPlaybackTarget = ChannelPlaybackTarget(
        stableKey = stableKey,
        name = name,
        channelNumber = channelNumber,
        streamUrl = streamUrl,
        backupUrls = backupUrls,
        logoUrl = logoUrl,
        category = category,
        primaryLanguage = languages.firstOrNull() ?: LanguageCode.UNSPECIFIED,
        languages = languages,
        qualityTier = qualityTier,
        epgChannelId = epgChannelId,
        currentProgramTitle = currentProgram?.title,
        nextProgramTitle = nextProgram?.title,
        currentProgramEndEpochMs = currentProgram?.endTimeEpochMs,
        httpHeaders = httpHeaders,
        isFavorite = isFavorite
    )
}

@Immutable
data class ChannelPlaybackTarget(
    val stableKey: String,
    val name: String,
    val channelNumber: Int? = null,
    val streamUrl: String,
    val backupUrls: List<String> = emptyList(),
    val logoUrl: String? = null,
    val category: String = "",
    val primaryLanguage: LanguageCode = LanguageCode.UNSPECIFIED,
    val languages: List<LanguageCode> = emptyList(),
    val qualityTier: QualityTier = QualityTier.UNKNOWN,
    val epgChannelId: String? = null,
    val currentProgramTitle: String? = null,
    val nextProgramTitle: String? = null,
    val currentProgramEndEpochMs: Long? = null,
    val httpHeaders: Map<String, String> = emptyMap(),
    val isFavorite: Boolean = false
)
