package com.luminatv.app.feature.settings

import app.cash.turbine.test
import com.luminatv.app.core.model.BufferProfile
import com.luminatv.app.core.model.DataSaverCap
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.SourceMode
import com.luminatv.app.core.model.SyncInterval
import com.luminatv.app.core.model.ThemeMode
import com.luminatv.app.core.security.ParentalPinManager
import com.luminatv.app.data.preferences.UserPreferences
import com.luminatv.app.data.repository.ChannelHealthTarget
import com.luminatv.app.data.repository.ChannelRepository
import com.luminatv.app.data.repository.StreamHealthUpdate
import com.luminatv.app.data.sync.StreamHealthChecker
import com.luminatv.app.testing.FakeChannelRepository
import com.luminatv.app.testing.FakeProfileRepository
import com.luminatv.app.testing.FakeSyncRepository
import com.luminatv.app.testing.FakeUserPreferencesRepository
import com.luminatv.app.testing.MainDispatcherRule
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeParentalPinManager(initialPin: String? = null) : ParentalPinManager {
        private var storedPin: String? = initialPin

        override suspend fun isPinSet(): Boolean = storedPin != null

        override suspend fun setPin(pin: String) {
            storedPin = pin
        }

        override suspend fun verifyPin(pin: String): Boolean = storedPin == pin

        override suspend fun clearPin() {
            storedPin = null
        }
    }

    private class HealthCheckFakeChannelRepository(
        private val targets: List<ChannelHealthTarget>
    ) : ChannelRepository by FakeChannelRepository() {
        val updatedBatches = mutableListOf<Map<String, StreamHealthUpdate>>()

        override suspend fun getChannelsForHealthCheck(profileId: String): List<ChannelHealthTarget> =
            targets.filter { it.profileId == profileId }

        override suspend fun updateStreamHealthBatch(
            profileId: String,
            updates: Map<String, StreamHealthUpdate>,
            checkedAtEpochMs: Long
        ) {
            updatedBatches += updates
        }
    }

    private fun createVm(
        prefsRepo: FakeUserPreferencesRepository = FakeUserPreferencesRepository(UserPreferences()),
        profileRepo: FakeProfileRepository = FakeProfileRepository(
            listOf(
                IptvProfile(
                    id = "p1",
                    name = "India Pro",
                    sourceMode = SourceMode.REST_JSON,
                    baseUrl = "https://iptv.example.in/api",
                    isActive = true
                )
            )
        ),
        syncRepo: FakeSyncRepository = FakeSyncRepository(),
        pinManager: FakeParentalPinManager = FakeParentalPinManager(),
        healthTargets: List<ChannelHealthTarget> = emptyList()
    ): SettingsViewModel {
        val healthChecker = StreamHealthChecker(
            okHttpClient = OkHttpClient(),
            channelRepository = HealthCheckFakeChannelRepository(healthTargets),
            userPreferencesRepository = prefsRepo
        )
        return SettingsViewModel(
            profileRepository = profileRepo,
            userPreferencesRepository = prefsRepo,
            syncRepository = syncRepo,
            parentalPinManager = pinManager,
            streamHealthChecker = healthChecker,
            computationDispatcher = mainDispatcherRule.dispatcher
        )
    }

    @Test
    fun setThemeMode_persistsDarkLightAndSystem() = runTest {
        val prefsRepo = FakeUserPreferencesRepository(UserPreferences(themeMode = ThemeMode.DARK))
        val vm = createVm(prefsRepo = prefsRepo)

        vm.uiState.test {
            val initial = awaitItem()
            assertEquals(ThemeMode.DARK, initial.themeMode)

            vm.setThemeMode(ThemeMode.LIGHT)
            assertEquals(ThemeMode.LIGHT, awaitItem().themeMode)
            assertEquals(ThemeMode.LIGHT, prefsRepo.current.themeMode)

            vm.setThemeMode(ThemeMode.SYSTEM)
            assertEquals(ThemeMode.SYSTEM, awaitItem().themeMode)
            assertEquals(ThemeMode.SYSTEM, prefsRepo.current.themeMode)
        }
    }

    @Test
    fun parentalPin_setVerifyChangeAndClear() = runTest {
        val pinManager = FakeParentalPinManager()
        val vm = createVm(pinManager = pinManager)

        vm.uiState.test {
            val initial = awaitItem()
            assertFalse(initial.isPinSet)

            // Reject non-4-digit PIN
            vm.setOrChangePin(currentPin = null, newPin = "12")
            val invalid = awaitItem()
            assertEquals("PIN must be exactly 4 digits", invalid.pinErrorMessage)
            assertFalse(invalid.isPinSet)

            // Set valid 4-digit PIN
            vm.setOrChangePin(currentPin = null, newPin = "1234")
            val enabled = awaitItem()
            assertTrue(enabled.isPinSet)
            assertNull(enabled.pinErrorMessage)
            assertEquals("PIN enabled", enabled.pinFeedbackMessage)

            // Wrong current PIN on clear
            vm.clearPin("9999")
            val wrongClear = awaitItem()
            assertEquals("Current PIN is incorrect", wrongClear.pinErrorMessage)
            assertTrue(wrongClear.isPinSet)

            // Correct current PIN on clear
            vm.clearPin("1234")
            val cleared = awaitItem()
            assertFalse(cleared.isPinSet)
            assertEquals("PIN cleared", cleared.pinFeedbackMessage)
        }
    }

    @Test
    fun runBulkHealthCheck_updatesHealthCheckProgress() = runTest {
        val targets = listOf(
            ChannelHealthTarget(
                stableKey = "ch_bad_1",
                profileId = "p1",
                streamUrl = "ftp://unsupported.example.in/1"
            ),
            ChannelHealthTarget(
                stableKey = "ch_bad_2",
                profileId = "p1",
                streamUrl = ""
            )
        )
        val vm = createVm(healthTargets = targets)

        vm.uiState.test {
            val initial = awaitItem()
            assertFalse(initial.healthCheckProgress.isRunning)

            vm.runBulkHealthCheck()
            // Wait until completed state is emitted
            var latest = awaitItem()
            while (latest.healthCheckProgress.isRunning) {
                latest = awaitItem()
            }
            assertEquals(2, latest.healthCheckProgress.totalCount)
            assertEquals(2, latest.healthCheckProgress.checkedCount)
            assertEquals(0, latest.healthCheckProgress.onlineCount)
            assertEquals(2, latest.healthCheckProgress.offlineCount)
        }
    }

    @Test
    fun preferencesAndSyncInterval_updateRepositories() = runTest {
        val prefsRepo = FakeUserPreferencesRepository(UserPreferences())
        val syncRepo = FakeSyncRepository()
        val vm = createVm(prefsRepo = prefsRepo, syncRepo = syncRepo)

        vm.uiState.test {
            awaitItem()
            vm.setBufferProfile(BufferProfile.ANTI_FREEZE)
            assertEquals(BufferProfile.ANTI_FREEZE, awaitItem().bufferProfile)

            vm.setDataSaverCap(DataSaverCap.CAP_480P)
            assertEquals(DataSaverCap.CAP_480P, awaitItem().dataSaverCap)

            vm.togglePreferredLanguage(LanguageCode.TAMIL)
            assertTrue(LanguageCode.TAMIL in awaitItem().preferredLanguages)

            vm.setSyncInterval(SyncInterval.HOURS_6)
            assertEquals(SyncInterval.HOURS_6, awaitItem().syncInterval)
            assertEquals(listOf(SyncInterval.HOURS_6 to "p1"), syncRepo.scheduledPeriodicCalls)
        }
    }
}
