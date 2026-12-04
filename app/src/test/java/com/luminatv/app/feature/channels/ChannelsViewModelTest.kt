package com.luminatv.app.feature.channels

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.luminatv.app.core.model.CategoryFacetCount
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelSortOrder
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.core.model.ChannelViewMode
import com.luminatv.app.core.model.CountryFacetCount
import com.luminatv.app.core.model.EpgProgram
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageFacetCount
import com.luminatv.app.core.model.LanguageMatchMode
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.SavedFilterPreset
import com.luminatv.app.core.model.StreamHealthStatus
import com.luminatv.app.data.preferences.UserPreferences
import com.luminatv.app.data.repository.ChannelRepository
import com.luminatv.app.testing.FakeChannelRepository
import com.luminatv.app.testing.FakeUserPreferencesRepository
import com.luminatv.app.testing.MainDispatcherRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ChannelsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val sports = ChannelSummary(
        stableKey = "ch_sports",
        profileId = "p1",
        name = "Star Sports 1 Dual",
        channelNumber = 101,
        streamUrl = "https://cdn.example.in/ss1.m3u8",
        category = "Cricket & Sports",
        countryCode = "IN",
        languages = listOf(LanguageCode.HINDI, LanguageCode.ENGLISH),
        qualityTier = QualityTier.UHD_4K,
        isHevc = true,
        is60Fps = true,
        currentProgram = EpgProgram(
            epgChannelId = "ss1",
            title = "IND vs AUS",
            startTimeEpochMs = 1_000L,
            endTimeEpochMs = 2_000L
        ),
        healthStatus = StreamHealthStatus.VERIFIED_ONLINE,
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
        healthStatus = StreamHealthStatus.VERIFIED_ONLINE
    )

    private val kids = ChannelSummary(
        stableKey = "ch_kids",
        profileId = "p1",
        name = "Pogo Tamil",
        channelNumber = 301,
        streamUrl = "https://cdn.example.in/pogo.m3u8",
        category = "Kids",
        countryCode = "IN",
        languages = listOf(LanguageCode.TAMIL),
        qualityTier = QualityTier.HD_720P,
        healthStatus = StreamHealthStatus.UNKNOWN
    )

    private val usDoc = ChannelSummary(
        stableKey = "ch_doc",
        profileId = "p1",
        name = "Discovery US",
        channelNumber = 401,
        streamUrl = "https://cdn.example.com/disc.m3u8",
        category = "Documentary",
        countryCode = "US",
        languages = listOf(LanguageCode.ENGLISH),
        qualityTier = QualityTier.FHD_1080P,
        healthStatus = StreamHealthStatus.OFFLINE
    )

    private val adult = ChannelSummary(
        stableKey = "ch_adult",
        profileId = "p1",
        name = "Late Night",
        channelNumber = 999,
        streamUrl = "https://cdn.example.com/adult.m3u8",
        category = "Adult",
        countryCode = "US",
        languages = listOf(LanguageCode.ENGLISH),
        isAdultOrLocked = true
    )

    private suspend fun <T> ReceiveTurbine<T>.awaitUntil(predicate: (T) -> Boolean): T {
        while (true) {
            val item = awaitItem()
            if (predicate(item)) return item
        }
    }

    private fun createVm(
        repo: RecordingChannelRepository = RecordingChannelRepository(
            listOf(sports, news, kids, usDoc, adult)
        ),
        prefsRepo: FakeUserPreferencesRepository = FakeUserPreferencesRepository()
    ) = ChannelsViewModel(
        channelRepository = repo,
        userPreferencesRepository = prefsRepo,
        computationDispatcher = mainDispatcherRule.dispatcher
    )

    @Test
    fun defaultFilter_respectsUserPreferencesHideAdultGroupsAndIndiaFirst() = runTest {
        val prefsHide = FakeUserPreferencesRepository(
            UserPreferences(hideAdultGroups = true, indiaFirstPriority = true)
        )
        val vmHide = createVm(prefsRepo = prefsHide)

        vmHide.uiState.test {
            val state = awaitItem()
            assertFalse(state.isLoading)
            assertTrue(state.filter.hideLockedOrAdult)
            assertEquals(ChannelSortOrder.INDIA_FIRST, state.filter.sortOrder)
            assertEquals(5, state.totalChannelCount)
            assertEquals(4, state.channels.size)
            assertFalse(state.channels.any { it.isAdultOrLocked })
            cancelAndIgnoreRemainingEvents()
        }

        val prefsShow = FakeUserPreferencesRepository(
            UserPreferences(hideAdultGroups = false, indiaFirstPriority = false)
        )
        val vmShow = createVm(prefsRepo = prefsShow)

        vmShow.uiState.test {
            val state = awaitItem()
            assertFalse(state.filter.hideLockedOrAdult)
            assertEquals(ChannelSortOrder.CHANNEL_NUMBER, state.filter.sortOrder)
            assertEquals(5, state.channels.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun applyInitialFilter_appliesCategoryAndQualityFilters() = runTest {
        val vm = createVm()
        val initial = ChannelFilterState(
            selectedCategories = setOf("Cricket & Sports"),
            selectedQualities = setOf(QualityTier.UHD_4K),
            hideLockedOrAdult = true
        )

        vm.applyInitialFilter(initial)

        vm.uiState.test {
            val state = awaitItem()
            assertEquals(setOf("Cricket & Sports"), state.filter.selectedCategories)
            assertEquals(setOf(QualityTier.UHD_4K), state.filter.selectedQualities)
            assertEquals(listOf("ch_sports"), state.channels.map { it.stableKey })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun multiFacetUpdates_filterChannelsAndResetFilters() = runTest {
        val vm = createVm()

        vm.uiState.test {
            val initial = awaitItem()
            assertEquals(4, initial.channels.size)

            vm.toggleLanguage(LanguageCode.HINDI)
            val hindiState = awaitItem()
            assertEquals(setOf("ch_sports", "ch_news"), hindiState.channels.map { it.stableKey }.toSet())

            vm.toggleRequireHevc()
            val hevcState = awaitItem()
            assertEquals(listOf("ch_sports"), hevcState.channels.map { it.stableKey })

            vm.toggleRequire60Fps()
            val fpsState = awaitItem()
            assertEquals(listOf("ch_sports"), fpsState.channels.map { it.stableKey })

            vm.toggleHasEpgOnly()
            val epgState = awaitItem()
            assertEquals(listOf("ch_sports"), epgState.channels.map { it.stableKey })

            vm.toggleVerifiedOnlineOnly()
            val verifiedState = awaitItem()
            assertEquals(listOf("ch_sports"), verifiedState.channels.map { it.stableKey })

            vm.toggleFavoritesOnly()
            val favState = awaitItem()
            assertEquals(listOf("ch_sports"), favState.channels.map { it.stableKey })

            vm.setLanguageMatchMode(LanguageMatchMode.ONLY_PREFERRED)
            val matchModeState = awaitItem()
            assertEquals(LanguageMatchMode.ONLY_PREFERRED, matchModeState.filter.languageMatchMode)

            vm.onSearchQueryChange("Aaj")
            val emptySearch = awaitItem()
            assertTrue(emptySearch.channels.isEmpty())
            assertTrue(emptySearch.hasActiveFiltersOrSearch)

            vm.clearAllFilters()
            val resetState = awaitItem()
            assertFalse(resetState.hasActiveFiltersOrSearch)
            assertEquals(4, resetState.channels.size)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun setViewMode_persistsToUserPreferencesRepository() = runTest {
        val prefsRepo = FakeUserPreferencesRepository(
            UserPreferences(channelViewMode = ChannelViewMode.LIST)
        )
        val vm = createVm(prefsRepo = prefsRepo)

        vm.uiState.test {
            assertEquals(ChannelViewMode.LIST, awaitItem().viewMode)

            vm.setViewMode(ChannelViewMode.GRID)
            assertEquals(ChannelViewMode.GRID, awaitItem().viewMode)
            assertEquals(ChannelViewMode.GRID, prefsRepo.current.channelViewMode)

            vm.setViewMode(ChannelViewMode.COMPACT_EPG)
            assertEquals(ChannelViewMode.COMPACT_EPG, awaitItem().viewMode)
            assertEquals(ChannelViewMode.COMPACT_EPG, prefsRepo.current.channelViewMode)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun savePresetAndApplyPreset_savesAndRestoresFilter() = runTest {
        val repo = RecordingChannelRepository(listOf(sports, news, kids, usDoc))
        val vm = createVm(repo = repo)

        vm.uiState.test {
            awaitItem()

            vm.toggleCountry("US")
            vm.toggleCategory("Documentary")
            val filtered = awaitItem()
            assertEquals(listOf("ch_doc"), filtered.channels.map { it.stableKey })

            vm.savePreset("US Docs", isPinned = true)
            val withPreset = awaitUntil { it.savedPresets.isNotEmpty() }
            assertEquals(1, withPreset.savedPresets.size)
            assertEquals("US Docs", withPreset.savedPresets.first().name)
            assertTrue(withPreset.savedPresets.first().isPinned)

            vm.clearAllFilters()
            val cleared = awaitItem()
            assertEquals(4, cleared.channels.size)

            vm.applyPreset(withPreset.savedPresets.first())
            val restored = awaitUntil {
                it.filter.selectedCountries == setOf("US") &&
                    it.filter.selectedCategories == setOf("Documentary")
            }
            assertEquals(setOf("US"), restored.filter.selectedCountries)
            assertEquals(setOf("Documentary"), restored.filter.selectedCategories)
            assertEquals(listOf("ch_doc"), restored.channels.map { it.stableKey })

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun manualLanguageOverride_delegatesSetAndClearToRepository() = runTest {
        val repo = RecordingChannelRepository(listOf(sports, news))
        val vm = createVm(repo = repo)

        vm.setManualLanguageOverride("ch_news", setOf(LanguageCode.HINDI, LanguageCode.ENGLISH))
        assertEquals(
            listOf("ch_news" to setOf(LanguageCode.HINDI, LanguageCode.ENGLISH)),
            repo.setLanguageOverrideCalls
        )

        vm.clearManualLanguageOverride("ch_news")
        assertEquals(listOf("ch_news"), repo.clearLanguageOverrideCalls)
    }

    @Test
    fun toggleFavorite_delegatesToRepository() = runTest {
        val repo = RecordingChannelRepository(listOf(sports, news))
        val vm = createVm(repo = repo)

        vm.toggleFavorite("ch_news")
        assertEquals(listOf("ch_news"), repo.delegate.toggledFavoriteKeys)
    }

    private class RecordingChannelRepository(
        initialChannels: List<ChannelSummary>
    ) : ChannelRepository by FakeChannelRepository(initialChannels = initialChannels) {

        val delegate = FakeChannelRepository(initialChannels = initialChannels)
        private val presetsFlow = MutableStateFlow<List<SavedFilterPreset>>(emptyList())
        val setLanguageOverrideCalls = mutableListOf<Pair<String, Set<LanguageCode>>>()
        val clearLanguageOverrideCalls = mutableListOf<String>()

        override fun observeFilteredChannels(filter: ChannelFilterState): Flow<List<ChannelSummary>> {
            return delegate.channelsFlow.map { list ->
                val query = filter.searchQuery.trim()
                val filtered = list.filter { ch ->
                    (!filter.hideLockedOrAdult || !ch.isAdultOrLocked) &&
                        (query.isEmpty() ||
                            ch.name.contains(query, ignoreCase = true) ||
                            ch.category.contains(query, ignoreCase = true) ||
                            ch.channelNumber?.toString()?.contains(query) == true) &&
                        (filter.selectedCountries.isEmpty() || ch.countryCode in filter.selectedCountries) &&
                        (filter.selectedLanguages.isEmpty() || ch.languages.any { it in filter.selectedLanguages }) &&
                        (filter.selectedQualities.isEmpty() || ch.qualityTier in filter.selectedQualities) &&
                        (!filter.requireHevc || ch.isHevc) &&
                        (!filter.require60Fps || ch.is60Fps) &&
                        (!filter.favoritesOnly || ch.isFavorite) &&
                        (!filter.hasEpgOnly || ch.currentProgram != null) &&
                        (!filter.verifiedOnlineOnly || ch.healthStatus == StreamHealthStatus.VERIFIED_ONLINE) &&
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

        override fun observeLanguageFacets(filter: ChannelFilterState): Flow<List<LanguageFacetCount>> =
            delegate.observeLanguageFacets(filter)

        override fun observeCountryFacets(filter: ChannelFilterState): Flow<List<CountryFacetCount>> =
            delegate.channelsFlow.map { list ->
                list.filter { !filter.hideLockedOrAdult || !it.isAdultOrLocked }
                    .groupingBy { it.countryCode }
                    .eachCount()
                    .map { (code, count) ->
                        CountryFacetCount(
                            countryCode = code,
                            displayName = code,
                            count = count
                        )
                    }
            }

        override fun observeCategoryFacets(filter: ChannelFilterState): Flow<List<CategoryFacetCount>> =
            delegate.channelsFlow.map { list ->
                list.filter { !filter.hideLockedOrAdult || !it.isAdultOrLocked }
                    .groupingBy { it.category }
                    .eachCount()
                    .map { (cat, count) -> CategoryFacetCount(cat, count) }
            }

        override fun observeTotalChannelCount(): Flow<Int> = delegate.observeTotalChannelCount()

        override fun observeSavedPresets(): Flow<List<SavedFilterPreset>> = presetsFlow

        override suspend fun saveFilterPreset(
            name: String,
            filterState: ChannelFilterState,
            isPinned: Boolean
        ): Long {
            val nextId = (presetsFlow.value.maxOfOrNull { it.id } ?: 0L) + 1L
            presetsFlow.update { current ->
                current + SavedFilterPreset(
                    id = nextId,
                    name = name,
                    filterState = filterState,
                    isPinned = isPinned
                )
            }
            return nextId
        }

        override suspend fun toggleFavorite(channelStableKey: String): Boolean =
            delegate.toggleFavorite(channelStableKey)

        override suspend fun setManualLanguageOverride(
            channelStableKey: String,
            languages: Set<LanguageCode>
        ) {
            setLanguageOverrideCalls += channelStableKey to languages
        }

        override suspend fun clearManualLanguageOverride(channelStableKey: String) {
            clearLanguageOverrideCalls += channelStableKey
        }
    }
}
