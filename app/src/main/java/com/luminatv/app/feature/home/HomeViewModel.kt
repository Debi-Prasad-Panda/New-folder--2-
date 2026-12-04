package com.luminatv.app.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelSortOrder
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.data.preferences.UserPreferences
import com.luminatv.app.data.preferences.UserPreferencesRepository
import com.luminatv.app.data.repository.ChannelRepository
import com.luminatv.app.data.repository.ProfileRepository
import com.luminatv.app.data.sync.SyncRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel internal constructor(
    private val channelRepository: ChannelRepository,
    private val profileRepository: ProfileRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val syncRepository: SyncRepository,
    computationDispatcher: CoroutineDispatcher
) : ViewModel() {

    @Inject
    constructor(
        channelRepository: ChannelRepository,
        profileRepository: ProfileRepository,
        userPreferencesRepository: UserPreferencesRepository,
        syncRepository: SyncRepository
    ) : this(
        channelRepository = channelRepository,
        profileRepository = profileRepository,
        userPreferencesRepository = userPreferencesRepository,
        syncRepository = syncRepository,
        computationDispatcher = Dispatchers.Default
    )

    private val quickFilterFlow = MutableStateFlow(HomeQuickFilter())

    private val baseFilterFlow = userPreferencesRepository.preferences
        .map { prefs ->
            ChannelFilterState(
                hideLockedOrAdult = prefs.hideAdultGroups,
                sortOrder = if (prefs.indiaFirstPriority) {
                    ChannelSortOrder.INDIA_FIRST
                } else {
                    ChannelSortOrder.CHANNEL_NUMBER
                }
            )
        }
        .distinctUntilChanged()

    private val filteredWithContextFlow = combine(
        userPreferencesRepository.preferences,
        quickFilterFlow
    ) { prefs, quickFilter ->
        prefs to quickFilter
    }.flatMapLatest { (prefs, quickFilter) ->
        val filter = quickFilter.toChannelFilterState(
            hideAdultGroups = prefs.hideAdultGroups,
            indiaFirstPriority = prefs.indiaFirstPriority
        )
        channelRepository.observeFilteredChannels(filter).map { channels ->
            Triple(prefs, quickFilter, channels)
        }
    }

    private val headerContextFlow = combine(
        profileRepository.observeActiveProfile(),
        syncRepository.syncStatus,
        filteredWithContextFlow
    ) { profile, syncStatus, (prefs, quickFilter, filteredChannels) ->
        HeaderContext(
            activeProfile = profile,
            syncStatus = syncStatus,
            preferences = prefs,
            quickFilter = quickFilter,
            filteredChannels = filteredChannels
        )
    }

    private val channelCollectionsFlow = combine(
        baseFilterFlow.flatMapLatest { channelRepository.observeLanguageFacets(it) },
        channelRepository.observeRecentlyWatched(limit = 15),
        channelRepository.observeFavorites()
    ) { facets, recentlyWatched, favorites ->
        ChannelCollections(
            languageFacets = facets,
            recentlyWatched = recentlyWatched,
            favorites = favorites
        )
    }

    val uiState: StateFlow<HomeUiState> = combine(
        headerContextFlow,
        channelCollectionsFlow
    ) { header, collections ->
        val prefs = header.preferences
        val hideAdult = prefs.hideAdultGroups

        val safeRecents = collections.recentlyWatched.filter { !hideAdult || !it.isAdultOrLocked }
        val safeFavorites = collections.favorites.filter { !hideAdult || !it.isAdultOrLocked }
        val filtered = header.filteredChannels

        val heroChannel = if (header.quickFilter.type == HomeQuickFilterType.ALL) {
            safeRecents.firstOrNull() ?: safeFavorites.firstOrNull() ?: filtered.firstOrNull()
        } else {
            filtered.firstOrNull()
        }

        val spotlightRows = buildSpotlightRows(filtered)

        HomeUiState(
            isLoading = false,
            activeProfile = header.activeProfile,
            syncStatus = header.syncStatus,
            quickFilter = header.quickFilter,
            preferredLanguages = prefs.preferredLanguages,
            hideAdultGroups = prefs.hideAdultGroups,
            indiaFirstPriority = prefs.indiaFirstPriority,
            languageFacets = collections.languageFacets,
            heroChannel = heroChannel,
            heroQueue = filtered.take(50),
            recentlyWatched = safeRecents,
            spotlightRows = spotlightRows,
            totalMatchingChannels = filtered.size
        )
    }
        .flowOn(computationDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = HomeUiState(isLoading = true)
        )

    fun selectQuickFilter(filter: HomeQuickFilter) {
        quickFilterFlow.value = filter
    }

    fun resetQuickFilter() {
        quickFilterFlow.value = HomeQuickFilter(type = HomeQuickFilterType.ALL)
    }

    fun toggleFavorite(stableKey: String) {
        viewModelScope.launch {
            channelRepository.toggleFavorite(stableKey)
        }
    }

    fun recordWatch(stableKey: String) {
        viewModelScope.launch {
            channelRepository.recordWatch(channelStableKey = stableKey)
        }
    }

    fun refreshNow() {
        val profileId = uiState.value.activeProfile?.id
        viewModelScope.launch {
            syncRepository.syncNow(profileId)
        }
    }

    private fun buildSpotlightRows(channels: List<ChannelSummary>): List<SpotlightCategoryRow> {
        if (channels.isEmpty()) return emptyList()
        val grouped = channels.groupBy { it.category }
        val spotlightRows = INDIA_SPOTLIGHT_CATEGORIES.mapNotNull { category ->
            val group = grouped.entries
                .firstOrNull { it.key.equals(category, ignoreCase = true) }
                ?.value
                .orEmpty()
            if (group.isEmpty()) {
                null
            } else {
                SpotlightCategoryRow(
                    category = category,
                    channels = group.take(MAX_ROW_ITEMS),
                    totalCountInCategory = group.size
                )
            }
        }
        if (spotlightRows.isNotEmpty()) return spotlightRows

        // Fallback if a custom playlist only contains non-spotlight categories (e.g., Documentary / General)
        return grouped.entries
            .filter { it.value.isNotEmpty() }
            .map { (cat, list) ->
                SpotlightCategoryRow(
                    category = cat.ifBlank { "General" },
                    channels = list.take(MAX_ROW_ITEMS),
                    totalCountInCategory = list.size
                )
            }
    }

    private data class HeaderContext(
        val activeProfile: com.luminatv.app.core.model.IptvProfile?,
        val syncStatus: com.luminatv.app.data.sync.SyncStatus,
        val preferences: UserPreferences,
        val quickFilter: HomeQuickFilter,
        val filteredChannels: List<ChannelSummary>
    )

    private data class ChannelCollections(
        val languageFacets: List<com.luminatv.app.core.model.LanguageFacetCount>,
        val recentlyWatched: List<ChannelSummary>,
        val favorites: List<ChannelSummary>
    )

    companion object {
        val INDIA_SPOTLIGHT_CATEGORIES: List<String> = listOf(
            "Cricket & Sports",
            "News",
            "Entertainment",
            "Movies",
            "Kids",
            "Music",
            "Devotional"
        )
        private const val MAX_ROW_ITEMS = 15
    }
}
