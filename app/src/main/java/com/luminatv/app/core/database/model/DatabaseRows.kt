package com.luminatv.app.core.database.model

import androidx.room.ColumnInfo
import com.luminatv.app.core.model.LanguageResolutionSource
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.StreamHealthStatus

data class ChannelQueryRow(
    @ColumnInfo(name = "stable_key")
    val stableKey: String,
    @ColumnInfo(name = "profile_id")
    val profileId: String,
    @ColumnInfo(name = "external_id")
    val externalId: String?,
    @ColumnInfo(name = "channel_number")
    val channelNumber: Int?,
    @ColumnInfo(name = "channel_number_text")
    val channelNumberText: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "call_sign")
    val callSign: String?,
    @ColumnInfo(name = "stream_url")
    val streamUrl: String,
    @ColumnInfo(name = "backup_urls_json")
    val backupUrlsJson: String,
    @ColumnInfo(name = "headers_json")
    val headersJson: String,
    @ColumnInfo(name = "logo_url")
    val logoUrl: String?,
    @ColumnInfo(name = "group_title")
    val groupTitle: String,
    @ColumnInfo(name = "normalized_category")
    val normalizedCategory: String,
    @ColumnInfo(name = "country_code")
    val countryCode: String,
    @ColumnInfo(name = "quality_tier")
    val qualityTier: QualityTier,
    @ColumnInfo(name = "is_hevc")
    val isHevc: Boolean,
    @ColumnInfo(name = "is_60_fps")
    val is60Fps: Boolean,
    @ColumnInfo(name = "epg_channel_id")
    val epgChannelId: String?,
    @ColumnInfo(name = "language_resolution_source")
    val languageResolutionSource: LanguageResolutionSource,
    @ColumnInfo(name = "is_adult_or_locked")
    val isAdultOrLocked: Boolean,
    @ColumnInfo(name = "last_synced_at")
    val lastSyncedAt: Long,
    @ColumnInfo(name = "language_codes_csv")
    val languageCodesCsv: String?,
    @ColumnInfo(name = "has_manual_override")
    val hasManualOverride: Boolean,
    @ColumnInfo(name = "is_favorite")
    val isFavorite: Boolean,
    @ColumnInfo(name = "favorite_sort_order")
    val favoriteSortOrder: Int?,
    @ColumnInfo(name = "health_status")
    val healthStatus: StreamHealthStatus?,
    @ColumnInfo(name = "last_watched_at")
    val lastWatchedAt: Long?,
    @ColumnInfo(name = "watch_count")
    val watchCount: Int?
)

data class LanguageFacetRow(
    @ColumnInfo(name = "language_code")
    val languageCode: String,
    @ColumnInfo(name = "channel_count")
    val channelCount: Int,
    @ColumnInfo(name = "is_preferred")
    val isPreferred: Int
)

data class CountryFacetRow(
    @ColumnInfo(name = "country_code")
    val countryCode: String,
    @ColumnInfo(name = "channel_count")
    val channelCount: Int
)

data class CategoryFacetRow(
    @ColumnInfo(name = "category")
    val category: String,
    @ColumnInfo(name = "channel_count")
    val channelCount: Int
)

data class CustomListWithCountRow(
    @ColumnInfo(name = "id")
    val id: Long,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "channel_count")
    val channelCount: Int
)

data class ChannelHealthRow(
    @ColumnInfo(name = "stable_key")
    val stableKey: String,
    @ColumnInfo(name = "profile_id")
    val profileId: String,
    @ColumnInfo(name = "stream_url")
    val streamUrl: String,
    @ColumnInfo(name = "headers_json")
    val headersJson: String
)
