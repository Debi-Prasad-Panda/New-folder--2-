package com.luminatv.app.data.repository

import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.ProfileSecret
import kotlinx.coroutines.flow.Flow

interface ProfileRepository {
    fun observeProfiles(): Flow<List<IptvProfile>>
    fun observeActiveProfile(): Flow<IptvProfile?>
    suspend fun getActiveProfile(): IptvProfile?
    suspend fun getProfile(profileId: String): IptvProfile?
    suspend fun getProfileWithSecret(profileId: String): Pair<IptvProfile, ProfileSecret>?
    suspend fun saveProfile(
        profile: IptvProfile,
        secret: ProfileSecret,
        setActive: Boolean = true
    ): IptvProfile
    suspend fun setActiveProfile(profileId: String)
    suspend fun updateSyncMetadata(
        profileId: String,
        syncedAtEpochMs: Long,
        channelCount: Int,
        discoveredEpgUrl: String? = null
    )
    suspend fun deleteProfile(profileId: String)
}
