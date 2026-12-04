package com.luminatv.app.data.preferences

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import app.cash.turbine.test
import com.luminatv.app.core.model.BufferProfile
import com.luminatv.app.core.model.ChannelViewMode
import com.luminatv.app.core.model.DataSaverCap
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.SyncInterval
import com.luminatv.app.core.model.ThemeMode
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class UserPreferencesRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var dataStoreFile: File
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var repository: UserPreferencesRepositoryImpl

    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    @Before
    fun setUp() {
        dataStoreFile = tempFolder.newFile("test_user_prefs.preferences_pb")
        dataStore = PreferenceDataStoreFactory.create(
            produceFile = { dataStoreFile }
        )
        repository = UserPreferencesRepositoryImpl(
            dataStore = dataStore,
            json = json
        )
    }

    @Test
    fun initialPreferences_matchIndiaFirstAndDarkModeDefaults() = runTest {
        val initial = repository.preferences.first()
        assertEquals(ThemeMode.DARK, initial.themeMode)
        assertTrue(initial.indiaFirstPriority)
        assertEquals(SyncInterval.HOURS_12, initial.syncInterval)
        assertEquals(BufferProfile.BALANCED, initial.bufferProfile)
        assertEquals(DataSaverCap.CAP_720P, initial.dataSaverCap)
        assertEquals(ChannelViewMode.LIST, initial.channelViewMode)
        assertTrue(initial.hideAdultGroups)
        assertFalse(initial.audioSoftwareFallback)
        assertFalse(initial.onboardingCompleted)
        assertNull(initial.customUserAgent)
        assertEquals(emptyMap<String, String>(), initial.customHeaders)
        assertNull(initial.activeProfileId)
        assertEquals(UserPreferences.DEFAULT_PREFERRED_LANGUAGES, initial.preferredLanguages)
    }

    @Test
    fun setters_roundTripAllPreferenceFieldsIncludingEmptyLanguages() = runTest {
        repository.preferences.test {
            assertEquals(ThemeMode.DARK, awaitItem().themeMode)

            repository.setThemeMode(ThemeMode.LIGHT)
            assertEquals(ThemeMode.LIGHT, awaitItem().themeMode)

            repository.setPreferredLanguages(setOf(LanguageCode.TAMIL, LanguageCode.BENGALI))
            assertEquals(
                setOf(LanguageCode.TAMIL, LanguageCode.BENGALI),
                awaitItem().preferredLanguages
            )

            // Explicitly clearing preferred languages must stay empty instead of snapping back to defaults
            repository.setPreferredLanguages(emptySet())
            assertEquals(emptySet<LanguageCode>(), awaitItem().preferredLanguages)

            repository.setIndiaFirstPriority(false)
            assertFalse(awaitItem().indiaFirstPriority)

            repository.setSyncInterval(SyncInterval.HOURS_24)
            assertEquals(SyncInterval.HOURS_24, awaitItem().syncInterval)

            repository.setBufferProfile(BufferProfile.FAST_ZAP)
            assertEquals(BufferProfile.FAST_ZAP, awaitItem().bufferProfile)

            repository.setDataSaverCap(DataSaverCap.CAP_480P)
            assertEquals(DataSaverCap.CAP_480P, awaitItem().dataSaverCap)

            repository.setCustomUserAgent("LuminaTV-Player/2.0")
            assertEquals("LuminaTV-Player/2.0", awaitItem().customUserAgent)

            repository.setCustomHeaders(mapOf("Referer" to "https://cdn.example.in"))
            assertEquals(
                mapOf("Referer" to "https://cdn.example.in"),
                awaitItem().customHeaders
            )

            repository.setChannelViewMode(ChannelViewMode.COMPACT_EPG)
            assertEquals(ChannelViewMode.COMPACT_EPG, awaitItem().channelViewMode)

            repository.setActiveProfileId("prof-in-01")
            assertEquals("prof-in-01", awaitItem().activeProfileId)

            repository.setHideAdultGroups(false)
            assertFalse(awaitItem().hideAdultGroups)

            repository.setAudioSoftwareFallback(true)
            assertTrue(awaitItem().audioSoftwareFallback)

            repository.setOnboardingCompleted(true)
            assertTrue(awaitItem().onboardingCompleted)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun corruptJsonAndUnknownEnumValues_fallBackSafelyToDefaults() = runTest {
        dataStore.edit { prefs ->
            prefs[UserPreferencesRepositoryImpl.KEY_THEME_MODE] = "NON_EXISTENT_THEME"
            prefs[UserPreferencesRepositoryImpl.KEY_SYNC_INTERVAL] = "EVERY_SECOND"
            prefs[UserPreferencesRepositoryImpl.KEY_BUFFER_PROFILE] = "BROKEN"
            prefs[UserPreferencesRepositoryImpl.KEY_DATA_SAVER_CAP] = "8K_CAP"
            prefs[UserPreferencesRepositoryImpl.KEY_CHANNEL_VIEW_MODE] = "CAROUSEL"
            prefs[UserPreferencesRepositoryImpl.KEY_CUSTOM_HEADERS_JSON] = "{not-valid-json"
        }

        val loaded = repository.preferences.first()
        assertEquals(ThemeMode.DARK, loaded.themeMode)
        assertEquals(SyncInterval.HOURS_12, loaded.syncInterval)
        assertEquals(BufferProfile.BALANCED, loaded.bufferProfile)
        assertEquals(DataSaverCap.CAP_720P, loaded.dataSaverCap)
        assertEquals(ChannelViewMode.LIST, loaded.channelViewMode)
        assertEquals(emptyMap<String, String>(), loaded.customHeaders)
    }

    @Test
    fun userPreferencesDataStoreName_isDistinctFromSecurityVaultDataStores() {
        assertNotEquals("luminatv_credential_vault", PreferencesModule.USER_PREFERENCES_DATASTORE_NAME)
        assertNotEquals("luminatv_parental_pin", PreferencesModule.USER_PREFERENCES_DATASTORE_NAME)
        assertEquals("luminatv_user_preferences", PreferencesModule.USER_PREFERENCES_DATASTORE_NAME)
    }
}
