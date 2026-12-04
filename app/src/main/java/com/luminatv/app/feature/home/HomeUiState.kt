package com.luminatv.app.feature.home

import androidx.compose.runtime.Immutable
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelSortOrder
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageFacetCount
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.data.preferences.UserPreferences
import com.luminatv.app.data.sync.SyncStatus

enum class HomeQuickFilterType {
    ALL,
    INDIA,
    LANGUAGE,
    UHD_4K,
    FAVORITES
}

@Immutable
data class HomeQuickFilter(
    val type: HomeQuickFilterType = HomeQuickFilterType.ALL,
    val language: LanguageCode? = null
) {
    fun toChannelFilterState(
        hideAdultGroups: Boolean = true,
        indiaFirstPriority: Boolean = true
    ): ChannelFilterState {
        val sortOrder = if (indiaFirstPriority) {
            ChannelSortOrder.INDIA_FIRST
        } else {
            ChannelSortOrder.CHANNEL_NUMBER
        }
        return when (type) {
            HomeQuickFilterType.ALL -> ChannelFilterState(
                hideLockedOrAdult = hideAdultGroups,
                sortOrder = sortOrder
            )
            HomeQuickFilterType.INDIA -> ChannelFilterState(
                selectedCountries = setOf("IN"),
                hideLockedOrAdult = hideAdultGroups,
                sortOrder = sortOrder
            )
            HomeQuickFilterType.LANGUAGE -> ChannelFilterState(
                selectedLanguages = setOfNotNull(language),
                hideLockedOrAdult = hideAdultGroups,
                sortOrder = sortOrder
            )
            HomeQuickFilterType.UHD_4K -> ChannelFilterState(
                selectedQualities = setOf(QualityTier.UHD_4K),
                hideLockedOrAdult = hideAdultGroups,
                sortOrder = sortOrder
            )
            HomeQuickFilterType.FAVORITES -> ChannelFilterState(
                favoritesOnly = true,
                hideLockedOrAdult = hideAdultGroups,
                sortOrder = sortOrder
            )
        }
    }
}

@Immutable
data class SpotlightCategoryRow(
    val category: String,
    val channels: List<ChannelSummary>,
    val totalCountInCategory: Int
)

@Immutable
data class HomeUiState(
    val isLoading: Boolean = true,
    val activeProfile: IptvProfile? = null,
    val syncStatus: SyncStatus = SyncStatus(),
    val quickFilter: HomeQuickFilter = HomeQuickFilter(),
    val preferredLanguages: Set<LanguageCode> = UserPreferences.DEFAULT_PREFERRED_LANGUAGES,
    val hideAdultGroups: Boolean = true,
    val indiaFirstPriority: Boolean = true,
    val languageFacets: List<LanguageFacetCount> = emptyList(),
    val heroChannel: ChannelSummary? = null,
    val heroQueue: List<ChannelSummary> = emptyList(),
    val recentlyWatched: List<ChannelSummary> = emptyList(),
    val spotlightRows: List<SpotlightCategoryRow> = emptyList(),
    val totalMatchingChannels: Int = 0
)
