package com.luminatv.app.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.luminatv.app.core.model.LanguageCode

@Entity(
    tableName = "vod_items",
    indices = [
        Index(value = ["profileId"]),
        Index(value = ["profileId", "category"]),
        Index(value = ["profileId", "primaryLanguage"])
    ]
)
data class VodEntity(
    @PrimaryKey val stableKey: String,
    val profileId: String,
    val title: String,
    val streamUrl: String,
    val posterUrl: String?,
    val category: String,
    val primaryLanguage: LanguageCode,
    val rating: String?,
    val year: String?,
    val containerExtension: String?,
    val durationSeconds: Int?,
    val resumePositionMs: Long = 0L
)
