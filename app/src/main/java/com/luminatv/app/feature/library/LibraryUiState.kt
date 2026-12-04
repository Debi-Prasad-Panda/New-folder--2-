package com.luminatv.app.feature.library

import androidx.compose.runtime.Immutable
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.core.model.SavedFilterPreset
import com.luminatv.app.data.repository.CustomChannelList

enum class LibraryTab(val label: String) {
    FAVORITES("Favorites"),
    HISTORY("History"),
    SMART_VIEWS("Smart Views"),
    LISTS("Lists")
}

@Immutable
data class LibraryUiState(
    val selectedTab: LibraryTab = LibraryTab.FAVORITES,
    val isLoading: Boolean = true,
    val favorites: List<ChannelSummary> = emptyList(),
    val history: List<ChannelSummary> = emptyList(),
    val savedPresets: List<SavedFilterPreset> = emptyList(),
    val customLists: List<CustomChannelList> = emptyList(),
    val expandedListId: Long? = null,
    val expandedListChannels: List<ChannelSummary> = emptyList(),
    val hideAdultGroups: Boolean = true
)
