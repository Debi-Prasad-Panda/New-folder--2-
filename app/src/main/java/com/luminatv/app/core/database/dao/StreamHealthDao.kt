package com.luminatv.app.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.luminatv.app.core.database.entity.StreamHealthEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface StreamHealthDao {

    @Query("SELECT * FROM stream_health WHERE profile_id = :profileId")
    fun observeHealthForProfile(profileId: String): Flow<List<StreamHealthEntity>>

    @Upsert
    suspend fun upsertHealth(entries: List<StreamHealthEntity>)

    @Query("DELETE FROM stream_health WHERE profile_id = :profileId AND channel_stable_key NOT IN (SELECT stable_key FROM channels WHERE profile_id = :profileId)")
    suspend fun pruneOrphanedHealth(profileId: String)

    @Query("DELETE FROM stream_health WHERE profile_id = :profileId")
    suspend fun deleteHealthForProfile(profileId: String)
}
