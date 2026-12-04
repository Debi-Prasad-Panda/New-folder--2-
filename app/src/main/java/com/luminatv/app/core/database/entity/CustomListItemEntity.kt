package com.luminatv.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "custom_list_items",
    primaryKeys = ["list_id", "channel_stable_key"],
    foreignKeys = [
        ForeignKey(
            entity = CustomListEntity::class,
            parentColumns = ["id"],
            childColumns = ["list_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["list_id", "sort_order"]),
        Index(value = ["channel_stable_key"])
    ]
)
data class CustomListItemEntity(
    @ColumnInfo(name = "list_id")
    val listId: Long,
    @ColumnInfo(name = "channel_stable_key")
    val channelStableKey: String,
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int,
    @ColumnInfo(name = "added_at_epoch_ms")
    val addedAtEpochMs: Long
)
