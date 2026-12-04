package com.luminatv.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import com.luminatv.app.core.model.LanguageCode

@Entity(
    tableName = "channel_languages",
    primaryKeys = ["channel_stable_key", "language_code"],
    foreignKeys = [
        ForeignKey(
            entity = ChannelEntity::class,
            parentColumns = ["stable_key"],
            childColumns = ["channel_stable_key"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["language_code", "channel_stable_key"]),
        Index(value = ["channel_stable_key"])
    ]
)
data class ChannelLanguageCrossRef(
    @ColumnInfo(name = "channel_stable_key")
    val channelStableKey: String,
    @ColumnInfo(name = "language_code")
    val languageCode: LanguageCode,
    @ColumnInfo(name = "priority_index")
    val priorityIndex: Int
)
