package com.luminatv.app.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LibraryViewModel internal constructor(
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

    private val selectedTabFlow = MutableStateFlow(LibraryTab.FAVORITES)
    private val expandedListIdFlow = MutableStateFlow<Long?>(null)

    private val expandedListChannelsFlow = expandedListIdFlow.flatMapLatest { listId ->
        if (listId == null) {
            flowOf(emptyList())
        } else {
            channelRepository.observeCustomListChannels(listId)
        }
    }

    private val libraryDataFlow = combine(
        channelRepository.observeFavorites(),
        channelRepository.observeRecentlyWatched(limit = HISTORY_LIMIT),
        channelRepository.observeSavedPresets(),
        channelRepository.observeCustomLists(),
        expandedListChannelsFlow
    ) { favorites, history, presets, customLists, expandedChannels ->
        LibraryDataSnapshot(
            favorites = favorites,
            history = history,
            savedPresets = presets,
            customLists = customLists,
            expandedListChannels = expandedChannels
        )
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        selectedTabFlow,
        expandedListIdFlow,
        userPreferencesRepository.preferences.map { it.hideAdultGroups },
        libraryDataFlow
    ) { selectedTab, expandedListId, hideAdultGroups, data ->
        val filterAdult: (List<com.luminatv.app.core.model.ChannelSummary>) -> List<com.luminatv.app.core.model.ChannelSummary> =
            { channels ->
                if (hideAdultGroups) channels.filterNot { it.isAdultOrLocked } else channels
            }

        LibraryUiState(
            selectedTab = selectedTab,
            isLoading = false,
            favorites = filterAdult(data.favorites),
            history = filterAdult(data.history),
            savedPresets = data.savedPresets,
            customLists = data.customLists,
            expandedListId = expandedListId,
            expandedListChannels = filterAdult(data.expandedListChannels),
            hideAdultGroups = hideAdultGroups
        )
    }
        .flowOn(computationDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = LibraryUiState(isLoading = true)
        )

    fun selectTab(tab: LibraryTab) {
        selectedTabFlow.value = tab
    }

    fun moveFavoriteUp(stableKey: String) {
        val current = uiState.value.favorites
        val index = current.indexOfFirst { it.stableKey == stableKey }
        if (index <= 0) return
        reorderFavoritesAt(current.map { it.stableKey }, index, index - 1)
    }

    fun moveFavoriteDown(stableKey: String) {
        val current = uiState.value.favorites
        val index = current.indexOfFirst { it.stableKey == stableKey }
        if (index < 0 || index >= current.lastIndex) return
        reorderFavoritesAt(current.map { it.stableKey }, index, index + 1)
    }

    fun reorderFavorites(orderedStableKeys: List<String>) {
        if (orderedStableKeys.isEmpty()) return
        viewModelScope.launch {
            channelRepository.reorderFavorites(orderedStableKeys)
        }
    }

    private fun reorderFavoritesAt(keys: List<String>, fromIndex: Int, toIndex: Int) {
        val mutable = keys.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        viewModelScope.launch {
            channelRepository.reorderFavorites(mutable)
        }
    }

    fun removeFavorite(stableKey: String) {
        viewModelScope.launch {
            channelRepository.setFavorite(stableKey, isFavorite = false)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            channelRepository.clearWatchHistory()
        }
    }

    fun togglePresetPinned(presetId: Long, isPinned: Boolean) {
        viewModelScope.launch {
            channelRepository.togglePresetPinned(presetId, isPinned)
        }
    }

    fun renamePreset(presetId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            channelRepository.renameFilterPreset(presetId, trimmed)
        }
    }

    fun deletePreset(presetId: Long) {
        viewModelScope.launch {
            channelRepository.deleteFilterPreset(presetId)
        }
    }

    fun toggleListExpanded(listId: Long) {
        expandedListIdFlow.value = if (expandedListIdFlow.value == listId) null else listId
    }

    fun createList(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val newId = channelRepository.createCustomList(trimmed)
            expandedListIdFlow.value = newId
        }
    }

    fun renameList(listId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            channelRepository.renameCustomList(listId, trimmed)
        }
    }

    fun deleteList(listId: Long) {
        viewModelScope.launch {
            if (expandedListIdFlow.value == listId) {
                expandedListIdFlow.value = null
            }
            channelRepository.deleteCustomList(listId)
        }
    }

    fun removeChannelFromList(listId: Long, channelStableKey: String) {
        viewModelScope.launch {
            channelRepository.removeChannelFromList(listId, channelStableKey)
        }
    }

    private data class LibraryDataSnapshot(
        val favorites: List<com.luminatv.app.core.model.ChannelSummary>,
        val history: List<com.luminatv.app.core.model.ChannelSummary>,
        val savedPresets: List<com.luminatv.app.core.model.SavedFilterPreset>,
        val customLists: List<com.luminatv.app.data.repository.CustomChannelList>,
        val expandedListChannels: List<com.luminatv.app.core.model.ChannelSummary>
    )

    companion object {
        const val HISTORY_LIMIT = 50
    }
}
