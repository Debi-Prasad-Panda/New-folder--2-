package com.luminatv.app.feature.guide

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.core.model.EpgProgram
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.RawEpgProgram
import com.luminatv.app.core.model.SourceMode
import com.luminatv.app.data.repository.EpgRepository
import com.luminatv.app.testing.FakeChannelRepository
import com.luminatv.app.testing.FakeProfileRepository
import com.luminatv.app.testing.MainDispatcherRule
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class GuideViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val istZone: ZoneId = ZoneId.of("Asia/Kolkata")
    private var currentNowMs: Long = 1_733_328_900_000L // 2024-12-04T16:15:00Z -> 21:45 IST

    private val activeProfile = IptvProfile(
        id = "p1",
        name = "India Fiber",
        sourceMode = SourceMode.M3U_XMLTV,
        baseUrl = "https://example.in/playlist.m3u",
        isActive = true
    )

    private val sportsChannel = ChannelSummary(
        stableKey = "ch_ss1",
        profileId = "p1",
        name = "Star Sports 1 Hindi",
        channelNumber = 101,
        streamUrl = "https://cdn.example.in/ss1.m3u8",
        category = "Cricket & Sports",
        countryCode = "IN",
        languages = listOf(LanguageCode.HINDI, LanguageCode.ENGLISH),
        qualityTier = QualityTier.UHD_4K,
        epgChannelId = "ss1.in"
    )

    private val newsChannel = ChannelSummary(
        stableKey = "ch_aajtak",
        profileId = "p1",
        name = "Aaj Tak",
        channelNumber = 201,
        streamUrl = "https://cdn.example.in/aajtak.m3u8",
        category = "News",
        countryCode = "IN",
        languages = listOf(LanguageCode.HINDI),
        qualityTier = QualityTier.FHD_1080P,
        epgChannelId = "aajtak.in"
    )

    private val tamilChannel = ChannelSummary(
        stableKey = "ch_suntv",
        profileId = "p1",
        name = "Sun TV HD",
        channelNumber = 301,
        streamUrl = "https://cdn.example.in/suntv.m3u8",
        category = "Entertainment",
        countryCode = "IN",
        languages = listOf(LanguageCode.TAMIL),
        qualityTier = QualityTier.FHD_1080P,
        epgChannelId = "suntv.in"
    )

    private val liveCricketProgram = EpgProgram(
        id = 1L,
        epgChannelId = "ss1.in",
        title = "IND vs AUS 2nd Test",
        category = "Cricket",
        startTimeEpochMs = currentNowMs - 20 * 60_000L,
        endTimeEpochMs = currentNowMs + 40 * 60_000L
    )

    private val upcomingCricketProgram = EpgProgram(
        id = 2L,
        epgChannelId = "ss1.in",
        title = "Post-Match Show",
        category = "Sports",
        startTimeEpochMs = currentNowMs + 40 * 60_000L,
        endTimeEpochMs = currentNowMs + 100 * 60_000L
    )

    private val liveNewsProgram = EpgProgram(
        id = 3L,
        epgChannelId = "aajtak.in",
        title = "Halla Bol",
        category = "News",
        startTimeEpochMs = currentNowMs - 15 * 60_000L,
        endTimeEpochMs = currentNowMs + 45 * 60_000L
    )

    private fun createVm(
        channels: List<ChannelSummary> = listOf(sportsChannel, newsChannel, tamilChannel),
        programs: Map<String, List<EpgProgram>> = mapOf(
            "ss1.in" to listOf(liveCricketProgram, upcomingCricketProgram),
            "aajtak.in" to listOf(liveNewsProgram)
        )
    ): GuideViewModel {
        val channelRepo = FakeChannelRepository(initialChannels = channels)
        val profileRepo = FakeProfileRepository(initialProfiles = listOf(activeProfile))
        val epgRepo = TestEpgRepository(initialPrograms = programs)
        return GuideViewModel(
            channelRepository = channelRepo,
            epgRepository = epgRepo,
            profileRepository = profileRepo,
            computationDispatcher = mainDispatcherRule.dispatcher,
            clock = { currentNowMs },
            zoneId = istZone
        )
    }

    @Test
    fun epgWindowLoading_populatesProgramsAndAlignedIstWindow() = runTest {
        val vm = createVm()

        vm.uiState.test {
            val state = awaitItem()
            assertFalse(state.isLoading)
            assertEquals(3, state.channels.size)
            assertEquals("IST • UTC+05:30", state.timezoneLabel)
            assertEquals(7 * 3_600_000L, state.windowEndEpochMs - state.windowStartEpochMs)
            assertTrue(state.windowStartEpochMs <= currentNowMs - 3_600_000L)
            assertTrue(state.windowEndEpochMs >= currentNowMs + 5 * 3_600_000L)
            assertEquals(2, state.programsByChannelId["ss1.in"]?.size)
            assertEquals(1, state.programsByChannelId["aajtak.in"]?.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun languageAndCategoryFiltering_updatesChannelsAndClearRestoresAll() = runTest {
        val vm = createVm()

        vm.uiState.test {
            val initial = awaitItem()
            assertEquals(3, initial.channels.size)
            assertNull(initial.selectedLanguage)
            assertNull(initial.selectedCategory)

            vm.selectLanguage(LanguageCode.TAMIL)
            val tamilState = awaitUntil {
                it.selectedLanguage == LanguageCode.TAMIL && it.channels.size == 1
            }
            assertEquals(LanguageCode.TAMIL, tamilState.selectedLanguage)
            assertEquals(listOf("ch_suntv"), tamilState.channels.map { it.stableKey })

            // Tapping the same language again toggles it off
            vm.selectLanguage(LanguageCode.TAMIL)
            val clearedLangState = awaitUntil {
                it.selectedLanguage == null && it.channels.size == 3
            }
            assertNull(clearedLangState.selectedLanguage)
            assertEquals(3, clearedLangState.channels.size)

            vm.selectCategory("News")
            val newsState = awaitUntil {
                it.selectedCategory == "News" && it.channels.size == 1
            }
            assertEquals("News", newsState.selectedCategory)
            assertEquals(listOf("ch_aajtak"), newsState.channels.map { it.stableKey })

            vm.clearFilters()
            val restored = awaitUntil {
                it.selectedLanguage == null &&
                    it.selectedCategory == null &&
                    it.channels.size == 3
            }
            assertNull(restored.selectedLanguage)
            assertNull(restored.selectedCategory)
            assertEquals(3, restored.channels.size)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun liveProgramDetection_reminderAndJumpToNow_workAsExpected() = runTest {
        val vm = createVm()

        vm.uiState.test {
            val initial = awaitUntil { !it.isLoading }
            assertEquals(0, initial.jumpToNowSignal)

            // Select live program
            vm.selectProgram(sportsChannel, liveCricketProgram)
            val liveDetailState = awaitUntil { it.selectedProgramDetail?.program?.id == liveCricketProgram.id }
            val liveDetail = liveDetailState.selectedProgramDetail
            assertNotNull(liveDetail)
            assertTrue(liveDetail!!.isLive)
            assertFalse(liveDetail.isReminderSet)

            // Select upcoming program
            vm.selectProgram(sportsChannel, upcomingCricketProgram)
            val upcomingDetailState = awaitUntil { it.selectedProgramDetail?.program?.id == upcomingCricketProgram.id }
            val upcomingDetail = upcomingDetailState.selectedProgramDetail
            assertNotNull(upcomingDetail)
            assertFalse(upcomingDetail!!.isLive)

            // Toggle reminder on upcoming program
            vm.toggleReminder(upcomingCricketProgram)
            val remindedState = awaitUntil { it.selectedProgramDetail?.isReminderSet == true }
            assertTrue(remindedState.selectedProgramDetail!!.isReminderSet)
            assertEquals(
                setOf(GuideTimeFormatter.programReminderKey(upcomingCricketProgram)),
                remindedState.remindedProgramKeys
            )

            // Dismiss detail
            vm.dismissProgramDetail()
            val dismissedState = awaitUntil { it.selectedProgramDetail == null }
            assertNull(dismissedState.selectedProgramDetail)

            // Jump to NOW advances signal and recalculates window
            currentNowMs += 30 * 60_000L
            vm.jumpToNow()
            val jumpedState = awaitUntil { it.jumpToNowSignal == 1 }
            assertEquals(1, jumpedState.jumpToNowSignal)
            assertEquals(currentNowMs, jumpedState.nowEpochMs)

            cancelAndIgnoreRemainingEvents()
        }
    }

    private suspend fun <T> ReceiveTurbine<T>.awaitUntil(predicate: (T) -> Boolean): T {
        while (true) {
            val item = awaitItem()
            if (predicate(item)) return item
        }
    }

    private class TestEpgRepository(
        initialPrograms: Map<String, List<EpgProgram>>
    ) : EpgRepository {
        private val programsFlow = MutableStateFlow(initialPrograms)

        override fun observeHasEpgData(profileId: String?): Flow<Boolean> =
            programsFlow.map { it.isNotEmpty() }

        override fun observeEpgWindow(
            profileId: String,
            epgChannelIds: List<String>,
            windowStartEpochMs: Long,
            windowEndEpochMs: Long
        ): Flow<Map<String, List<EpgProgram>>> = programsFlow.map { map ->
            epgChannelIds.associateWith { id ->
                map[id].orEmpty().filter { program ->
                    program.endTimeEpochMs > windowStartEpochMs &&
                        program.startTimeEpochMs < windowEndEpochMs
                }
            }.filterValues { it.isNotEmpty() }
        }

        override fun observeProgramsForChannel(
            profileId: String,
            epgChannelId: String,
            windowStartEpochMs: Long,
            windowEndEpochMs: Long
        ): Flow<List<EpgProgram>> = programsFlow.map { it[epgChannelId].orEmpty() }

        override suspend fun getCurrentAndNextPrograms(
            profileId: String,
            epgChannelIds: List<String>,
            nowEpochMs: Long
        ): Map<String, Pair<EpgProgram?, EpgProgram?>> = emptyMap()

        override suspend fun replaceEpgPrograms(
            profileId: String,
            programs: List<RawEpgProgram>,
            retainFromEpochMs: Long
        ): Int = programs.size

        override suspend fun clearProfileEpg(profileId: String) {
            programsFlow.value = emptyMap()
        }
    }
}
