package com.luminatv.app.feature.library

import app.cash.turbine.test
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.SavedFilterPreset
import com.luminatv.app.data.preferences.UserPreferences
import com.luminatv.app.data.repository.ChannelRepository
import com.luminatv.app.data.repository.CustomChannelList
import com.luminatv.app.testing.FakeChannelRepository
import com.luminatv.app.testing.FakeUserPreferencesRepository
import com.luminatv.app.testing.MainDispatcherRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LibraryViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val sports = ChannelSummary(
        stableKey = "ch_sports",
        profileId = "p1",
        name = "Star Sports 1",
        channelNumber = 101,
        streamUrl = "https://cdn.example.in/ss1.m3u8",
        category = "Sports",
        countryCode = "IN",
        languages = listOf(LanguageCode.HINDI),
        qualityTier = QualityTier.UHD_4K,
        isFavorite = true
    )

    private val news = ChannelSummary(
        stableKey = "ch_news",
        profileId = "p1",
        name = "Aaj Tak",
        channelNumber = 201,
        streamUrl = "https://cdn.example.in/aajtak.m3u8",
        category = "News",
        countryCode = "IN",
        languages = listOf(LanguageCode.HINDI),
        qualityTier = QualityTier.FHD_1080P,
        isFavorite = true
    )

    private val tamil = ChannelSummary(
        stableKey = "ch_tamil",
        profileId = "p1",
        name = "Sun TV",
        channelNumber = 301,
        streamUrl = "https://cdn.example.in/suntv.m3u8",
        category = "Entertainment",
        countryCode = "IN",
        languages = listOf(LanguageCode.TAMIL),
        qualityTier = QualityTier.FHD_1080P,
        isFavorite = true
    )

    private class TestLibraryChannelRepository(
        initialFavorites: List<ChannelSummary> = emptyList(),
        initialHistory: List<ChannelSummary> = emptyList(),
        initialPresets: List<SavedFilterPreset> = emptyList(),
        initialLists: List<CustomChannelList> = emptyList(),
        initialListChannels: Map<Long, List<ChannelSummary>> = emptyMap()
    ) : ChannelRepository by FakeChannelRepository(
        initialRecents = initialHistory,
        initialFavorites = initialFavorites
    ) {
        val favoritesState = MutableStateFlow(initialFavorites)
        val historyState = MutableStateFlow(initialHistory)
        val presetsState = MutableStateFlow(initialPresets)
        val listsState = MutableStateFlow(initialLists)
        val listChannelsState = MutableStateFlow(initialListChannels)
        val reorderedKeysHistory = mutableListOf<List<String>>()
        private var nextListId = (initialLists.maxOfOrNull { it.id } ?: 0L) + 1L

        override fun observeFavorites(): Flow<List<ChannelSummary>> = favoritesState.asStateFlow()

        override suspend fun setFavorite(channelStableKey: String, isFavorite: Boolean) {
            if (!isFavorite) {
                favoritesState.update { list -> list.filterNot { it.stableKey == channelStableKey } }
            }
        }

        override suspend fun reorderFavorites(orderedStableKeys: List<String>) {
            reorderedKeysHistory += orderedStableKeys
            favoritesState.update { current ->
                val byKey = current.associateBy { it.stableKey }
                orderedStableKeys.mapNotNull { byKey[it] }
            }
        }

        override fun observeRecentlyWatched(limit: Int): Flow<List<ChannelSummary>> =
            historyState.map { it.take(limit) }

        override suspend fun clearWatchHistory() {
            historyState.value = emptyList()
        }

        override fun observeSavedPresets(): Flow<List<SavedFilterPreset>> = presetsState.asStateFlow()

        override suspend fun togglePresetPinned(presetId: Long, isPinned: Boolean) {
            presetsState.update { list ->
                list.map { if (it.id == presetId) it.copy(isPinned = isPinned) else it }
            }
        }

        override suspend fun renameFilterPreset(presetId: Long, newName: String) {
            presetsState.update { list ->
                list.map { if (it.id == presetId) it.copy(name = newName) else it }
            }
        }

        override suspend fun deleteFilterPreset(presetId: Long) {
            presetsState.update { list -> list.filterNot { it.id == presetId } }
        }

        override fun observeCustomLists(): Flow<List<CustomChannelList>> = listsState.asStateFlow()

        override fun observeCustomListChannels(listId: Long): Flow<List<ChannelSummary>> =
            listChannelsState.map { it[listId].orEmpty() }

        override suspend fun createCustomList(name: String): Long {
            val id = nextListId++
            listsState.update {
                it + CustomChannelList(
                    id = id,
                    name = name,
                    sortOrder = it.size,
                    channelCount = 0,
                    createdAtEpochMs = 1_000L
                )
            }
            return id
        }

        override suspend fun renameCustomList(listId: Long, newName: String) {
            listsState.update { list ->
                list.map { if (it.id == listId) it.copy(name = newName) else it }
            }
        }

        override suspend fun deleteCustomList(listId: Long) {
            listsState.update { list -> list.filterNot { it.id == listId } }
        }
    }

    @Test
    fun moveFavoriteUpAndDown_reordersFavoritesAndPersists() = runTest {
        val repo = TestLibraryChannelRepository(
            initialFavorites = listOf(sports, news, tamil)
        )
        val vm = LibraryViewModel(
            channelRepository = repo,
            userPreferencesRepository = FakeUserPreferencesRepository(UserPreferences()),
            computationDispatcher = mainDispatcherRule.dispatcher
        )

        vm.uiState.test {
            val initial = awaitItem()
            assertEquals(listOf("ch_sports", "ch_news", "ch_tamil"), initial.favorites.map { it.stableKey })

            vm.moveFavoriteDown("ch_sports")
            val afterDown = awaitItem()
            assertEquals(listOf("ch_news", "ch_sports", "ch_tamil"), afterDown.favorites.map { it.stableKey })

            vm.moveFavoriteUp("ch_tamil")
            val afterUp = awaitItem()
            assertEquals(listOf("ch_news", "ch_tamil", "ch_sports"), afterUp.favorites.map { it.stableKey })
            assertEquals(
                listOf(
                    listOf("ch_news", "ch_sports", "ch_tamil"),
                    listOf("ch_news", "ch_tamil", "ch_sports")
                ),
                repo.reorderedKeysHistory
            )
        }
    }

    @Test
    fun smartViews_pinRenameAndDelete_updateState() = runTest {
        val preset1 = SavedFilterPreset(
            id = 1L,
            name = "Hindi 4K",
            filterState = ChannelFilterState(
                selectedLanguages = setOf(LanguageCode.HINDI),
                selectedQualities = setOf(QualityTier.UHD_4K)
            ),
            isPinned = false
        )
        val repo = TestLibraryChannelRepository(initialPresets = listOf(preset1))
        val vm = LibraryViewModel(
            channelRepository = repo,
            userPreferencesRepository = FakeUserPreferencesRepository(UserPreferences()),
            computationDispatcher = mainDispatcherRule.dispatcher
        )

        vm.uiState.test {
            val initial = awaitItem()
            assertEquals(1, initial.savedPresets.size)
            assertFalse(initial.savedPresets.first().isPinned)

            vm.togglePresetPinned(1L, true)
            val pinned = awaitItem()
            assertTrue(pinned.savedPresets.first().isPinned)

            vm.renamePreset(1L, "4K Cricket")
            val renamed = awaitItem()
            assertEquals("4K Cricket", renamed.savedPresets.first().name)

            vm.deletePreset(1L)
            val deleted = awaitItem()
            assertTrue(deleted.savedPresets.isEmpty())
        }
    }

    @Test
    fun historyAndCustomLists_clearAndManageLists() = runTest {
        val repo = TestLibraryChannelRepository(
            initialHistory = listOf(sports, news)
        )
        val vm = LibraryViewModel(
            channelRepository = repo,
            userPreferencesRepository = FakeUserPreferencesRepository(UserPreferences()),
            computationDispatcher = mainDispatcherRule.dispatcher
        )

        vm.uiState.test {
            val initial = awaitItem()
            assertEquals(2, initial.history.size)

            vm.clearHistory()
            val cleared = awaitItem()
            assertTrue(cleared.history.isEmpty())

            vm.createList("Weekend")
            val created = awaitItem()
            assertEquals(1, created.customLists.size)
            assertEquals("Weekend", created.customLists.first().name)
            assertEquals(created.customLists.first().id, created.expandedListId)
        }
    }
}
