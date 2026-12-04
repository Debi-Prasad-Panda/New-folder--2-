package com.luminatv.app.data.repository

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.luminatv.app.core.database.LuminaDatabase
import com.luminatv.app.core.database.query.FilterQueryBuilderImpl
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelSortOrder
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageMatchMode
import com.luminatv.app.core.model.LanguageResolutionSource
import com.luminatv.app.core.model.RawChannel
import com.luminatv.app.data.classifier.CategoryNormalizer
import com.luminatv.app.data.classifier.CountryNormalizer
import com.luminatv.app.data.classifier.DefaultLanguageResolver
import com.luminatv.app.data.classifier.QualityNormalizer
import com.luminatv.app.data.preferences.UserPreferencesRepositoryImpl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class ChannelRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: LuminaDatabase
    private lateinit var prefsDataStore: DataStore<Preferences>
    private lateinit var prefsRepo: UserPreferencesRepositoryImpl
    private lateinit var channelRepo: ChannelRepositoryImpl
    private var currentNowMs = 1_700_000_000_000L

    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, LuminaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefsDataStore = PreferenceDataStoreFactory.create(
            produceFile = { tempFolder.newFile("channel_repo_prefs.preferences_pb") }
        )
        prefsRepo = UserPreferencesRepositoryImpl(prefsDataStore, json)
        channelRepo = ChannelRepositoryImpl(
            database = database,
            channelDao = database.channelDao(),
            epgDao = database.epgDao(),
            userLibraryDao = database.userLibraryDao(),
            profileDao = database.profileDao(),
            streamHealthDao = database.streamHealthDao(),
            filterQueryBuilder = FilterQueryBuilderImpl(clock = { currentNowMs }),
            languageResolver = DefaultLanguageResolver(),
            countryNormalizer = CountryNormalizer(),
            categoryNormalizer = CategoryNormalizer(),
            qualityNormalizer = QualityNormalizer(),
            userPreferencesRepository = prefsRepo,
            clock = { currentNowMs }
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun manualLanguageOverride_survivesPlaylistResyncAndClearRestoresResolvedLanguages() = runTest {
        val rawV1 = listOf(
            RawChannel(
                externalId = "ch-1",
                name = "Star Sports 1",
                streamUrl = "https://cdn.example.in/ss1.m3u8",
                channelNumber = 101,
                category = "India - Cricket & Sports",
                countryHint = "IN",
                languageHint = "hin,eng"
            )
        )
        channelRepo.replaceSyncedChannels("prof-1", rawV1, syncedAtEpochMs = 1_000L)

        val key = "prof-1:ext:ch-1"
        channelRepo.setManualLanguageOverride(key, setOf(LanguageCode.TAMIL))

        val overridden = channelRepo.getChannel(key)!!
        assertEquals(listOf(LanguageCode.TAMIL), overridden.languages)
        assertEquals(LanguageResolutionSource.USER_OVERRIDE, overridden.languageSource)
        assertTrue(overridden.hasManualLanguageOverride)

        // Upstream re-sync changes languageHint to "mar"; manual override must remain intact
        val rawV2 = listOf(
            rawV1.first().copy(languageHint = "mar")
        )
        channelRepo.replaceSyncedChannels("prof-1", rawV2, syncedAtEpochMs = 2_000L)

        val afterResync = channelRepo.getChannel(key)!!
        assertEquals(listOf(LanguageCode.TAMIL), afterResync.languages)
        assertEquals(LanguageResolutionSource.USER_OVERRIDE, afterResync.languageSource)
        assertTrue(afterResync.hasManualLanguageOverride)

        // Clearing override restores automatic stage resolution
        val rawHindiName = listOf(
            RawChannel(
                externalId = "ch-1",
                name = "Star Sports 1 Hindi",
                streamUrl = "https://cdn.example.in/ss1.m3u8",
                channelNumber = 101,
                category = "India - Cricket & Sports",
                countryHint = "IN"
            )
        )
        channelRepo.replaceSyncedChannels("prof-1", rawHindiName, syncedAtEpochMs = 3_000L)
        assertEquals(listOf(LanguageCode.TAMIL), channelRepo.getChannel(key)!!.languages)

        channelRepo.clearManualLanguageOverride(key)
        val restored = channelRepo.getChannel(key)!!
        assertEquals(listOf(LanguageCode.HINDI), restored.languages)
        assertEquals(LanguageResolutionSource.TITLE, restored.languageSource)
        assertFalse(restored.hasManualLanguageOverride)
    }

    @Test
    fun favoritesWatchHistoryPresetsAndCustomLists_persistAndSurviveResync() = runTest {
        val raw = listOf(
            RawChannel(
                externalId = "1",
                name = "Aaj Tak",
                streamUrl = "https://cdn.example.in/aajtak.m3u8",
                channelNumber = 1,
                category = "India News"
            ),
            RawChannel(
                externalId = "2",
                name = "Sun TV",
                streamUrl = "https://cdn.example.in/suntv.m3u8",
                channelNumber = 2,
                category = "Tamil Entertainment"
            )
        )
        channelRepo.replaceSyncedChannels("prof-1", raw, syncedAtEpochMs = 100L)

        val k1 = "prof-1:ext:1"
        val k2 = "prof-1:ext:2"

        assertTrue(channelRepo.toggleFavorite(k1))
        assertTrue(channelRepo.toggleFavorite(k2))
        channelRepo.reorderFavorites(listOf(k2, k1))
        assertEquals(listOf(k2, k1), channelRepo.observeFavorites().first().map { it.stableKey })

        channelRepo.recordWatch(k1, durationDeltaMs = 5_000L, watchedAtEpochMs = 500L)
        channelRepo.recordWatch(k2, durationDeltaMs = 8_000L, watchedAtEpochMs = 900L)
        channelRepo.recordWatch(k1, durationDeltaMs = 2_000L, watchedAtEpochMs = 600L)

        val listId = channelRepo.createCustomList("Weekend Sports")
        channelRepo.addChannelToList(listId, k1)
        channelRepo.addChannelToList(listId, k2)
        channelRepo.reorderCustomList(listId, listOf(k2, k1))
        assertEquals(listOf(k2, k1), channelRepo.observeCustomListChannels(listId).first().map { it.stableKey })

        val presetId = channelRepo.saveFilterPreset(
            name = "Tamil HD",
            filterState = ChannelFilterState(selectedLanguages = setOf(LanguageCode.TAMIL)),
            isPinned = true
        )
        channelRepo.renameFilterPreset(presetId, "Tamil Favorites")
        channelRepo.togglePresetPinned(presetId, false)

        // Re-sync channels and verify favorites, order, watch history, custom lists, and presets survive
        channelRepo.replaceSyncedChannels("prof-1", raw, syncedAtEpochMs = 200L)

        assertEquals(listOf(k2, k1), channelRepo.observeFavorites().first().map { it.stableKey })
        val mostWatched = channelRepo.observeFilteredChannels(
            ChannelFilterState(sortOrder = ChannelSortOrder.MOST_WATCHED)
        ).first()
        assertEquals(k1, mostWatched.first().stableKey)
        assertEquals(2, mostWatched.first().watchCount)

        val recent = channelRepo.observeRecentlyWatched(10).first()
        assertEquals(listOf(k2, k1), recent.map { it.stableKey })

        assertEquals(listOf(k2, k1), channelRepo.observeCustomListChannels(listId).first().map { it.stableKey })
        val presets = channelRepo.observeSavedPresets().first()
        assertEquals(1, presets.size)
        assertEquals("Tamil Favorites", presets.first().name)
        assertFalse(presets.first().isPinned)

        channelRepo.removeChannelFromList(listId, k1)
        assertEquals(listOf(k2), channelRepo.observeCustomListChannels(listId).first().map { it.stableKey })
        channelRepo.deleteCustomList(listId)
        assertTrue(channelRepo.observeCustomLists().first().isEmpty())

        channelRepo.deleteFilterPreset(presetId)
        assertTrue(channelRepo.observeSavedPresets().first().isEmpty())
    }

    @Test
    fun observeFilteredChannels_reEmitsWhenPreferredLanguagesOrChannelsChange() = runTest {
        val raw = listOf(
            RawChannel(
                externalId = "ta",
                name = "Sun TV",
                streamUrl = "https://cdn.example.in/suntv.m3u8",
                channelNumber = 1,
                countryHint = "IN",
                languageHint = "ta"
            ),
            RawChannel(
                externalId = "hi",
                name = "Aaj Tak",
                streamUrl = "https://cdn.example.in/aajtak.m3u8",
                channelNumber = 2,
                countryHint = "IN",
                languageHint = "hi"
            )
        )
        channelRepo.replaceSyncedChannels("prof-1", raw, syncedAtEpochMs = 100L)

        channelRepo.observeFilteredChannels(ChannelFilterState(sortOrder = ChannelSortOrder.INDIA_FIRST)).test {
            // Default preferred languages include HINDI, so Hindi channel ranks first
            val firstEmission = awaitItem()
            assertNotNull(firstEmission)
            assertEquals(listOf("prof-1:ext:hi", "prof-1:ext:ta"), firstEmission.map { it.stableKey })

            // Changing preferred languages to TAMIL promotes Tamil channel first automatically
            prefsRepo.setPreferredLanguages(setOf(LanguageCode.TAMIL))
            val updatedEmission = awaitItem()
            assertEquals(listOf("prof-1:ext:ta", "prof-1:ext:hi"), updatedEmission.map { it.stableKey })

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun observeCountryAndCategoryFacets_withOnlyPreferredMode_matchesFilteredChannelsAndUpdatesOnPreferenceChange() = runTest {
        val raw = listOf(
            RawChannel(
                externalId = "hi",
                name = "Star Plus",
                streamUrl = "https://cdn.example.in/starplus.m3u8",
                channelNumber = 1,
                category = "Entertainment",
                countryHint = "IN",
                languageHint = "hi"
            ),
            RawChannel(
                externalId = "ta",
                name = "Sun News",
                streamUrl = "https://cdn.example.in/sunnews.m3u8",
                channelNumber = 2,
                category = "News",
                countryHint = "IN",
                languageHint = "ta"
            ),
            RawChannel(
                externalId = "en",
                name = "NatGeo US",
                streamUrl = "https://cdn.example.us/natgeo.m3u8",
                channelNumber = 3,
                category = "Documentary",
                countryHint = "US",
                languageHint = "en"
            )
        )
        channelRepo.replaceSyncedChannels("prof-1", raw, syncedAtEpochMs = 100L)
        prefsRepo.setPreferredLanguages(setOf(LanguageCode.HINDI, LanguageCode.ENGLISH))

        val filter = ChannelFilterState(languageMatchMode = LanguageMatchMode.ONLY_PREFERRED)

        val filtered = channelRepo.observeFilteredChannels(filter).first()
        assertEquals(listOf("prof-1:ext:hi", "prof-1:ext:en"), filtered.map { it.stableKey })

        channelRepo.observeCountryFacets(filter).test {
            val initialCountries = awaitItem()
            assertEquals(listOf("IN" to 1, "US" to 1), initialCountries.map { it.countryCode to it.count })

            prefsRepo.setPreferredLanguages(setOf(LanguageCode.TAMIL))
            val tamilCountries = awaitItem()
            assertEquals(listOf("IN" to 1), tamilCountries.map { it.countryCode to it.count })

            prefsRepo.setPreferredLanguages(emptySet())
            val emptyCountries = awaitItem()
            assertTrue(emptyCountries.isEmpty())

            cancelAndIgnoreRemainingEvents()
        }

        prefsRepo.setPreferredLanguages(setOf(LanguageCode.HINDI, LanguageCode.ENGLISH))
        channelRepo.observeCategoryFacets(filter).test {
            val initialCategories = awaitItem()
            assertEquals(
                listOf("Documentary" to 1, "Entertainment" to 1),
                initialCategories.map { it.category to it.count }
            )

            prefsRepo.setPreferredLanguages(setOf(LanguageCode.TAMIL))
            val tamilCategories = awaitItem()
            assertEquals(listOf("News" to 1), tamilCategories.map { it.category to it.count })

            prefsRepo.setPreferredLanguages(emptySet())
            val emptyCategories = awaitItem()
            assertTrue(emptyCategories.isEmpty())

            cancelAndIgnoreRemainingEvents()
        }
    }
}
