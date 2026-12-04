package com.luminatv.app.feature

import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.ChannelPlaybackTarget
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.ThemeMode
import com.luminatv.app.data.sync.SyncRepository
import com.luminatv.app.feature.navigation.ChannelsPlaceholderScreen
import com.luminatv.app.feature.navigation.LuminaNavShell
import com.luminatv.app.feature.setup.SetupScreenContent
import com.luminatv.app.feature.setup.SetupUiState
import com.luminatv.app.player.engine.PlayerController
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import javax.inject.Inject
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@HiltAndroidTest
class M4ACoreUiTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Inject
    lateinit var playerController: PlayerController

    @Inject
    lateinit var syncRepository: SyncRepository

    @Before
    fun setUp() {
        hiltRule.inject()
        playerController.stop()
    }

    @Test
    fun setupContent_rendersRequiredE2eTags() {
        composeRule.setContent {
            ObsidianTheme(themeMode = ThemeMode.DARK) {
                SetupScreenContent(
                    state = SetupUiState(),
                    onProfileNameChange = {},
                    onSourceModeChange = {},
                    onBaseUrlChange = {},
                    onPasteBaseUrl = {},
                    onEpgUrlChange = {},
                    onApiKeyChange = {},
                    onPasteApiKey = {},
                    onAuthPlacementChange = {},
                    onCustomHeaderNameChange = {},
                    onQueryParamNameChange = {},
                    onUsernameChange = {},
                    onPasswordChange = {},
                    onToggleAdvanced = {},
                    onJsonFieldMappingChange = {},
                    onAddCustomHeader = {},
                    onUpdateCustomHeader = { _, _, _ -> },
                    onRemoveCustomHeader = {},
                    onTestConnection = {},
                    onToggleLanguage = {},
                    onToggleShowAllGlobalLanguages = {},
                    onSaveProfile = {}
                )
            }
        }

        composeRule.onNodeWithTag("setup_url_input").assertIsDisplayed()
        composeRule.onNodeWithTag("setup_api_key_input").assertIsDisplayed()
        composeRule.onNodeWithTag("setup_test_preview_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("lang_picker_hi").assertIsDisplayed()
        composeRule.onNodeWithTag("setup_save_btn").assertIsDisplayed()
    }

    @Test
    fun navShell_enforcesEpgAutoHideAndHiltPlayerMiniBar() {
        var hasEpg by mutableStateOf(false)
        val ch = ChannelPlaybackTarget(
            stableKey = "dd1",
            name = "DD National",
            channelNumber = 1,
            streamUrl = "https://cdn.example.in/dd1.m3u8",
            primaryLanguage = LanguageCode.HINDI,
            qualityTier = QualityTier.FHD_1080P
        )

        composeRule.setContent {
            val playerState by playerController.uiState.collectAsStateWithLifecycle()
            ObsidianTheme(themeMode = ThemeMode.DARK) {
                LuminaNavShell(
                    widthSizeClass = WindowWidthSizeClass.Compact,
                    hasEpgData = hasEpg,
                    playerState = playerState,
                    onPlayChannel = playerController::play,
                    onTogglePlayPause = playerController::togglePlayPause,
                    onZapNext = playerController::zapNext,
                    onZapPrev = playerController::zapPrev,
                    onStopPlayback = playerController::stop,
                    onExpandMiniPlayer = playerController::expandFullscreen,
                    onMinimizePlayer = playerController::minimizeToMiniPlayer,
                    onSetBufferProfile = playerController::setBufferProfile,
                    onSetAspectRatio = playerController::setAspectRatio,
                    onSetAudioOnly = playerController::setAudioOnly,
                    onNavigateToAddProfile = {},
                    homeContent = { _, _, _ -> ChannelsPlaceholderScreen() }
                )
            }
        }

        assertTrue(
            composeRule.onAllNodes(hasTestTag("nav_guide"), useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeRule.onAllNodes(hasText("TV Guide", substring = true), useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )

        hasEpg = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_guide").assertIsDisplayed()

        playerController.play(ch, listOf(ch))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mini_player_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("mini_player_bar").performClick()
        composeRule.onNodeWithTag("m4_playback_info_sheet").assertIsDisplayed()
    }
}
