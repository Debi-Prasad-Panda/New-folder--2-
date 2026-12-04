package com.luminatv.app.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class VodMediaType {
    MOVIE,
    SERIES
}

@Serializable
data class VodItem(
    val stableKey: String,
    val profileId: String,
    val title: String,
    val streamUrl: String,
    val posterUrl: String? = null,
    val category: String = "Uncategorized",
    val primaryLanguage: LanguageCode = LanguageCode.UNSPECIFIED,
    val rating: String? = null,
    val year: String? = null,
    val containerExtension: String? = null,
    val durationSeconds: Int? = null,
    val resumePositionMs: Long = 0L
)

@Serializable
data class SeriesItem(
    val stableKey: String,
    val profileId: String,
    val seriesId: String,
    val title: String,
    val posterUrl: String? = null,
    val category: String = "Uncategorized",
    val primaryLanguage: LanguageCode = LanguageCode.UNSPECIFIED,
    val rating: String? = null,
    val year: String? = null,
    val plot: String? = null
)

@Serializable
data class SeriesEpisode(
    val id: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val streamUrl: String,
    val containerExtension: String? = null,
    val durationSeconds: Int? = null,
    val resumePositionMs: Long = 0L
)
