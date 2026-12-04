package com.luminatv.app.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.luminatv.app.core.database.entity.SeriesEntity
import com.luminatv.app.core.database.entity.VodEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface VodDao {

    @Query("SELECT * FROM vod_items WHERE profileId = :profileId ORDER BY title ASC")
    fun observeMovies(profileId: String): Flow<List<VodEntity>>

    @Query("SELECT * FROM series_items WHERE profileId = :profileId ORDER BY title ASC")
    fun observeSeries(profileId: String): Flow<List<SeriesEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMovies(items: List<VodEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSeries(items: List<SeriesEntity>)

    @Query("DELETE FROM vod_items WHERE profileId = :profileId")
    suspend fun deleteMoviesForProfile(profileId: String)

    @Query("DELETE FROM series_items WHERE profileId = :profileId")
    suspend fun deleteSeriesForProfile(profileId: String)

    @Query("UPDATE vod_items SET resumePositionMs = :positionMs WHERE stableKey = :stableKey")
    suspend fun updateResumePosition(stableKey: String, positionMs: Long)
}
