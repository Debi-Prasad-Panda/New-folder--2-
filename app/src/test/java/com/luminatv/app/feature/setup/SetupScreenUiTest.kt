package com.luminatv.app.feature.setup

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.SourceMode
import com.luminatv.app.core.model.ThemeMode
import com.luminatv.app.testing.FakeProfileRepository
import com.luminatv.app.testing.FakeSyncRepository
import com.luminatv.app.testing.FakeUserPreferencesRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SetupScreenUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun onboardingFlow_testPreviewSelectLanguagesAndSaveWithoutHiddenNextStep() {
        val prefs = FakeUserPreferencesRepository()
        val profiles = FakeProfileRepository()
        val sync = FakeSyncRepository()
        val viewModel = SetupViewModel(profiles, prefs, sync)
        var completedCalled = false

        composeRule.setContent {
            ObsidianTheme(themeMode = ThemeMode.DARK) {
                SetupScreen(
                    isAddProfileMode = false,
                    onSetupComplete = { completedCalled = true },
                    viewModel = viewModel
                )
            }
        }

        composeRule.onNodeWithTag("setup_url_input")
            .performScrollTo()
            .performTextInput("http://127.0.0.1:18080/api/v1/channels")
        composeRule.onNodeWithTag("setup_api_key_input")
            .performScrollTo()
            .performTextInput("lumina-test-key")
        composeRule.onNodeWithTag("setup_test_preview_btn")
            .performScrollTo()
            .performClick()

        composeRule.onNodeWithText("43").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("39").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("lang_picker_hi")
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag("lang_picker_ta")
            .performScrollTo()
            .performClick()

        composeRule.onNodeWithTag("setup_save_btn")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()

        composeRule.waitForIdle()
        assertTrue(completedCalled)
        assertEquals(setOf(LanguageCode.HINDI, LanguageCode.TAMIL), prefs.current.preferredLanguages)
    }

    @Test
    fun addProfileMode_m3uSaveEnabledDirectlyWithoutTestPreview() {
        val prefs = FakeUserPreferencesRepository()
        val profiles = FakeProfileRepository()
        val sync = FakeSyncRepository()
        val viewModel = SetupViewModel(profiles, prefs, sync)
        var completedCalled = false

        composeRule.setContent {
            ObsidianTheme(themeMode = ThemeMode.DARK) {
                SetupScreen(
                    isAddProfileMode = true,
                    onNavigateBack = {},
                    onSetupComplete = { completedCalled = true },
                    viewModel = viewModel
                )
            }
        }

        composeRule.onNodeWithTag("setup_mode_m3u_xmltv").performClick()
        composeRule.onNodeWithTag("setup_url_input")
            .performScrollTo()
            .performTextInput("http://127.0.0.1:18080/m3u/no_epg.m3u")

        // "Your Languages" is hidden in Add Profile mode
        composeRule.onNode(hasText("Your Languages")).assertDoesNotExist()
        composeRule.onNode(hasTestTag("lang_picker_hi")).assertDoesNotExist()

        composeRule.onNodeWithTag("setup_save_btn")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()

        composeRule.waitForIdle()
        assertTrue(completedCalled)
        assertEquals(SourceMode.M3U_XMLTV, profiles.observeActiveProfile().let { viewModel.uiState.value.sourceMode })
    }
}
