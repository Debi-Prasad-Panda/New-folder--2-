package com.luminatv.app.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.luminatv.app.core.model.LanguageCode

@Entity(
    tableName = "series_items",
    indices = [
        Index(value = ["profileId"]),
        Index(value = ["profileId", "category"]),
        Index(value = ["profileId", "primaryLanguage"])
    ]
)
data class SeriesEntity(
    @PrimaryKey val stableKey: String,
    val profileId: String,
    val seriesId: String,
    val title: String,
    val posterUrl: String?,
    val category: String,
    val primaryLanguage: LanguageCode,
    val rating: String?,
    val year: String?,
    val plot: String?
)
