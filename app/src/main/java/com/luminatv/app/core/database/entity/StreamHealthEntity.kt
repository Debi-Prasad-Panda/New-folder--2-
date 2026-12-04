package com.luminatv.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.luminatv.app.core.model.StreamHealthStatus

@Entity(
    tableName = "stream_health",
    indices = [Index(value = ["profile_id", "status"])]
)
data class StreamHealthEntity(
    @PrimaryKey
    @ColumnInfo(name = "channel_stable_key")
    val channelStableKey: String,
    @ColumnInfo(name = "profile_id")
    val profileId: String,
    @ColumnInfo(name = "status")
    val status: StreamHealthStatus,
    @ColumnInfo(name = "http_status_code")
    val httpStatusCode: Int?,
    @ColumnInfo(name = "latency_ms")
    val latencyMs: Long?,
    @ColumnInfo(name = "error_message")
    val errorMessage: String?,
    @ColumnInfo(name = "checked_at_epoch_ms")
    val checkedAtEpochMs: Long
)
