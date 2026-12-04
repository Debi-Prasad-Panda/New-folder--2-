package com.luminatv.app.data.repository

import com.luminatv.app.core.model.CategoryFacetCount
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.core.model.CountryFacetCount
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageFacetCount
import com.luminatv.app.core.model.RawChannel
import com.luminatv.app.core.model.SavedFilterPreset
import com.luminatv.app.data.sync.ClassifiedChannelRecord
import kotlinx.coroutines.flow.Flow

interface ChannelRepository {
    // PROJECT.md core contract
    fun observeFilteredChannels(filter: ChannelFilterState): Flow<List<ChannelSummary>>
    fun observeLanguageFacets(filter: ChannelFilterState): Flow<List<LanguageFacetCount>>
    fun observeCountryFacets(filter: ChannelFilterState): Flow<List<CountryFacetCount>>
    fun observeCategoryFacets(filter: ChannelFilterState): Flow<List<CategoryFacetCount>>
    suspend fun setManualLanguageOverride(channelStableKey: String, languages: Set<LanguageCode>)
    suspend fun clearManualLanguageOverride(channelStableKey: String)

    // Channel lookups (M4/M5)
    fun observeChannel(stableKey: String): Flow<ChannelSummary?>
    suspend fun getChannel(stableKey: String): ChannelSummary?
    fun observeTotalChannelCount(): Flow<Int>

    // Favorites & drag-to-reorder (F16, F25)
    fun observeFavorites(): Flow<List<ChannelSummary>>
    suspend fun toggleFavorite(channelStableKey: String): Boolean
    suspend fun setFavorite(channelStableKey: String, isFavorite: Boolean)
    suspend fun reorderFavorites(orderedStableKeys: List<String>)

    // Watch History (F16, F22, F25)
    fun observeRecentlyWatched(limit: Int = 20): Flow<List<ChannelSummary>>
    suspend fun recordWatch(
        channelStableKey: String,
        durationDeltaMs: Long = 0L,
        watchedAtEpochMs: Long = System.currentTimeMillis()
    )
    suspend fun clearWatchHistory()

    // Saved Filter Presets / Smart Views (F18)
    fun observeSavedPresets(): Flow<List<SavedFilterPreset>>
    suspend fun saveFilterPreset(
        name: String,
        filterState: ChannelFilterState,
        isPinned: Boolean = false
    ): Long
    suspend fun togglePresetPinned(presetId: Long, isPinned: Boolean)
    suspend fun renameFilterPreset(presetId: Long, newName: String)
    suspend fun deleteFilterPreset(presetId: Long)

    // Custom Lists (F16, F25)
    fun observeCustomLists(): Flow<List<CustomChannelList>>
    fun observeCustomListChannels(listId: Long): Flow<List<ChannelSummary>>
    suspend fun createCustomList(name: String): Long
    suspend fun renameCustomList(listId: Long, newName: String)
    suspend fun deleteCustomList(listId: Long)
    suspend fun addChannelToList(listId: Long, channelStableKey: String)
    suspend fun removeChannelFromList(listId: Long, channelStableKey: String)
    suspend fun reorderCustomList(listId: Long, orderedStableKeys: List<String>)

    // Sync & Stream Health support (F9, F14, F26)
    suspend fun getManualLanguageOverrides(profileId: String): Map<String, Set<LanguageCode>>
    suspend fun getAllManualLanguageOverrides(): Map<String, Set<LanguageCode>>
    suspend fun replaceClassifiedChannels(
        profileId: String,
        channels: List<ClassifiedChannelRecord>,
        syncedAtEpochMs: Long = System.currentTimeMillis()
    ): Int
    suspend fun replaceSyncedChannels(
        profileId: String,
        rawChannels: List<RawChannel>,
        syncedAtEpochMs: Long = System.currentTimeMillis()
    ): Int
    suspend fun getChannelsForHealthCheck(profileId: String): List<ChannelHealthTarget>
    suspend fun updateStreamHealthBatch(
        profileId: String,
        updates: Map<String, StreamHealthUpdate>,
        checkedAtEpochMs: Long = System.currentTimeMillis()
    )
}
