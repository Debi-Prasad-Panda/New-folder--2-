package com.luminatv.app.feature.home

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelPlaybackTarget
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.ThemeMode
import com.luminatv.app.testing.FakeChannelRepository
import com.luminatv.app.testing.FakeProfileRepository
import com.luminatv.app.testing.FakeSyncRepository
import com.luminatv.app.testing.FakeUserPreferencesRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HomeScreenUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun homeScreen_rendersHeroSpotlightAndTriggersPlayAndSeeAll() {
        val hero = ChannelSummary(
            stableKey = "ss1",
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
        val news = ChannelSummary(
            stableKey = "aaj",
            profileId = "p1",
            name = "Aaj Tak",
            channelNumber = 201,
            streamUrl = "https://cdn.example.in/aaj.m3u8",
            category = "News",
            countryCode = "IN",
            languages = listOf(LanguageCode.HINDI),
            qualityTier = QualityTier.FHD_1080P
        )

        val channelRepo = FakeChannelRepository(
            initialChannels = listOf(hero, news),
            initialRecents = listOf(hero)
        )
        val viewModel = HomeViewModel(
            channelRepository = channelRepo,
            profileRepository = FakeProfileRepository(),
            userPreferencesRepository = FakeUserPreferencesRepository(),
            syncRepository = FakeSyncRepository()
        )

        var playedTarget: ChannelPlaybackTarget? = null
        var navigatedFilter: ChannelFilterState? = null

        composeRule.setContent {
            ObsidianTheme(themeMode = ThemeMode.DARK) {
                HomeScreen(
                    onPlayChannel = { target, _ -> playedTarget = target },
                    onNavigateToChannels = { filter -> navigatedFilter = filter },
                    viewModel = viewModel
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasTestTag("home_hero_card")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("home_hero_card").assertIsDisplayed()
        composeRule.onNodeWithTag("home_screen").performScrollToNode(hasText("Recently Watched"))
        composeRule.onNodeWithText("Recently Watched").assertIsDisplayed()
        composeRule.onNodeWithTag("home_screen").performScrollToNode(hasText("Cricket & Sports"))
        composeRule.onAllNodesWithText("Cricket & Sports").onFirst().assertIsDisplayed()

        composeRule.onNodeWithTag("home_screen").performScrollToNode(hasTestTag("home_watch_live_btn"))
        composeRule.onNodeWithTag("home_watch_live_btn").performClick()
        composeRule.waitForIdle()
        assertEquals("ss1", playedTarget?.stableKey)
        assertEquals(listOf("ss1"), channelRepo.recordedWatchKeys)

        composeRule.onNodeWithTag("home_screen").performScrollToNode(hasTestTag("home_quick_rail"))
        composeRule.onNodeWithTag("home_quick_rail").performScrollToNode(hasText("4K UHD"))
        composeRule.onNodeWithText("4K UHD").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Explore All").fetchSemanticsNodes().isNotEmpty() ||
                runCatching {
                    composeRule.onNodeWithTag("home_quick_rail").performScrollToNode(hasText("Explore All"))
                    true
                }.getOrDefault(false)
        }
        composeRule.onNodeWithTag("home_quick_rail").performScrollToNode(hasText("Explore All"))
        composeRule.onNodeWithText("Explore All").performClick()
        composeRule.waitForIdle()
        assertNotNull(navigatedFilter)
        assertEquals(setOf(QualityTier.UHD_4K), navigatedFilter?.selectedQualities)
    }
}
