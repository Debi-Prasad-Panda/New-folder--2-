package com.luminatv.app.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.luminatv.app.core.database.entity.IptvProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileDao {

    @Query("SELECT * FROM iptv_profiles ORDER BY is_active DESC, created_at_epoch_ms ASC")
    fun observeProfiles(): Flow<List<IptvProfileEntity>>

    @Query("SELECT * FROM iptv_profiles WHERE is_active = 1 LIMIT 1")
    fun observeActiveProfile(): Flow<IptvProfileEntity?>

    @Query("SELECT id FROM iptv_profiles WHERE is_active = 1 LIMIT 1")
    fun observeActiveProfileId(): Flow<String?>

    @Query("SELECT * FROM iptv_profiles WHERE is_active = 1 LIMIT 1")
    suspend fun getActiveProfile(): IptvProfileEntity?

    @Query("SELECT * FROM iptv_profiles WHERE id = :profileId LIMIT 1")
    suspend fun getProfile(profileId: String): IptvProfileEntity?

    @Query("SELECT id FROM iptv_profiles ORDER BY created_at_epoch_ms DESC LIMIT 1")
    suspend fun getMostRecentProfileId(): String?

    @Upsert
    suspend fun upsertProfile(profile: IptvProfileEntity)

    @Query("UPDATE iptv_profiles SET is_active = CASE WHEN id = :profileId THEN 1 ELSE 0 END")
    suspend fun setActiveProfile(profileId: String)

    @Query(
        """
        UPDATE iptv_profiles
        SET last_synced_epoch_ms = :syncedAtEpochMs,
            last_channel_count = :channelCount,
            epg_url = COALESCE(:discoveredEpgUrl, epg_url)
        WHERE id = :profileId
        """
    )
    suspend fun updateSyncMetadata(
        profileId: String,
        syncedAtEpochMs: Long,
        channelCount: Int,
        discoveredEpgUrl: String?
    )

    @Query("DELETE FROM iptv_profiles WHERE id = :profileId")
    suspend fun deleteProfile(profileId: String)
}
