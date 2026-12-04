package com.luminatv.app.data.repository

import com.luminatv.app.core.model.SeriesEpisode
import com.luminatv.app.core.model.SeriesItem
import com.luminatv.app.core.model.VodItem
import kotlinx.coroutines.flow.Flow

interface VodRepository {
    fun observeMovies(profileId: String): Flow<List<VodItem>>
    fun observeSeries(profileId: String): Flow<List<SeriesItem>>
    suspend fun syncVodAndSeries(profileId: String): Result<Unit>
    suspend fun fetchSeriesEpisodes(profileId: String, seriesId: String): Result<List<SeriesEpisode>>
    suspend fun updateResumePosition(stableKey: String, positionMs: Long)
}
