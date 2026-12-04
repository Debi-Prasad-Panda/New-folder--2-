package com.luminatv.app.testing

import com.luminatv.app.core.model.CategoryFacetCount
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelSortOrder
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.core.model.ConnectionPreview
import com.luminatv.app.core.model.CountryFacetCount
import com.luminatv.app.core.model.EpgProgram
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageFacetCount
import com.luminatv.app.core.model.LanguageMatchMode
import com.luminatv.app.core.model.ProfileSecret
import com.luminatv.app.core.model.RawChannel
import com.luminatv.app.core.model.RawEpgProgram
import com.luminatv.app.core.model.SavedFilterPreset
import com.luminatv.app.core.model.SyncInterval
import com.luminatv.app.core.model.ThemeMode
import com.luminatv.app.core.model.BufferProfile
import com.luminatv.app.core.model.ChannelViewMode
import com.luminatv.app.core.model.DataSaverCap
import com.luminatv.app.data.preferences.UserPreferences
import com.luminatv.app.data.preferences.UserPreferencesRepository
import com.luminatv.app.data.repository.ChannelHealthTarget
import com.luminatv.app.data.repository.ChannelRepository
import com.luminatv.app.data.repository.CustomChannelList
import com.luminatv.app.data.repository.EpgRepository
import com.luminatv.app.data.repository.ProfileRepository
import com.luminatv.app.data.repository.StreamHealthUpdate
import com.luminatv.app.data.sync.ClassifiedChannelRecord
import com.luminatv.app.data.sync.HealthCheckProgress
import com.luminatv.app.data.sync.SyncRepository
import com.luminatv.app.data.sync.SyncResult
import com.luminatv.app.data.sync.SyncStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class FakeUserPreferencesRepository(
    initial: UserPreferences = UserPreferences()
) : UserPreferencesRepository {
    private val state = MutableStateFlow(initial)
    override val preferences: Flow<UserPreferences> = state.asStateFlow()

    val current: UserPreferences get() = state.value

    override suspend fun setThemeMode(mode: ThemeMode) {
        state.update { it.copy(themeMode = mode) }
    }

    override suspend fun setPreferredLanguages(languages: Set<LanguageCode>) {
        state.update { it.copy(preferredLanguages = languages) }
    }

    override suspend fun setIndiaFirstPriority(enabled: Boolean) {
        state.update { it.copy(indiaFirstPriority = enabled) }
    }

    override suspend fun setSyncInterval(interval: SyncInterval) {
        state.update { it.copy(syncInterval = interval) }
    }

    override suspend fun setBufferProfile(profile: BufferProfile) {
        state.update { it.copy(bufferProfile = profile) }
    }

    override suspend fun setDataSaverCap(cap: DataSaverCap) {
        state.update { it.copy(dataSaverCap = cap) }
    }

    override suspend fun setCustomUserAgent(userAgent: String?) {
        state.update { it.copy(customUserAgent = userAgent) }
    }

    override suspend fun setCustomHeaders(headers: Map<String, String>) {
        state.update { it.copy(customHeaders = headers) }
    }

    override suspend fun setChannelViewMode(mode: ChannelViewMode) {
        state.update { it.copy(channelViewMode = mode) }
    }

    override suspend fun setActiveProfileId(profileId: String?) {
        state.update { it.copy(activeProfileId = profileId) }
    }

    override suspend fun setHideAdultGroups(hide: Boolean) {
        state.update { it.copy(hideAdultGroups = hide) }
    }

    override suspend fun setAudioSoftwareFallback(enabled: Boolean) {
        state.update { it.copy(audioSoftwareFallback = enabled) }
    }

    override suspend fun setOnboardingCompleted(completed: Boolean) {
        state.update { it.copy(onboardingCompleted = completed) }
    }

    override suspend fun update(transform: (UserPreferences) -> UserPreferences) {
        state.update(transform)
    }
}

class FakeProfileRepository(
    initialProfiles: List<IptvProfile> = emptyList()
) : ProfileRepository {
    private val profilesFlow = MutableStateFlow(initialProfiles)
    private val secrets = mutableMapOf<String, ProfileSecret>()

    var throwOnSave: Throwable? = null

    override fun observeProfiles(): Flow<List<IptvProfile>> = profilesFlow.asStateFlow()

    override fun observeActiveProfile(): Flow<IptvProfile?> =
        profilesFlow.map { list -> list.firstOrNull { it.isActive } ?: list.firstOrNull() }

    override suspend fun getActiveProfile(): IptvProfile? =
        profilesFlow.value.firstOrNull { it.isActive } ?: profilesFlow.value.firstOrNull()

    override suspend fun getProfile(profileId: String): IptvProfile? =
        profilesFlow.value.firstOrNull { it.id == profileId }

    override suspend fun getProfileWithSecret(profileId: String): Pair<IptvProfile, ProfileSecret>? {
        val profile = getProfile(profileId) ?: return null
        return profile to (secrets[profileId] ?: ProfileSecret())
    }

    override suspend fun saveProfile(
        profile: IptvProfile,
        secret: ProfileSecret,
        setActive: Boolean
    ): IptvProfile {
        throwOnSave?.let { throw it }
        val resolvedId = profile.id.ifBlank { "profile-${profilesFlow.value.size + 1}" }
        val saved = profile.copy(id = resolvedId, isActive = setActive)
        secrets[resolvedId] = secret
        profilesFlow.update { current ->
            val cleared = if (setActive) current.map { it.copy(isActive = false) } else current
            val existingIdx = cleared.indexOfFirst { it.id == resolvedId }
            if (existingIdx >= 0) {
                cleared.toMutableList().apply { set(existingIdx, saved) }
            } else {
                cleared + saved
            }
        }
        return saved
    }

    override suspend fun setActiveProfile(profileId: String) {
        profilesFlow.update { list -> list.map { it.copy(isActive = it.id == profileId) } }
    }

    override suspend fun updateSyncMetadata(
        profileId: String,
        syncedAtEpochMs: Long,
        channelCount: Int,
        discoveredEpgUrl: String?
    ) {
        profilesFlow.update { list ->
            list.map {
                if (it.id == profileId) {
                    it.copy(
                        lastSyncedEpochMs = syncedAtEpochMs,
                        lastChannelCount = channelCount,
                        epgUrl = discoveredEpgUrl ?: it.epgUrl
                    )
                } else it
            }
        }
    }

    override suspend fun deleteProfile(profileId: String) {
        secrets.remove(profileId)
        profilesFlow.update { list -> list.filterNot { it.id == profileId } }
    }
}

class FakeEpgRepository(
    initialHasEpg: Boolean = false
) : EpgRepository {
    val hasEpgFlow = MutableStateFlow(initialHasEpg)

    override fun observeHasEpgData(profileId: String?): Flow<Boolean> = hasEpgFlow.asStateFlow()

    override fun observeEpgWindow(
        profileId: String,
        epgChannelIds: List<String>,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long
    ): Flow<Map<String, List<EpgProgram>>> = MutableStateFlow(emptyMap())

    override fun observeProgramsForChannel(
        profileId: String,
        epgChannelId: String,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long
    ): Flow<List<EpgProgram>> = MutableStateFlow(emptyList())

    override suspend fun getCurrentAndNextPrograms(
        profileId: String,
        epgChannelIds: List<String>,
        nowEpochMs: Long
    ): Map<String, Pair<EpgProgram?, EpgProgram?>> = emptyMap()

    override suspend fun replaceEpgPrograms(
        profileId: String,
        programs: List<RawEpgProgram>,
        retainFromEpochMs: Long
    ): Int {
        hasEpgFlow.value = programs.isNotEmpty()
        return programs.size
    }

    override suspend fun clearProfileEpg(profileId: String) {
        hasEpgFlow.value = false
    }
}

class FakeSyncRepository : SyncRepository {
    private val _syncStatus = MutableStateFlow(SyncStatus())
    override val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    private val _healthCheckProgress = MutableStateFlow(HealthCheckProgress())
    override val healthCheckProgress: StateFlow<HealthCheckProgress> = _healthCheckProgress.asStateFlow()

    var nextTestResult: Result<ConnectionPreview> = Result.success(
        ConnectionPreview(
            isSuccess = true,
            latencyMs = 42L,
            totalChannels = 43,
            indiaChannelCount = 39,
            detectedLanguageCount = 14,
            detectedLanguages = listOf(LanguageCode.HINDI, LanguageCode.TAMIL),
            hasEpg = true,
            sampleChannelNames = listOf("Star Sports 1 Dual")
        )
    )

    var nextSyncResult: SyncResult = SyncResult.Success(
        profileId = "profile-1",
        channelCount = 43,
        epgProgramCount = 20,
        durationMs = 50L
    )

    val scheduledPeriodicCalls = mutableListOf<Pair<SyncInterval, String?>>()
    val immediateSyncCalls = mutableListOf<String?>()
    val syncNowCalls = mutableListOf<String?>()

    override suspend fun testConnection(
        profile: IptvProfile,
        secret: ProfileSecret
    ): Result<ConnectionPreview> = nextTestResult

    override suspend fun syncNow(profileId: String?): SyncResult {
        syncNowCalls += profileId
        return nextSyncResult
    }

    override fun enqueueImmediateSync(profileId: String?) {
        immediateSyncCalls += profileId
    }

    override fun schedulePeriodicSync(interval: SyncInterval, profileId: String?) {
        scheduledPeriodicCalls += interval to profileId
    }

    override fun cancelPeriodicSync() = Unit
    override fun startBulkHealthCheck(profileId: String) = Unit
    override fun cancelBulkHealthCheck() = Unit
}

class FakeChannelRepository(
    initialChannels: List<ChannelSummary> = emptyList(),
    initialRecents: List<ChannelSummary> = emptyList(),
    initialFavorites: List<ChannelSummary> = emptyList()
) : ChannelRepository {
    val channelsFlow = MutableStateFlow(initialChannels)
    val recentsFlow = MutableStateFlow(initialRecents)
    val favoritesFlow = MutableStateFlow(initialFavorites)
    val observedFilters = mutableListOf<ChannelFilterState>()
    val recordedWatchKeys = mutableListOf<String>()
    val toggledFavoriteKeys = mutableListOf<String>()

    override fun observeFilteredChannels(filter: ChannelFilterState): Flow<List<ChannelSummary>> {
        observedFilters += filter
        return channelsFlow.map { list ->
            val filtered = list.filter { ch ->
                (!filter.hideLockedOrAdult || !ch.isAdultOrLocked) &&
                    (filter.selectedCountries.isEmpty() || ch.countryCode in filter.selectedCountries) &&
                    (filter.selectedLanguages.isEmpty() || when (filter.languageMatchMode) {
                        LanguageMatchMode.ANY -> ch.languages.any { it in filter.selectedLanguages }
                        LanguageMatchMode.ONLY_PREFERRED -> ch.languages.any { it in filter.selectedLanguages }
                    }) &&
                    (filter.selectedQualities.isEmpty() || ch.qualityTier in filter.selectedQualities) &&
                    (!filter.favoritesOnly || ch.isFavorite) &&
                    (filter.selectedCategories.isEmpty() || ch.category in filter.selectedCategories)
            }
            when (filter.sortOrder) {
                ChannelSortOrder.INDIA_FIRST -> filtered.sortedByDescending { it.countryCode == "IN" }
                ChannelSortOrder.CHANNEL_NUMBER -> filtered.sortedBy { it.channelNumber ?: Int.MAX_VALUE }
                ChannelSortOrder.NAME_ASC -> filtered.sortedBy { it.name }
                ChannelSortOrder.RECENTLY_WATCHED -> filtered.sortedByDescending { it.lastWatchedEpochMs ?: 0L }
                ChannelSortOrder.MOST_WATCHED -> filtered.sortedByDescending { it.watchCount }
                ChannelSortOrder.QUALITY_DESC -> filtered.sortedByDescending { it.qualityTier.rank }
            }
        }
    }

    override fun observeLanguageFacets(filter: ChannelFilterState): Flow<List<LanguageFacetCount>> {
        return channelsFlow.map { list ->
            val eligible = list.filter { !filter.hideLockedOrAdult || !it.isAdultOrLocked }
            eligible.flatMap { it.languages }
                .groupingBy { it }
                .eachCount()
                .entries
                .map { (lang, count) ->
                    LanguageFacetCount(language = lang, count = count)
                }
        }
    }

    override fun observeCountryFacets(filter: ChannelFilterState): Flow<List<CountryFacetCount>> =
        MutableStateFlow(emptyList())

    override fun observeCategoryFacets(filter: ChannelFilterState): Flow<List<CategoryFacetCount>> =
        MutableStateFlow(emptyList())

    override suspend fun setManualLanguageOverride(channelStableKey: String, languages: Set<LanguageCode>) = Unit
    override suspend fun clearManualLanguageOverride(channelStableKey: String) = Unit
    override fun observeChannel(stableKey: String): Flow<ChannelSummary?> =
        channelsFlow.map { list -> list.firstOrNull { it.stableKey == stableKey } }

    override suspend fun getChannel(stableKey: String): ChannelSummary? =
        channelsFlow.value.firstOrNull { it.stableKey == stableKey }

    override fun observeTotalChannelCount(): Flow<Int> = channelsFlow.map { it.size }

    override fun observeFavorites(): Flow<List<ChannelSummary>> = favoritesFlow.asStateFlow()

    override suspend fun toggleFavorite(channelStableKey: String): Boolean {
        toggledFavoriteKeys += channelStableKey
        var nowFav = false
        channelsFlow.update { list ->
            list.map {
                if (it.stableKey == channelStableKey) {
                    nowFav = !it.isFavorite
                    it.copy(isFavorite = nowFav)
                } else it
            }
        }
        return nowFav
    }

    override suspend fun setFavorite(channelStableKey: String, isFavorite: Boolean) = Unit
    override suspend fun reorderFavorites(orderedStableKeys: List<String>) = Unit

    override fun observeRecentlyWatched(limit: Int): Flow<List<ChannelSummary>> =
        recentsFlow.map { it.take(limit) }

    override suspend fun recordWatch(channelStableKey: String, durationDeltaMs: Long, watchedAtEpochMs: Long) {
        recordedWatchKeys += channelStableKey
    }

    override suspend fun clearWatchHistory() {
        recentsFlow.value = emptyList()
    }

    override fun observeSavedPresets(): Flow<List<SavedFilterPreset>> = MutableStateFlow(emptyList())
    override suspend fun saveFilterPreset(name: String, filterState: ChannelFilterState, isPinned: Boolean): Long = 1L
    override suspend fun togglePresetPinned(presetId: Long, isPinned: Boolean) = Unit
    override suspend fun renameFilterPreset(presetId: Long, newName: String) = Unit
    override suspend fun deleteFilterPreset(presetId: Long) = Unit
    override fun observeCustomLists(): Flow<List<CustomChannelList>> = MutableStateFlow(emptyList())
    override fun observeCustomListChannels(listId: Long): Flow<List<ChannelSummary>> = MutableStateFlow(emptyList())
    override suspend fun createCustomList(name: String): Long = 1L
    override suspend fun renameCustomList(listId: Long, newName: String) = Unit
    override suspend fun deleteCustomList(listId: Long) = Unit
    override suspend fun addChannelToList(listId: Long, channelStableKey: String) = Unit
    override suspend fun removeChannelFromList(listId: Long, channelStableKey: String) = Unit
    override suspend fun reorderCustomList(listId: Long, orderedStableKeys: List<String>) = Unit
    override suspend fun getManualLanguageOverrides(profileId: String): Map<String, Set<LanguageCode>> = emptyMap()
    override suspend fun getAllManualLanguageOverrides(): Map<String, Set<LanguageCode>> = emptyMap()
    override suspend fun replaceClassifiedChannels(profileId: String, channels: List<ClassifiedChannelRecord>, syncedAtEpochMs: Long): Int = 0
    override suspend fun replaceSyncedChannels(profileId: String, rawChannels: List<RawChannel>, syncedAtEpochMs: Long): Int = 0
    override suspend fun getChannelsForHealthCheck(profileId: String): List<ChannelHealthTarget> = emptyList()
    override suspend fun updateStreamHealthBatch(profileId: String, updates: Map<String, StreamHealthUpdate>, checkedAtEpochMs: Long) = Unit
}
