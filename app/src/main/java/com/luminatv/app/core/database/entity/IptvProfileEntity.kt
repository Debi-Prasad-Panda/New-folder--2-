package com.luminatv.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.luminatv.app.core.model.AuthPlacement
import com.luminatv.app.core.model.SourceMode

@Entity(
    tableName = "iptv_profiles",
    indices = [Index(value = ["is_active"])]
)
data class IptvProfileEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "source_mode")
    val sourceMode: SourceMode,
    @ColumnInfo(name = "base_url")
    val baseUrl: String,
    @ColumnInfo(name = "epg_url")
    val epgUrl: String?,
    @ColumnInfo(name = "auth_placement")
    val authPlacement: AuthPlacement,
    @ColumnInfo(name = "query_param_name")
    val queryParamName: String,
    @ColumnInfo(name = "custom_header_name")
    val customHeaderName: String,
    @ColumnInfo(name = "json_field_mapping_json")
    val jsonFieldMappingJson: String,
    @ColumnInfo(name = "is_active")
    val isActive: Boolean,
    @ColumnInfo(name = "last_synced_epoch_ms")
    val lastSyncedEpochMs: Long?,
    @ColumnInfo(name = "last_channel_count")
    val lastChannelCount: Int,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long
)
