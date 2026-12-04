package com.luminatv.app.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.luminatv.app.core.database.entity.EpgProgramEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface EpgDao {

    @Query("SELECT EXISTS(SELECT 1 FROM epg_programs WHERE (:profileId IS NULL OR profile_id = :profileId))")
    fun observeHasEpgData(profileId: String?): Flow<Boolean>

    @Query(
        """
        SELECT * FROM epg_programs
        WHERE profile_id = :profileId
          AND epg_channel_id IN (:epgChannelIds)
          AND end_time_epoch_ms > :windowStartEpochMs
          AND start_time_epoch_ms < :windowEndEpochMs
        ORDER BY epg_channel_id ASC, start_time_epoch_ms ASC
        """
    )
    fun observeProgramsInWindow(
        profileId: String,
        epgChannelIds: List<String>,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long
    ): Flow<List<EpgProgramEntity>>

    @Query(
        """
        SELECT * FROM epg_programs
        WHERE profile_id = :profileId
          AND epg_channel_id = :epgChannelId
          AND end_time_epoch_ms > :windowStartEpochMs
          AND start_time_epoch_ms < :windowEndEpochMs
        ORDER BY start_time_epoch_ms ASC
        """
    )
    fun observeProgramsForChannel(
        profileId: String,
        epgChannelId: String,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long
    ): Flow<List<EpgProgramEntity>>

    @Query(
        """
        SELECT * FROM epg_programs
        WHERE profile_id = :profileId
          AND epg_channel_id IN (:epgChannelIds)
          AND end_time_epoch_ms > :nowEpochMs
          AND start_time_epoch_ms <= :lookaheadEndEpochMs
        ORDER BY epg_channel_id ASC, start_time_epoch_ms ASC
        """
    )
    suspend fun getCurrentAndUpcomingPrograms(
        profileId: String,
        epgChannelIds: List<String>,
        nowEpochMs: Long,
        lookaheadEndEpochMs: Long
    ): List<EpgProgramEntity>

    @Query(
        """
        SELECT * FROM epg_programs
        WHERE profile_id = :profileId
          AND end_time_epoch_ms > :nowEpochMs
        ORDER BY start_time_epoch_ms ASC
        """
    )
    fun observeActiveAndUpcomingForProfile(
        profileId: String,
        nowEpochMs: Long
    ): Flow<List<EpgProgramEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPrograms(programs: List<EpgProgramEntity>)

    @Query("DELETE FROM epg_programs WHERE profile_id = :profileId")
    suspend fun deleteProgramsForProfile(profileId: String)
}
