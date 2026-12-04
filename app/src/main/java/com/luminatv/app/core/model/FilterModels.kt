package com.luminatv.app.core.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Immutable
@Serializable
data class ChannelFilterState(
    val searchQuery: String = "",
    val selectedLanguages: Set<LanguageCode> = emptySet(),
    val languageMatchMode: LanguageMatchMode = LanguageMatchMode.ANY,
    val selectedCountries: Set<String> = emptySet(),
    val selectedCategories: Set<String> = emptySet(),
    val selectedQualities: Set<QualityTier> = emptySet(),
    val requireHevc: Boolean = false,
    val require60Fps: Boolean = false,
    val favoritesOnly: Boolean = false,
    val hasEpgOnly: Boolean = false,
    val verifiedOnlineOnly: Boolean = false,
    val hideLockedOrAdult: Boolean = true,
    val sortOrder: ChannelSortOrder = ChannelSortOrder.INDIA_FIRST
) {
    val activeFilterCount: Int
        get() {
            var count = 0
            if (selectedLanguages.isNotEmpty()) count++
            if (languageMatchMode == LanguageMatchMode.ONLY_PREFERRED) count++
            if (selectedCountries.isNotEmpty()) count++
            if (selectedCategories.isNotEmpty()) count++
            if (selectedQualities.isNotEmpty()) count++
            if (requireHevc) count++
            if (require60Fps) count++
            if (favoritesOnly) count++
            if (hasEpgOnly) count++
            if (verifiedOnlineOnly) count++
            if (!hideLockedOrAdult) count++
            return count
        }
}

@Immutable
data class LanguageFacetCount(
    val language: LanguageCode,
    val count: Int,
    val isPreferred: Boolean = false
)

@Immutable
data class CountryFacetCount(
    val countryCode: String,
    val displayName: String,
    val count: Int,
    val isIndia: Boolean = countryCode.equals("IN", ignoreCase = true)
)

@Immutable
data class CategoryFacetCount(
    val category: String,
    val count: Int
)

@Immutable
@Serializable
data class SavedFilterPreset(
    val id: Long = 0L,
    val name: String,
    val filterState: ChannelFilterState,
    val isPinned: Boolean = false,
    val sortOrder: Int = 0,
    val createdAtEpochMs: Long = 0L
)
