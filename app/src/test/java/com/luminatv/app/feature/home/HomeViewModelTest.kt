package com.luminatv.app.feature.home

import app.cash.turbine.test
import com.luminatv.app.core.model.ChannelSortOrder
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.data.preferences.UserPreferences
import com.luminatv.app.testing.FakeChannelRepository
import com.luminatv.app.testing.FakeProfileRepository
import com.luminatv.app.testing.FakeSyncRepository
import com.luminatv.app.testing.FakeUserPreferencesRepository
import com.luminatv.app.testing.MainDispatcherRule
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeViewModelTest {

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
        qualityTier = QualityTier.FHD_1080P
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
        qualityTier = QualityTier.HD_720P
    )

    private val adult = ChannelSummary(
        stableKey = "ch_adult",
        profileId = "p1",
        name = "Late Night",
        channelNumber = 999,
        streamUrl = "https://cdn.example.in/adult.m3u8",
        category = "Entertainment",
        countryCode = "US",
        languages = listOf(LanguageCode.ENGLISH),
        isAdultOrLocked = true
    )

    private fun createVm(
        channelsRepo: FakeChannelRepository,
        prefsRepo: FakeUserPreferencesRepository = FakeUserPreferencesRepository()
    ) = HomeViewModel(
        channelRepository = channelsRepo,
        profileRepository = FakeProfileRepository(),
        userPreferencesRepository = prefsRepo,
        syncRepository = FakeSyncRepository(),
        computationDispatcher = mainDispatcherRule.dispatcher
    )

    @Test
    fun hideAdultGroups_filtersHeroRecentsAndSpotlightRows() = runTest {
        val channelsRepo = FakeChannelRepository(
            initialChannels = listOf(sports, news, kids, adult),
            initialRecents = listOf(adult, news),
            initialFavorites = listOf(adult, sports)
        )
        val prefsRepo = FakeUserPreferencesRepository(UserPreferences(hideAdultGroups = true))
        val vm = createVm(channelsRepo, prefsRepo)

        vm.uiState.test {
            val state = awaitItem()
            assertFalse(state.isLoading)
            assertEquals("ch_news", state.heroChannel?.stableKey)
            assertFalse(state.recentlyWatched.any { it.isAdultOrLocked })
            assertTrue(state.spotlightRows.flatMap { it.channels }.none { it.isAdultOrLocked })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun spotlightRows_followIndiaOrderAndOmitEmptyCategories() = runTest {
        val channelsRepo = FakeChannelRepository(
            initialChannels = listOf(kids, news, sports)
        )
        val vm = createVm(channelsRepo)

        vm.uiState.test {
            val state = awaitItem()
            assertEquals(
                listOf("Cricket & Sports", "News", "Kids"),
                state.spotlightRows.map { it.category }
            )
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun quickFiltersAndIndiaPriority_updateFilterState() = runTest {
        val channelsRepo = FakeChannelRepository(
            initialChannels = listOf(sports, news, kids)
        )
        val prefsRepo = FakeUserPreferencesRepository(UserPreferences(indiaFirstPriority = true))
        val vm = createVm(channelsRepo, prefsRepo)

        vm.uiState.test {
            val initial = awaitItem()
            assertEquals(3, initial.totalMatchingChannels)
            assertEquals(ChannelSortOrder.INDIA_FIRST, channelsRepo.observedFilters.last().sortOrder)

            vm.selectQuickFilter(HomeQuickFilter(HomeQuickFilterType.LANGUAGE, LanguageCode.TAMIL))
            val tamilState = awaitItem()
            assertEquals(1, tamilState.totalMatchingChannels)
            assertEquals("ch_kids", tamilState.heroChannel?.stableKey)

            prefsRepo.setIndiaFirstPriority(false)
            val channelOrderState = awaitItem()
            assertFalse(channelOrderState.indiaFirstPriority)
            assertEquals(ChannelSortOrder.CHANNEL_NUMBER, channelsRepo.observedFilters.last().sortOrder)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun heroChannel_prefersRecentsThenFavoritesThenFilteredChannels() = runTest {
        val channelsRepo = FakeChannelRepository(
            initialChannels = listOf(news, sports, kids),
            initialRecents = emptyList(),
            initialFavorites = listOf(sports)
        )
        val vm = createVm(channelsRepo)

        vm.uiState.test {
            val favHeroState = awaitItem()
            assertEquals("ch_sports", favHeroState.heroChannel?.stableKey)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
