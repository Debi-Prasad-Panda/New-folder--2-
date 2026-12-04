package com.luminatv.app.data.repository

import com.luminatv.app.core.database.dao.VodDao
import com.luminatv.app.core.database.entity.SeriesEntity
import com.luminatv.app.core.database.entity.VodEntity
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.ProfileSecret
import com.luminatv.app.core.model.SeriesEpisode
import com.luminatv.app.core.model.SeriesItem
import com.luminatv.app.core.model.VodItem
import com.luminatv.app.core.security.CredentialVault
import com.luminatv.app.data.adapter.IptvAdapterFactory
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class VodRepositoryImpl @Inject constructor(
    private val vodDao: VodDao,
    private val profileRepository: ProfileRepository,
    private val credentialVault: CredentialVault,
    private val adapterFactory: IptvAdapterFactory
) : VodRepository {

    override fun observeMovies(profileId: String): Flow<List<VodItem>> =
        vodDao.observeMovies(profileId).map { list ->
            list.map { entity ->
                VodItem(
                    stableKey = entity.stableKey,
                    profileId = entity.profileId,
                    title = entity.title,
                    streamUrl = entity.streamUrl,
                    posterUrl = entity.posterUrl,
                    category = entity.category,
                    primaryLanguage = entity.primaryLanguage,
                    rating = entity.rating,
                    year = entity.year,
                    containerExtension = entity.containerExtension,
                    durationSeconds = entity.durationSeconds,
                    resumePositionMs = entity.resumePositionMs
                )
            }
        }

    override fun observeSeries(profileId: String): Flow<List<SeriesItem>> =
        vodDao.observeSeries(profileId).map { list ->
            list.map { entity ->
                SeriesItem(
                    stableKey = entity.stableKey,
                    profileId = entity.profileId,
                    seriesId = entity.seriesId,
                    title = entity.title,
                    posterUrl = entity.posterUrl,
                    category = entity.category,
                    primaryLanguage = entity.primaryLanguage,
                    rating = entity.rating,
                    year = entity.year,
                    plot = entity.plot
                )
            }
        }

    override suspend fun syncVodAndSeries(profileId: String): Result<Unit> {
        val (profile, secret) = loadProfileAndSecret(profileId)
            ?: return Result.failure(IllegalStateException("Profile not found"))
        val adapter = adapterFactory.get(profile.sourceMode)

        val moviesResult = adapter.fetchVodStreams(profile, secret)
        moviesResult.getOrNull()?.let { movies ->
            vodDao.deleteMoviesForProfile(profileId)
            if (movies.isNotEmpty()) {
                vodDao.upsertMovies(
                    movies.map {
                        VodEntity(
                            stableKey = it.stableKey,
                            profileId = it.profileId,
                            title = it.title,
                            streamUrl = it.streamUrl,
                            posterUrl = it.posterUrl,
                            category = it.category,
                            primaryLanguage = it.primaryLanguage,
                            rating = it.rating,
                            year = it.year,
                            containerExtension = it.containerExtension,
                            durationSeconds = it.durationSeconds,
                            resumePositionMs = it.resumePositionMs
                        )
                    }
                )
            }
        }

        val seriesResult = adapter.fetchSeries(profile, secret)
        seriesResult.getOrNull()?.let { series ->
            vodDao.deleteSeriesForProfile(profileId)
            if (series.isNotEmpty()) {
                vodDao.upsertSeries(
                    series.map {
                        SeriesEntity(
                            stableKey = it.stableKey,
                            profileId = it.profileId,
                            seriesId = it.seriesId,
                            title = it.title,
                            posterUrl = it.posterUrl,
                            category = it.category,
                            primaryLanguage = it.primaryLanguage,
                            rating = it.rating,
                            year = it.year,
                            plot = it.plot
                        )
                    }
                )
            }
        }

        return Result.success(Unit)
    }

    override suspend fun fetchSeriesEpisodes(
        profileId: String,
        seriesId: String
    ): Result<List<SeriesEpisode>> {
        val (profile, secret) = loadProfileAndSecret(profileId)
            ?: return Result.failure(IllegalStateException("Profile not found"))
        val adapter = adapterFactory.get(profile.sourceMode)
        return adapter.fetchSeriesEpisodes(profile, secret, seriesId)
    }

    override suspend fun updateResumePosition(stableKey: String, positionMs: Long) {
        vodDao.updateResumePosition(stableKey, positionMs)
    }

    private suspend fun loadProfileAndSecret(profileId: String): Pair<IptvProfile, ProfileSecret>? {
        val profile = profileRepository.getProfile(profileId)
            ?: profileRepository.getActiveProfile()?.takeIf { it.id == profileId }
            ?: return null
        val secret = credentialVault.getSecret(profileId) ?: ProfileSecret()
        return profile to secret
    }
}
