package com.luminatv.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "watch_history",
    indices = [
        Index(value = ["profile_id", "last_watched_at"]),
        Index(value = ["profile_id", "watch_count"])
    ]
)
data class WatchHistoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "channel_stable_key")
    val channelStableKey: String,
    @ColumnInfo(name = "profile_id")
    val profileId: String,
    @ColumnInfo(name = "last_watched_at")
    val lastWatchedAt: Long,
    @ColumnInfo(name = "watch_count")
    val watchCount: Int,
    @ColumnInfo(name = "last_duration_ms")
    val lastDurationMs: Long = 0L
)
