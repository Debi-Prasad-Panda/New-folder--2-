package com.luminatv.app.feature.setup

import app.cash.turbine.test
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.SourceMode
import com.luminatv.app.core.model.SyncInterval
import com.luminatv.app.data.preferences.UserPreferences
import com.luminatv.app.data.sync.SyncResult
import com.luminatv.app.testing.FakeProfileRepository
import com.luminatv.app.testing.FakeSyncRepository
import com.luminatv.app.testing.FakeUserPreferencesRepository
import com.luminatv.app.testing.MainDispatcherRule
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SetupViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun createSut(
        prefs: FakeUserPreferencesRepository = FakeUserPreferencesRepository(),
        profiles: FakeProfileRepository = FakeProfileRepository(),
        sync: FakeSyncRepository = FakeSyncRepository()
    ): Triple<SetupViewModel, FakeProfileRepository, Triple<FakeUserPreferencesRepository, FakeSyncRepository, SetupViewModel>> {
        val vm = SetupViewModel(profiles, prefs, sync)
        return Triple(vm, profiles, Triple(prefs, sync, vm))
    }

    @Test
    fun initialOnboardingState_startsWithEmptySelectedLanguages() {
        val prefs = FakeUserPreferencesRepository()
        val profiles = FakeProfileRepository()
        val sync = FakeSyncRepository()
        val vm = SetupViewModel(profiles, prefs, sync)

        vm.configure(isAddProfileMode = false)

        val state = vm.uiState.value
        assertFalse(state.isAddProfileMode)
        assertTrue(state.selectedLanguages.isEmpty())
        assertFalse(state.canTestOrSave)
    }

    @Test
    fun testConnection_successAndClearingOnInputEdit() = runTest {
        val prefs = FakeUserPreferencesRepository()
        val profiles = FakeProfileRepository()
        val sync = FakeSyncRepository()
        val vm = SetupViewModel(profiles, prefs, sync)

        vm.configure(isAddProfileMode = false)
        vm.updateBaseUrl("http://127.0.0.1:18080/api/v1/channels")
        vm.updateApiKey("lumina-test-key")
        assertTrue(vm.uiState.value.canTestOrSave)

        vm.testConnection()
        val preview = vm.uiState.value.connectionPreview
        assertNotNull(preview)
        assertEquals(43, preview?.totalChannels)
        assertEquals(39, preview?.indiaChannelCount)

        // Editing URL clears stale preview
        vm.updateBaseUrl("http://127.0.0.1:18080/api/v2/channels")
        assertNull(vm.uiState.value.connectionPreview)
    }

    @Test
    fun testConnection_failureRedactsSecretAndExposesError() = runTest {
        val prefs = FakeUserPreferencesRepository()
        val profiles = FakeProfileRepository()
        val sync = FakeSyncRepository().apply {
            nextTestResult = Result.failure(IllegalStateException("Auth failed for super-secret-key"))
        }
        val vm = SetupViewModel(profiles, prefs, sync)

        vm.configure(isAddProfileMode = false)
        vm.updateBaseUrl("http://127.0.0.1:18080/api/v1/channels")
        vm.updateApiKey("super-secret-key")
        vm.testConnection()

        assertNull(vm.uiState.value.connectionPreview)
        val err = vm.uiState.value.testErrorMessage
        assertNotNull(err)
        assertFalse(err!!.contains("super-secret-key"))
    }

    @Test
    fun saveProfile_withSelectedLanguagesAndBlankName_persistsAndCompletes() = runTest {
        val prefs = FakeUserPreferencesRepository()
        val profiles = FakeProfileRepository()
        val sync = FakeSyncRepository()
        val vm = SetupViewModel(profiles, prefs, sync)

        vm.configure(isAddProfileMode = false)
        vm.updateBaseUrl("http://127.0.0.1:18080/api/v1/channels")
        vm.updateApiKey("lumina-test-key")
        vm.toggleLanguage(LanguageCode.HINDI)
        vm.toggleLanguage(LanguageCode.TAMIL)

        vm.events.test {
            vm.saveProfile()
            val event = awaitItem() as SetupEvent.Completed
            assertEquals("profile-1", event.profileId)
            assertTrue(event.syncResult is SyncResult.Success)
        }

        val savedProfile = profiles.getActiveProfile()
        assertNotNull(savedProfile)
        assertTrue(savedProfile!!.name.isNotBlank())
        assertEquals(setOf(LanguageCode.HINDI, LanguageCode.TAMIL), prefs.current.preferredLanguages)
        assertTrue(prefs.current.onboardingCompleted)
        assertEquals(listOf(SyncInterval.HOURS_12 to "profile-1"), sync.scheduledPeriodicCalls)
        assertEquals(listOf("profile-1"), sync.syncNowCalls)
    }

    @Test
    fun saveProfile_withNoLanguagesSelected_fallsBackToDefaultPreferredLanguages() = runTest {
        val prefs = FakeUserPreferencesRepository()
        val profiles = FakeProfileRepository()
        val sync = FakeSyncRepository()
        val vm = SetupViewModel(profiles, prefs, sync)

        vm.configure(isAddProfileMode = false)
        vm.updateBaseUrl("http://127.0.0.1:18080/api/v1/channels")

        vm.events.test {
            vm.saveProfile()
            awaitItem()
        }

        assertEquals(UserPreferences.DEFAULT_PREFERRED_LANGUAGES, prefs.current.preferredLanguages)
        assertTrue(prefs.current.onboardingCompleted)
    }

    @Test
    fun saveProfile_transientSyncFailureStillEmitsCompletionAndEnqueuesFallback() = runTest {
        val prefs = FakeUserPreferencesRepository()
        val profiles = FakeProfileRepository()
        val sync = FakeSyncRepository().apply {
            nextSyncResult = SyncResult.Failure(message = "Timeout", isTransient = true)
        }
        val vm = SetupViewModel(profiles, prefs, sync)

        vm.configure(isAddProfileMode = false)
        vm.updateSourceMode(SourceMode.M3U_XMLTV)
        vm.updateBaseUrl("http://127.0.0.1:18080/m3u/no_epg.m3u")

        vm.events.test {
            vm.saveProfile()
            val event = awaitItem() as SetupEvent.Completed
            assertTrue(event.syncResult is SyncResult.Failure)
        }

        assertEquals(listOf("profile-1"), sync.immediateSyncCalls)
    }

    @Test
    fun addProfileMode_preservesExistingPreferredLanguages() = runTest {
        val initialLangs = setOf(LanguageCode.MALAYALAM, LanguageCode.TAMIL)
        val prefs = FakeUserPreferencesRepository(
            UserPreferences(preferredLanguages = initialLangs, onboardingCompleted = true)
        )
        val profiles = FakeProfileRepository()
        val sync = FakeSyncRepository()
        val vm = SetupViewModel(profiles, prefs, sync)

        vm.configure(isAddProfileMode = true)
        vm.updateSourceMode(SourceMode.M3U_XMLTV)
        vm.updateBaseUrl("http://127.0.0.1:18080/m3u/no_epg.m3u")

        vm.events.test {
            vm.saveProfile()
            awaitItem()
        }

        assertEquals(initialLangs, prefs.current.preferredLanguages)
    }
}
