package com.luminatv.app.feature.navigation

import app.cash.turbine.test
import com.luminatv.app.MainViewModel
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.SourceMode
import com.luminatv.app.core.model.ThemeMode
import com.luminatv.app.data.preferences.UserPreferences
import com.luminatv.app.player.engine.M4FallbackPlayerController
import com.luminatv.app.testing.FakeEpgRepository
import com.luminatv.app.testing.FakeProfileRepository
import com.luminatv.app.testing.FakeUserPreferencesRepository
import com.luminatv.app.testing.MainDispatcherRule
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class NavigationViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun startupGate_routesToSetupWhenNoProfilesAndMainShellWhenProfileExists() = runTest {
        val prefs = FakeUserPreferencesRepository(UserPreferences(themeMode = ThemeMode.DARK))
        val profiles = FakeProfileRepository()
        val epg = FakeEpgRepository(initialHasEpg = false)
        val vm = MainViewModel(prefs, profiles, epg, M4FallbackPlayerController())

        vm.uiState.test {
            val noProfileState = awaitItem()
            assertFalse(noProfileState.isLoading)
            assertFalse(noProfileState.hasProfiles)
            assertEquals(ThemeMode.DARK, noProfileState.themeMode)
            assertFalse(noProfileState.hasEpgData)

            profiles.saveProfile(
                IptvProfile(
                    id = "p1",
                    name = "Test",
                    sourceMode = SourceMode.REST_JSON,
                    baseUrl = "http://127.0.0.1:18080/api"
                ),
                com.luminatv.app.core.model.ProfileSecret()
            )
            val withProfileState = awaitItem()
            assertTrue(withProfileState.hasProfiles)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun themeModeAndHasEpgData_updateReactively() = runTest {
        val prefs = FakeUserPreferencesRepository(UserPreferences(themeMode = ThemeMode.DARK))
        val profiles = FakeProfileRepository(
            listOf(
                IptvProfile(
                    id = "p1",
                    name = "Demo",
                    sourceMode = SourceMode.REST_JSON,
                    baseUrl = "https://example.com"
                )
            )
        )
        val epg = FakeEpgRepository(initialHasEpg = false)
        val vm = MainViewModel(prefs, profiles, epg, M4FallbackPlayerController())

        vm.uiState.test {
            val initial = awaitItem()
            assertEquals(ThemeMode.DARK, initial.themeMode)
            assertFalse(initial.hasEpgData)

            prefs.setThemeMode(ThemeMode.LIGHT)
            assertEquals(ThemeMode.LIGHT, awaitItem().themeMode)

            epg.hasEpgFlow.value = true
            assertTrue(awaitItem().hasEpgData)

            epg.hasEpgFlow.value = false
            assertFalse(awaitItem().hasEpgData)

            cancelAndIgnoreRemainingEvents()
        }
    }
}
