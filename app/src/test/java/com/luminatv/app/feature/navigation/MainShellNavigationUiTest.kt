package com.luminatv.app.feature.navigation

import android.app.Application
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.ChannelPlaybackTarget
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.ThemeMode
import com.luminatv.app.player.engine.M4FallbackPlayerController
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MainShellNavigationUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun tvGuideTab_isCompletelyOmittedWhenHasEpgIsFalseAndAppearsWhenTrue() {
        var hasEpg by mutableStateOf(false)
        val player = M4FallbackPlayerController()

        composeRule.setContent {
            val playerState by player.uiState.collectAsStateWithLifecycle()
            ObsidianTheme(themeMode = ThemeMode.DARK) {
                LuminaNavShell(
                    widthSizeClass = WindowWidthSizeClass.Compact,
                    hasEpgData = hasEpg,
                    playerState = playerState,
                    onPlayChannel = player::play,
                    onTogglePlayPause = player::togglePlayPause,
                    onZapNext = player::zapNext,
                    onZapPrev = player::zapPrev,
                    onStopPlayback = player::stop,
                    onExpandMiniPlayer = player::expandFullscreen,
                    onMinimizePlayer = player::minimizeToMiniPlayer,
                    onSetBufferProfile = player::setBufferProfile,
                    onSetAspectRatio = player::setAspectRatio,
                    onSetAudioOnly = player::setAudioOnly,
                    onNavigateToAddProfile = {},
                    homeContent = { _, _, _ -> ChannelsPlaceholderScreen() },
                    guideContent = { play -> GuidePlaceholderScreen(onPlayChannel = play) }
                )
            }
        }

        // Absent from semantics tree when hasEpgData == false
        assertTrue(
            composeRule.onAllNodes(hasTestTag("nav_guide"), useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeRule.onAllNodes(hasText("TV Guide", substring = true), useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )

        // Appears when hasEpgData becomes true
        hasEpg = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_guide").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_guide").performClick()
        composeRule.onNodeWithTag("guide_placeholder_screen").assertIsDisplayed()

        // Disappears again and switches back away from Guide if EPG disappears
        hasEpg = false
        composeRule.waitForIdle()
        assertTrue(
            composeRule.onAllNodes(hasTestTag("nav_guide"), useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    fun adaptiveLayout_switchesBetweenNavigationBarAndNavigationRail() {
        var widthClass by mutableStateOf(WindowWidthSizeClass.Compact)
        val player = M4FallbackPlayerController()

        composeRule.setContent {
            val playerState by player.uiState.collectAsStateWithLifecycle()
            ObsidianTheme(themeMode = ThemeMode.DARK) {
                LuminaNavShell(
                    widthSizeClass = widthClass,
                    hasEpgData = true,
                    playerState = playerState,
                    onPlayChannel = player::play,
                    onTogglePlayPause = player::togglePlayPause,
                    onZapNext = player::zapNext,
                    onZapPrev = player::zapPrev,
                    onStopPlayback = player::stop,
                    onExpandMiniPlayer = player::expandFullscreen,
                    onMinimizePlayer = player::minimizeToMiniPlayer,
                    onSetBufferProfile = player::setBufferProfile,
                    onSetAspectRatio = player::setAspectRatio,
                    onSetAudioOnly = player::setAudioOnly,
                    onNavigateToAddProfile = {},
                    homeContent = { _, _, _ -> ChannelsPlaceholderScreen() },
                    guideContent = { play -> GuidePlaceholderScreen(onPlayChannel = play) }
                )
            }
        }

        composeRule.onNodeWithTag("lumina_bottom_nav").assertIsDisplayed()
        composeRule.onNodeWithTag("lumina_nav_rail").assertDoesNotExist()

        widthClass = WindowWidthSizeClass.Expanded
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("lumina_nav_rail").assertIsDisplayed()
        composeRule.onNodeWithTag("lumina_bottom_nav").assertDoesNotExist()
    }

    @Test
    fun miniPlayerBar_appearsOnPlayAndOpensInfoSheetOnTap() {
        val player = M4FallbackPlayerController()
        val ch = ChannelPlaybackTarget(
            stableKey = "ss1",
            name = "Star Sports 1",
            channelNumber = 101,
            streamUrl = "https://cdn.example.in/ss1.m3u8",
            primaryLanguage = LanguageCode.HINDI,
            qualityTier = QualityTier.UHD_4K
        )

        composeRule.setContent {
            val playerState by player.uiState.collectAsStateWithLifecycle()
            ObsidianTheme(themeMode = ThemeMode.DARK) {
                LuminaNavShell(
                    widthSizeClass = WindowWidthSizeClass.Compact,
                    hasEpgData = false,
                    playerState = playerState,
                    onPlayChannel = player::play,
                    onTogglePlayPause = player::togglePlayPause,
                    onZapNext = player::zapNext,
                    onZapPrev = player::zapPrev,
                    onStopPlayback = player::stop,
                    onExpandMiniPlayer = player::expandFullscreen,
                    onMinimizePlayer = player::minimizeToMiniPlayer,
                    onSetBufferProfile = player::setBufferProfile,
                    onSetAspectRatio = player::setAspectRatio,
                    onSetAudioOnly = player::setAudioOnly,
                    onNavigateToAddProfile = {},
                    homeContent = { _, _, _ -> ChannelsPlaceholderScreen() },
                    guideContent = { play -> GuidePlaceholderScreen(onPlayChannel = play) }
                )
            }
        }

        composeRule.onNodeWithTag("mini_player_bar").assertDoesNotExist()

        player.play(ch, listOf(ch))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mini_player_bar").assertIsDisplayed()

        composeRule.onNodeWithTag("mini_player_bar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("m4_playback_info_sheet").assertIsDisplayed()

        composeRule.onNodeWithText("Stop").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse(player.uiState.value.isMiniPlayerVisible)
        assertFalse(player.uiState.value.isFullscreen)
    }
}
