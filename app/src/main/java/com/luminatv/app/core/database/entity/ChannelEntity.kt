package com.luminatv.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.luminatv.app.core.model.LanguageResolutionSource
import com.luminatv.app.core.model.QualityTier

@Entity(
    tableName = "channels",
    indices = [
        Index(value = ["profile_id"]),
        Index(value = ["profile_id", "country_code"]),
        Index(value = ["profile_id", "normalized_category"]),
        Index(value = ["profile_id", "epg_channel_id"]),
        Index(value = ["profile_id", "quality_tier"]),
        Index(value = ["profile_id", "is_adult_or_locked"])
    ]
)
data class ChannelEntity(
    @PrimaryKey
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
    val lastSyncedAt: Long
)
