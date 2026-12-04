package com.luminatv.app.feature.channels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelSortOrder
import com.luminatv.app.core.model.ChannelViewMode
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageMatchMode
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.SavedFilterPreset
import com.luminatv.app.data.preferences.UserPreferencesRepository
import com.luminatv.app.data.repository.ChannelRepository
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ChannelsViewModel internal constructor(
    private val channelRepository: ChannelRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    computationDispatcher: CoroutineDispatcher
) : ViewModel() {

    @Inject
    constructor(
        channelRepository: ChannelRepository,
        userPreferencesRepository: UserPreferencesRepository
    ) : this(
        channelRepository = channelRepository,
        userPreferencesRepository = userPreferencesRepository,
        computationDispatcher = Dispatchers.Default
    )

    private val filterFlow = MutableStateFlow(ChannelFilterState())
    private val manualHideAdultFlow = MutableStateFlow<Boolean?>(null)
    private val manualSortOrderFlow = MutableStateFlow<ChannelSortOrder?>(null)

    private val effectiveFilterFlow = combine(
        filterFlow,
        userPreferencesRepository.preferences,
        manualHideAdultFlow,
        manualSortOrderFlow
    ) { filter, prefs, manualHideAdult, manualSortOrder ->
        val defaultSortOrder = if (prefs.indiaFirstPriority) {
            ChannelSortOrder.INDIA_FIRST
        } else {
            ChannelSortOrder.CHANNEL_NUMBER
        }
        filter.copy(
            hideLockedOrAdult = manualHideAdult ?: prefs.hideAdultGroups,
            sortOrder = manualSortOrder ?: defaultSortOrder
        )
    }.distinctUntilChanged()

    private val filterDataFlow = effectiveFilterFlow.flatMapLatest { filter ->
        combine(
            channelRepository.observeFilteredChannels(filter),
            channelRepository.observeLanguageFacets(filter),
            channelRepository.observeCountryFacets(filter),
            channelRepository.observeCategoryFacets(filter)
        ) { channels, languageFacets, countryFacets, categoryFacets ->
            FilteredBundle(
                filter = filter,
                channels = channels,
                languageFacets = languageFacets,
                countryFacets = countryFacets,
                categoryFacets = categoryFacets
            )
        }
    }

    val uiState: StateFlow<ChannelsUiState> = combine(
        filterDataFlow,
        channelRepository.observeTotalChannelCount(),
        channelRepository.observeSavedPresets(),
        userPreferencesRepository.preferences
    ) { bundle, totalCount, presets, prefs ->
        ChannelsUiState(
            isLoading = false,
            filter = bundle.filter,
            viewMode = prefs.channelViewMode,
            channels = bundle.channels,
            totalChannelCount = totalCount,
            languageFacets = bundle.languageFacets,
            countryFacets = bundle.countryFacets,
            categoryFacets = bundle.categoryFacets,
            savedPresets = presets,
            preferredLanguages = prefs.preferredLanguages
        )
    }
        .flowOn(computationDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = ChannelsUiState(isLoading = true)
        )

    fun applyInitialFilter(filter: ChannelFilterState) {
        manualHideAdultFlow.value = filter.hideLockedOrAdult
        manualSortOrderFlow.value = filter.sortOrder
        filterFlow.value = filter
    }

    fun onSearchQueryChange(query: String) {
        filterFlow.update { it.copy(searchQuery = query) }
    }

    fun toggleLanguage(language: LanguageCode) {
        filterFlow.update { current ->
            val next = if (language in current.selectedLanguages) {
                current.selectedLanguages - language
            } else {
                current.selectedLanguages + language
            }
            current.copy(selectedLanguages = next)
        }
    }

    fun setLanguageMatchMode(mode: LanguageMatchMode) {
        filterFlow.update { it.copy(languageMatchMode = mode) }
    }

    fun toggleCountry(countryCode: String) {
        val normalized = countryCode.trim().uppercase()
        if (normalized.isEmpty()) return
        filterFlow.update { current ->
            val next = if (normalized in current.selectedCountries) {
                current.selectedCountries - normalized
            } else {
                current.selectedCountries + normalized
            }
            current.copy(selectedCountries = next)
        }
    }

    fun toggleCategory(category: String) {
        filterFlow.update { current ->
            val next = if (category in current.selectedCategories) {
                current.selectedCategories - category
            } else {
                current.selectedCategories + category
            }
            current.copy(selectedCategories = next)
        }
    }

    fun toggleQuality(quality: QualityTier) {
        if (quality == QualityTier.UNKNOWN) return
        filterFlow.update { current ->
            val next = if (quality in current.selectedQualities) {
                current.selectedQualities - quality
            } else {
                current.selectedQualities + quality
            }
            current.copy(selectedQualities = next)
        }
    }

    fun toggleRequireHevc() {
        filterFlow.update { it.copy(requireHevc = !it.requireHevc) }
    }

    fun toggleRequire60Fps() {
        filterFlow.update { it.copy(require60Fps = !it.require60Fps) }
    }

    fun toggleFavoritesOnly() {
        filterFlow.update { it.copy(favoritesOnly = !it.favoritesOnly) }
    }

    fun toggleHasEpgOnly() {
        filterFlow.update { it.copy(hasEpgOnly = !it.hasEpgOnly) }
    }

    fun toggleVerifiedOnlineOnly() {
        filterFlow.update { it.copy(verifiedOnlineOnly = !it.verifiedOnlineOnly) }
    }

    fun toggleHideLockedOrAdult() {
        val current = uiState.value.filter.hideLockedOrAdult
        manualHideAdultFlow.value = !current
    }

    fun setSortOrder(sortOrder: ChannelSortOrder) {
        manualSortOrderFlow.value = sortOrder
        filterFlow.update { it.copy(sortOrder = sortOrder) }
    }

    fun clearAllFilters() {
        manualHideAdultFlow.value = null
        manualSortOrderFlow.value = null
        filterFlow.value = ChannelFilterState()
    }

    fun clearQuickLanguageAndCountry() {
        filterFlow.update {
            it.copy(
                selectedLanguages = emptySet(),
                selectedCountries = emptySet()
            )
        }
    }

    fun setViewMode(mode: ChannelViewMode) {
        viewModelScope.launch {
            userPreferencesRepository.setChannelViewMode(mode)
        }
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

    fun savePreset(name: String, isPinned: Boolean = false) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val currentFilter = uiState.value.filter
        viewModelScope.launch {
            channelRepository.saveFilterPreset(
                name = trimmed,
                filterState = currentFilter,
                isPinned = isPinned
            )
        }
    }

    fun applyPreset(preset: SavedFilterPreset) {
        manualHideAdultFlow.value = preset.filterState.hideLockedOrAdult
        manualSortOrderFlow.value = preset.filterState.sortOrder
        filterFlow.value = preset.filterState
    }

    fun setManualLanguageOverride(stableKey: String, languages: Set<LanguageCode>) {
        viewModelScope.launch {
            channelRepository.setManualLanguageOverride(
                channelStableKey = stableKey,
                languages = languages
            )
        }
    }

    fun clearManualLanguageOverride(stableKey: String) {
        viewModelScope.launch {
            channelRepository.clearManualLanguageOverride(channelStableKey = stableKey)
        }
    }

    private data class FilteredBundle(
        val filter: ChannelFilterState,
        val channels: List<com.luminatv.app.core.model.ChannelSummary>,
        val languageFacets: List<com.luminatv.app.core.model.LanguageFacetCount>,
        val countryFacets: List<com.luminatv.app.core.model.CountryFacetCount>,
        val categoryFacets: List<com.luminatv.app.core.model.CategoryFacetCount>
    )
}
