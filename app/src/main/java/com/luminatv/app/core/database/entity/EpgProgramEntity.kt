package com.luminatv.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "epg_programs",
    indices = [
        Index(value = ["profile_id", "epg_channel_id", "start_time_epoch_ms", "end_time_epoch_ms"]),
        Index(value = ["profile_id", "end_time_epoch_ms"]),
        Index(value = ["epg_channel_id", "start_time_epoch_ms"])
    ]
)
data class EpgProgramEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "profile_id")
    val profileId: String,
    @ColumnInfo(name = "epg_channel_id")
    val epgChannelId: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "description")
    val description: String?,
    @ColumnInfo(name = "category")
    val category: String?,
    @ColumnInfo(name = "start_time_epoch_ms")
    val startTimeEpochMs: Long,
    @ColumnInfo(name = "end_time_epoch_ms")
    val endTimeEpochMs: Long,
    @ColumnInfo(name = "icon_url")
    val iconUrl: String?
)
