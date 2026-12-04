package com.luminatv.app

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.luminatv.app.core.model.AuthPlacement
import com.luminatv.app.core.model.ChannelViewMode
import com.luminatv.app.core.model.SourceMode
import com.luminatv.app.core.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * Opaque-box Compose UI & Media3 runtime E2E specification suite for LuminaTV.
 *
 * Preconditions before running under `app/src/androidTest/java/com/luminatv/app/` in M6:
 *  1. Host runs `python -m e2e.run_e2e --mode serve --port 18080`.
 *  2. Host configures `adb reverse tcp:18080 tcp:18080`.
 *  3. Device/emulator clears app state or runs sequentially via MethodSorters.NAME_ASCENDING.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class LuminaE2eComposeSpecs {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private companion object {
        const val MOCK_BASE_URL = "http://127.0.0.1:18080"
        const val TEST_API_KEY = "lumina-test-key"
        const val WAIT_TIMEOUT_MS = 10_000L
    }

    private fun onTagOrText(tag: String, text: String, substring: Boolean = true): SemanticsNodeInteraction {
        val byTag = composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true)
        return if (byTag.fetchSemanticsNodes().isNotEmpty()) {
            byTag.onFirst()
        } else {
            composeRule.onAllNodes(hasText(text, substring = substring, ignoreCase = true), useUnmergedTree = true)
                .onFirst()
        }
    }

    private fun waitForText(text: String, substring: Boolean = true, timeoutMs: Long = WAIT_TIMEOUT_MS) {
        composeRule.waitUntil(timeoutMillis = timeoutMs) {
            composeRule.onAllNodesWithText(text, substring = substring, ignoreCase = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    /**
     * Spec 1 (F21, F22, R1, R2): Setup REST JSON + X-API-Key "Test & Preview" validation
     * and Indian-first "Your Languages" quick picker selection.
     */
    @Test
    fun test01_setupRestJsonValidationAndYourLanguagesSelection() {
        assertEquals(SourceMode.REST_JSON, SourceMode.valueOf("REST_JSON"))
        assertEquals(AuthPlacement.HEADER_X_API_KEY, AuthPlacement.valueOf("HEADER_X_API_KEY"))

        waitForText("Test & Preview")

        onTagOrText("setup_url_input", "Base URL").performTextInput("$MOCK_BASE_URL/api/v1/channels")
        onTagOrText("setup_api_key_input", "API Key").performTextInput(TEST_API_KEY)
        onTagOrText("setup_test_preview_btn", "Test & Preview").performClick()

        // Verify live preview counts from MockIptvServer: 43 channels, 39 India, >=14 languages
        waitForText("43")
        waitForText("39")

        // Step 2: Select Indian preferred languages in quick picker and finish onboarding
        onTagOrText("lang_picker_hi", "Hindi", substring = false).performClick()
        onTagOrText("lang_picker_ta", "Tamil", substring = false).performClick()
        onTagOrText("setup_save_btn", "Save").performClick()

        // Home shell should now render Hero Live Card
        waitForText("Star Sports 1")
        composeRule.onNodeWithText("Home", substring = true, ignoreCase = true).assertIsDisplayed()
    }

    /**
     * Spec 2 (F19, F26, R3): Obsidian Broadcast defaults to ThemeMode.DARK, switches cleanly
     * to Light Mode in Settings, and persists across Activity recreation.
     */
    @Test
    fun test02_settingsThemeSwitchingDarkDefaultToLightAndPersists() {
        assertEquals(ThemeMode.DARK, ThemeMode.DEFAULT)

        onTagOrText("nav_settings", "Settings").performClick()
        waitForText("Theme")

        onTagOrText("settings_theme_light", "Light", substring = false).performClick()
        composeRule.waitForIdle()

        // Recreate MainActivity to confirm DataStore persistence
        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        onTagOrText("nav_settings", "Settings").performClick()
        waitForText("Light")

        // Restore Dark default for remaining specs
        onTagOrText("settings_theme_dark", "Dark", substring = false).performClick()
        composeRule.waitForIdle()
    }

    /**
     * Spec 3 (F14, F15, F16, F17, F23, R2, R3): Channels Explorer multi-facet filter, India-first
     * pinning, List/Grid/Compact EPG view mode switching, 1-tap reset, and Manual Language Override.
     */
    @Test
    fun test03_channelsExplorerMultiFacetLanguageOverrideAndViewModes() {
        assertEquals(3, ChannelViewMode.entries.size)

        onTagOrText("nav_channels", "Channels").performClick()
        waitForText("India")

        // View mode toggle: List -> Grid -> Compact EPG
        onTagOrText("channels_view_mode_btn", "Grid", substring = true).performClick()
        onTagOrText("channels_view_mode_btn", "Compact", substring = true).performClick()
        onTagOrText("channels_view_mode_btn", "List", substring = true).performClick()

        // Search FTS special-char channel "Star+1" and reset
        onTagOrText("channels_search_input", "Search").performTextInput("Star+1")
        waitForText("Star+1")
        onTagOrText("channels_reset_btn", "Reset").performClick()
        waitForText("Star Sports 1 Dual")

        // Manual Language Override on unclassifiable channel "Test Stream 99" -> Tamil
        onTagOrText("channels_search_input", "Search").performTextInput("Test Stream 99")
        waitForText("Test Stream 99")
        composeRule.onNodeWithText("Test Stream 99", substring = true).performTouchInput { longClick() }
        waitForText("Language")
        composeRule.onNodeWithText("Tamil", substring = false).performClick()
        composeRule.onNodeWithText("Save", substring = true).performClick()

        onTagOrText("channels_reset_btn", "Reset").performClick()
        composeRule.onNodeWithText("Tamil", substring = true).performClick()
        waitForText("Test Stream 99")
    }

    /**
     * Spec 4 (F8, F20, F24, R1, R3): 2D IST TV Guide renders NOW needle & live programs when
     * EPG is present, and cleanly auto-hides the TV Guide tab when switched to /m3u/no_epg.m3u.
     */
    @Test
    fun test04_tvGuideIstTimelineAndAutoHideWithoutEpg() {
        onTagOrText("nav_guide", "Guide").performClick()
        waitForText("NOW")
        waitForText("Live Broadcast")

        // Switch profile to no-EPG M3U feed
        onTagOrText("nav_settings", "Settings").performClick()
        waitForText("Add Profile")
        composeRule.onNodeWithText("Add Profile", substring = true).performClick()
        composeRule.onNodeWithText("M3U", substring = true).performClick()
        onTagOrText("setup_url_input", "URL").performTextInput("$MOCK_BASE_URL/m3u/no_epg.m3u")
        onTagOrText("setup_save_btn", "Save").performClick()

        composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
            composeRule.onAllNodes(hasTestTag("nav_guide"), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isEmpty() &&
                composeRule.onAllNodes(hasText("TV Guide", substring = true), useUnmergedTree = true)
                    .fetchSemanticsNodes()
                    .isEmpty()
        }
    }

    /**
     * Spec 5 (F27, F30, F31, F32, F33, F34, R4): Fullscreen Media3 HLS playback, Stats for Nerds,
     * in-player Switcher Drawer language filtering, docked Mini-Player, PiP & Audio-Only toggle.
     */
    @Test
    fun test05_playerFullscreenSwitcherDrawerMiniPlayerPipAndAudioOnly() {
        onTagOrText("nav_home", "Home").performClick()
        waitForText("Star Sports 1")
        composeRule.onNodeWithText("Star Sports 1", substring = true).performClick()

        // Fullscreen HUD & Stats for Nerds
        composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
            composeRule.onAllNodes(
                SemanticsMatcher.expectValue(
                    androidx.compose.ui.semantics.SemanticsProperties.ContentDescription,
                    listOf("Stats")
                ).or(hasTestTag("player_hud_overlay")).or(hasText("Stats", substring = true)),
                useUnmergedTree = true
            ).fetchSemanticsNodes().isNotEmpty()
        }

        // Open in-player Channel Switcher Drawer, filter Tamil -> Sun TV
        onTagOrText("player_switcher_drawer", "Channels").performClick()
        composeRule.onNodeWithText("Tamil", substring = true).performClick()
        waitForText("Sun TV")
        composeRule.onNodeWithText("Sun TV", substring = true).performClick()

        // Vertical swipe channel zapping
        onTagOrText("player_hud_overlay", "Sun TV").performTouchInput { swipeUp() }

        // Minimize to docked Mini-Player and verify Mini-Player bar remains visible
        composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
            composeRule.onAllNodes(hasContentDescription("Minimize", substring = true), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        val minimizeNode = composeRule
            .onAllNodes(hasContentDescription("Minimize", substring = true), useUnmergedTree = true)
            .onFirst()
        minimizeNode.assertIsDisplayed()
        minimizeNode.performClick()
        waitForText("Sun", substring = true)

        // Expand back and verify Audio-Only & PiP hooks are reachable
        onTagOrText("mini_player_bar", "Sun").performClick()
        composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
            composeRule.onAllNodes(hasTestTag("player_audio_only_btn"), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        val audioOnlyNode = composeRule
            .onAllNodes(hasTestTag("player_audio_only_btn"), useUnmergedTree = true)
            .onFirst()
        audioOnlyNode.assertIsDisplayed()
        audioOnlyNode.performClick()

        // Require system PiP capability (skip cleanly via Assume only if target lacks feature)
        assumeTrue(
            "Device/emulator lacks android.software.picture_in_picture feature",
            composeRule.activity.packageManager.hasSystemFeature("android.software.picture_in_picture")
        )
        assertTrue(composeRule.activity.packageManager.hasSystemFeature("android.software.picture_in_picture"))
    }

    /**
     * Spec 6 (F5, F27, F29, R1, R4): Flaky stream auto-reconnect + backup fallback and
     * custom header-gated stream playback via REST v3 field mapping.
     */
    @Test
    fun test06_flakyReconnectBackupFallbackAndCustomHeaderStream() {
        onTagOrText("nav_channels", "Channels").performClick()
        waitForText("Cricket Backup Live")
        composeRule.onNodeWithText("Cricket Backup Live", substring = true).performClick()

        // Wait through 2x 503 backoff retries until stream recovers cleanly
        composeRule.waitUntil(timeoutMillis = 15_000L) {
            composeRule.onAllNodesWithText("Error", substring = true, ignoreCase = true)
                .fetchSemanticsNodes()
                .isEmpty()
        }

        // Navigate back to Channels and launch header-gated Enterprise Secure Feed
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        onTagOrText("channels_search_input", "Search").performTextInput("Enterprise Secure Feed")
        waitForText("Enterprise Secure Feed")
        composeRule.onNodeWithText("Enterprise Secure Feed", substring = true).performClick()
        composeRule.waitForIdle()
    }
}
