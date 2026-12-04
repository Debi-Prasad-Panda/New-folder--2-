package com.luminatv.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "favorites",
    indices = [Index(value = ["profile_id", "sort_order"])]
)
data class FavoriteEntity(
    @PrimaryKey
    @ColumnInfo(name = "channel_stable_key")
    val channelStableKey: String,
    @ColumnInfo(name = "profile_id")
    val profileId: String,
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int,
    @ColumnInfo(name = "added_at_epoch_ms")
    val addedAtEpochMs: Long
)
