package com.luminatv.app.data.sync

import com.luminatv.app.core.model.LanguageResolutionSource
import com.luminatv.app.core.model.ProfileSecret
import com.luminatv.app.core.network.IptvHttpException
import com.luminatv.app.core.network.PlaylistParseException
import com.luminatv.app.core.network.XtreamAuthException
import com.luminatv.app.core.network.redactUrlSecrets
import com.luminatv.app.core.security.CredentialVault
import com.luminatv.app.data.adapter.IptvAdapterFactory
import com.luminatv.app.data.classifier.CategoryNormalizer
import com.luminatv.app.data.classifier.CountryNormalizer
import com.luminatv.app.data.classifier.LanguageResolver
import com.luminatv.app.data.classifier.QualityNormalizer
import com.luminatv.app.data.preferences.UserPreferencesRepository
import com.luminatv.app.data.repository.ChannelRepository
import com.luminatv.app.data.repository.EpgRepository
import com.luminatv.app.data.repository.ProfileRepository
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@Singleton
class PlaylistSyncCoordinator internal constructor(
    private val profileRepository: ProfileRepository,
    private val credentialVault: CredentialVault,
    private val adapterFactory: IptvAdapterFactory,
    private val channelRepository: ChannelRepository,
    private val epgRepository: EpgRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val languageResolver: LanguageResolver,
    private val countryNormalizer: CountryNormalizer,
    private val categoryNormalizer: CategoryNormalizer,
    private val qualityNormalizer: QualityNormalizer,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    @Inject
    constructor(
        profileRepository: ProfileRepository,
        credentialVault: CredentialVault,
        adapterFactory: IptvAdapterFactory,
        channelRepository: ChannelRepository,
        epgRepository: EpgRepository,
        userPreferencesRepository: UserPreferencesRepository,
        languageResolver: LanguageResolver,
        countryNormalizer: CountryNormalizer,
        categoryNormalizer: CategoryNormalizer,
        qualityNormalizer: QualityNormalizer
    ) : this(
        profileRepository = profileRepository,
        credentialVault = credentialVault,
        adapterFactory = adapterFactory,
        channelRepository = channelRepository,
        epgRepository = epgRepository,
        userPreferencesRepository = userPreferencesRepository,
        languageResolver = languageResolver,
        countryNormalizer = countryNormalizer,
        categoryNormalizer = categoryNormalizer,
        qualityNormalizer = qualityNormalizer,
        clock = { System.currentTimeMillis() }
    )

    suspend fun syncProfile(profileId: String? = null): SyncResult {
        val startMs = clock()
        val profile = resolveTargetProfile(profileId)
            ?: return SyncResult.Failure(
                message = "No active IPTV profile configured",
                isTransient = false
            )

        val secret = try {
            credentialVault.getSecret(profile.id) ?: ProfileSecret()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            return SyncResult.Failure(
                message = redactErrorMessage(t.message ?: "Failed to read profile credentials"),
                isTransient = false,
                throwable = t
            )
        }

        val adapter = adapterFactory.get(profile.sourceMode)
        val playlistFetch = adapter.fetchPlaylist(profile, secret)
        val playlistResult = playlistFetch.getOrElse { error ->
            if (error is CancellationException) throw error
            return SyncResult.Failure(
                message = redactErrorMessage(error.message ?: "Playlist sync failed"),
                isTransient = isTransientError(error),
                throwable = error
            )
        }

        val effectiveProfile = if (
            profile.epgUrl.isNullOrBlank() &&
            !playlistResult.discoveredEpgUrl.isNullOrBlank()
        ) {
            profile.copy(epgUrl = playlistResult.discoveredEpgUrl)
        } else {
            profile
        }

        val overrides = channelRepository.getManualLanguageOverrides(profile.id)
        val classifiedRecords = withContext(Dispatchers.Default) {
            val seenKeys = HashSet<String>(playlistResult.channels.size)
            playlistResult.channels.map { raw ->
                val stableKey = ChannelStableKeyGenerator.generate(profile.id, raw, seenKeys)
                val manualOverride = overrides[stableKey]
                val resolvedLang = languageResolver.resolve(raw, manualOverride)
                val countryCode = countryNormalizer.normalize(raw, resolvedLang.languages)
                val category = categoryNormalizer.normalize(
                    rawCategory = raw.category,
                    channelName = raw.name,
                    isAdultOrLocked = raw.isAdultOrLocked
                )
                val quality = qualityNormalizer.normalize(raw.qualityHint, raw.name)
                val callSign = raw.externalId?.trim()?.takeIf { it.isNotEmpty() }
                    ?: raw.epgChannelId?.substringBefore('.')?.trim()?.takeIf { it.isNotEmpty() }

                ClassifiedChannelRecord(
                    stableKey = stableKey,
                    profileId = profile.id,
                    externalId = raw.externalId,
                    name = raw.name,
                    channelNumber = raw.channelNumber,
                    streamUrl = raw.streamUrl,
                    backupUrls = raw.backupUrls,
                    logoUrl = raw.logoUrl,
                    category = category,
                    groupTitle = raw.category?.trim().orEmpty(),
                    callSign = callSign,
                    countryCode = countryCode,
                    languages = resolvedLang.languages,
                    languageSource = resolvedLang.source,
                    hasManualLanguageOverride = resolvedLang.source == LanguageResolutionSource.USER_OVERRIDE,
                    qualityTier = quality.tier,
                    isHevc = quality.isHevc,
                    is60Fps = quality.is60Fps,
                    epgChannelId = raw.epgChannelId,
                    httpHeaders = raw.httpHeaders,
                    isAdultOrLocked = raw.isAdultOrLocked
                )
            }
        }

        val syncedAtMs = clock()
        channelRepository.replaceClassifiedChannels(
            profileId = profile.id,
            channels = classifiedRecords,
            syncedAtEpochMs = syncedAtMs
        )

        val epgCount = handleEpgSync(
            adapter = adapter,
            profile = effectiveProfile,
            secret = secret,
            nowMs = syncedAtMs
        )

        profileRepository.updateSyncMetadata(
            profileId = profile.id,
            syncedAtEpochMs = syncedAtMs,
            channelCount = classifiedRecords.size,
            discoveredEpgUrl = effectiveProfile.epgUrl
        )

        val durationMs = (clock() - startMs).coerceAtLeast(0L)
        return SyncResult.Success(
            profileId = profile.id,
            channelCount = classifiedRecords.size,
            epgProgramCount = epgCount,
            durationMs = durationMs
        )
    }

    private suspend fun resolveTargetProfile(profileId: String?) = when {
        !profileId.isNullOrBlank() -> profileRepository.getProfile(profileId.trim())
        else -> {
            val prefProfileId = userPreferencesRepository.preferences.first().activeProfileId
            prefProfileId?.let { profileRepository.getProfile(it) }
                ?: profileRepository.getActiveProfile()
        }
    }

    private suspend fun handleEpgSync(
        adapter: com.luminatv.app.data.adapter.IptvSourceAdapter,
        profile: com.luminatv.app.core.model.IptvProfile,
        secret: ProfileSecret,
        nowMs: Long
    ): Int {
        val epgFetch = adapter.fetchEpg(profile, secret)
        return epgFetch.fold(
            onSuccess = { programs ->
                if (programs.isNotEmpty()) {
                    epgRepository.replaceEpgPrograms(
                        profileId = profile.id,
                        programs = programs,
                        retainFromEpochMs = nowMs - EpgRepository.DEFAULT_RETENTION_WINDOW_MS
                    )
                } else {
                    epgRepository.clearProfileEpg(profile.id)
                    0
                }
            },
            onFailure = { error ->
                if (error is CancellationException) throw error
                // Preserve existing channels if EPG fetch fails.
                0
            }
        )
    }

    private fun isTransientError(t: Throwable): Boolean = when (t) {
        is IptvHttpException -> t.statusCode >= 500 || t.statusCode == 429 || t.statusCode == 408
        is XtreamAuthException -> false
        is PlaylistParseException -> false
        is IllegalArgumentException -> false
        is IOException -> true
        else -> false
    }

    internal companion object {
        private val URL_SUBSTRING_REGEX = Regex("(?i)(?:https?|rtsp|rtmp)://\\S+")

        internal fun redactErrorMessage(message: String): String {
            val replaced = URL_SUBSTRING_REGEX.replace(message) { match ->
                redactUrlSecrets(match.value)
            }
            return redactUrlSecrets(replaced)
        }
    }
}
