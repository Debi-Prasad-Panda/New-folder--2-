package com.luminatv.app.feature.channels

import androidx.compose.runtime.Immutable
import com.luminatv.app.core.model.CategoryFacetCount
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.core.model.ChannelViewMode
import com.luminatv.app.core.model.CountryFacetCount
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageFacetCount
import com.luminatv.app.core.model.SavedFilterPreset
import com.luminatv.app.data.preferences.UserPreferences

@Immutable
data class ChannelsUiState(
    val isLoading: Boolean = true,
    val filter: ChannelFilterState = ChannelFilterState(),
    val viewMode: ChannelViewMode = ChannelViewMode.LIST,
    val channels: List<ChannelSummary> = emptyList(),
    val totalChannelCount: Int = 0,
    val languageFacets: List<LanguageFacetCount> = emptyList(),
    val countryFacets: List<CountryFacetCount> = emptyList(),
    val categoryFacets: List<CategoryFacetCount> = emptyList(),
    val savedPresets: List<SavedFilterPreset> = emptyList(),
    val preferredLanguages: Set<LanguageCode> = UserPreferences.DEFAULT_PREFERRED_LANGUAGES
) {
    val hasActiveFiltersOrSearch: Boolean
        get() = filter.activeFilterCount > 0 || filter.searchQuery.isNotBlank()
}
