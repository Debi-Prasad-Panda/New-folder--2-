package com.luminatv.app.core.designsystem.component

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.ThemeMode
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class UpdateActionPillTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun updateActionPill_transitionsThroughAvailableDownloadingAndReadyToInstall() {
        var state by mutableStateOf<UpdatePillState>(UpdatePillState.Hidden)
        var startUpdateCalled = false
        var installUpdateCalled = false

        composeRule.setContent {
            ObsidianTheme(themeMode = ThemeMode.DARK) {
                UpdateActionPill(
                    state = state,
                    onStartUpdate = { startUpdateCalled = true },
                    onInstallUpdate = { installUpdateCalled = true }
                )
            }
        }

        composeRule.onNodeWithTag("update_action_pill").assertDoesNotExist()

        state = UpdatePillState.Available(
            versionName = "2.5.0",
            changelog = "Frosted glass refresh"
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("update_action_pill").assertIsDisplayed()
        composeRule.onNodeWithText("Update").assertIsDisplayed()

        // Tap pill -> opens UpdateDetailsDialog
        composeRule.onNodeWithTag("update_action_pill").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("update_details_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("v2.5.0").assertIsDisplayed()
        composeRule.onNodeWithText("Frosted glass refresh").assertIsDisplayed()

        // Confirm update
        composeRule.onNodeWithTag("update_dialog_confirm_btn").performClick()
        composeRule.waitForIdle()
        assertTrue(startUpdateCalled)
        composeRule.onNodeWithTag("update_details_dialog").assertDoesNotExist()

        // Downloading state
        state = UpdatePillState.Downloading(progressPercent = 48, versionName = "2.5.0")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("48%").assertIsDisplayed()

        // ReadyToInstall state
        state = UpdatePillState.ReadyToInstall(versionName = "2.5.0")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Install").assertIsDisplayed()
        composeRule.onNodeWithTag("update_action_pill").performClick()
        composeRule.waitForIdle()
        assertTrue(installUpdateCalled)
    }
}
