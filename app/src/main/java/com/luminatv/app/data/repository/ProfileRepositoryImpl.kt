package com.luminatv.app.data.repository

import androidx.room.withTransaction
import com.luminatv.app.core.database.LuminaDatabase
import com.luminatv.app.core.database.converter.DatabaseJsonSerializer
import com.luminatv.app.core.database.dao.ChannelDao
import com.luminatv.app.core.database.dao.EpgDao
import com.luminatv.app.core.database.dao.ProfileDao
import com.luminatv.app.core.database.dao.StreamHealthDao
import com.luminatv.app.core.database.dao.UserLibraryDao
import com.luminatv.app.core.database.entity.IptvProfileEntity
import com.luminatv.app.core.database.query.FilterQueryBuilderImpl
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.ProfileSecret
import com.luminatv.app.core.security.CredentialVault
import com.luminatv.app.data.preferences.UserPreferencesRepository
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class ProfileRepositoryImpl internal constructor(
    private val database: LuminaDatabase,
    private val profileDao: ProfileDao,
    private val channelDao: ChannelDao,
    private val epgDao: EpgDao,
    private val userLibraryDao: UserLibraryDao,
    private val streamHealthDao: StreamHealthDao,
    private val credentialVault: CredentialVault,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val clock: () -> Long = { System.currentTimeMillis() }
) : ProfileRepository {

    @Inject
    constructor(
        database: LuminaDatabase,
        profileDao: ProfileDao,
        channelDao: ChannelDao,
        epgDao: EpgDao,
        userLibraryDao: UserLibraryDao,
        streamHealthDao: StreamHealthDao,
        credentialVault: CredentialVault,
        userPreferencesRepository: UserPreferencesRepository
    ) : this(
        database = database,
        profileDao = profileDao,
        channelDao = channelDao,
        epgDao = epgDao,
        userLibraryDao = userLibraryDao,
        streamHealthDao = streamHealthDao,
        credentialVault = credentialVault,
        userPreferencesRepository = userPreferencesRepository,
        clock = { System.currentTimeMillis() }
    )

    override fun observeProfiles(): Flow<List<IptvProfile>> {
        return profileDao.observeProfiles().map { entities ->
            entities.map { it.toModel() }
        }
    }

    override fun observeActiveProfile(): Flow<IptvProfile?> {
        return profileDao.observeActiveProfile().map { it?.toModel() }
    }

    override suspend fun getActiveProfile(): IptvProfile? {
        return profileDao.getActiveProfile()?.toModel()
    }

    override suspend fun getProfile(profileId: String): IptvProfile? {
        return profileDao.getProfile(profileId)?.toModel()
    }

    override suspend fun getProfileWithSecret(profileId: String): Pair<IptvProfile, ProfileSecret>? {
        val profile = profileDao.getProfile(profileId)?.toModel() ?: return null
        val secret = credentialVault.getSecret(profile.id) ?: ProfileSecret()
        return profile to secret
    }

    override suspend fun saveProfile(
        profile: IptvProfile,
        secret: ProfileSecret,
        setActive: Boolean
    ): IptvProfile {
        val resolvedId = profile.id.trim().ifEmpty { UUID.randomUUID().toString() }
        val existing = profileDao.getProfile(resolvedId)
        val createdAt = when {
            profile.createdAtEpochMs > 0L -> profile.createdAtEpochMs
            existing != null -> existing.createdAtEpochMs
            else -> clock()
        }
        val shouldActivate = setActive || profile.isActive || profileDao.getActiveProfile() == null
        val savedProfile = profile.copy(
            id = resolvedId,
            isActive = shouldActivate,
            createdAtEpochMs = createdAt
        )

        credentialVault.saveSecret(resolvedId, secret)

        database.withTransaction {
            profileDao.upsertProfile(savedProfile.toEntity())
            if (shouldActivate) {
                profileDao.setActiveProfile(resolvedId)
            }
        }

        if (shouldActivate) {
            userPreferencesRepository.setActiveProfileId(resolvedId)
        }
        return savedProfile
    }

    override suspend fun setActiveProfile(profileId: String) {
        val exists = profileDao.getProfile(profileId) ?: return
        profileDao.setActiveProfile(exists.id)
        userPreferencesRepository.setActiveProfileId(exists.id)
    }

    override suspend fun updateSyncMetadata(
        profileId: String,
        syncedAtEpochMs: Long,
        channelCount: Int,
        discoveredEpgUrl: String?
    ) {
        profileDao.updateSyncMetadata(
            profileId = profileId,
            syncedAtEpochMs = syncedAtEpochMs,
            channelCount = channelCount,
            discoveredEpgUrl = discoveredEpgUrl?.takeIf { it.isNotBlank() }
        )
    }

    override suspend fun deleteProfile(profileId: String) {
        credentialVault.deleteSecret(profileId)
        var promotedId: String? = null
        database.withTransaction {
            val wasActive = profileDao.getProfile(profileId)?.isActive == true
            channelDao.deleteChannelsForProfile(profileId)
            channelDao.deleteManualOverridesForProfile(profileId)
            epgDao.deleteProgramsForProfile(profileId)
            userLibraryDao.deleteFavoritesForProfile(profileId)
            userLibraryDao.clearWatchHistory(profileId)
            userLibraryDao.deleteCustomListItemsByProfilePrefix(
                FilterQueryBuilderImpl.escapeSqlLike("$profileId:")
            )
            streamHealthDao.deleteHealthForProfile(profileId)
            profileDao.deleteProfile(profileId)

            if (wasActive) {
                promotedId = profileDao.getMostRecentProfileId()
                promotedId?.let { nextId ->
                    profileDao.setActiveProfile(nextId)
                }
            }
        }
        val activeAfter = profileDao.getActiveProfile()?.id ?: promotedId
        userPreferencesRepository.setActiveProfileId(activeAfter)
    }

    private fun IptvProfileEntity.toModel(): IptvProfile = IptvProfile(
        id = id,
        name = name,
        sourceMode = sourceMode,
        baseUrl = baseUrl,
        epgUrl = epgUrl,
        authPlacement = authPlacement,
        queryParamName = queryParamName,
        customHeaderName = customHeaderName,
        jsonFieldMapping = DatabaseJsonSerializer.decodeJsonFieldMapping(jsonFieldMappingJson),
        isActive = isActive,
        lastSyncedEpochMs = lastSyncedEpochMs,
        lastChannelCount = lastChannelCount,
        createdAtEpochMs = createdAtEpochMs
    )

    private fun IptvProfile.toEntity(): IptvProfileEntity = IptvProfileEntity(
        id = id,
        name = name,
        sourceMode = sourceMode,
        baseUrl = baseUrl,
        epgUrl = epgUrl,
        authPlacement = authPlacement,
        queryParamName = queryParamName,
        customHeaderName = customHeaderName,
        jsonFieldMappingJson = DatabaseJsonSerializer.encodeJsonFieldMapping(jsonFieldMapping),
        isActive = isActive,
        lastSyncedEpochMs = lastSyncedEpochMs,
        lastChannelCount = lastChannelCount,
        createdAtEpochMs = createdAtEpochMs
    )
}
