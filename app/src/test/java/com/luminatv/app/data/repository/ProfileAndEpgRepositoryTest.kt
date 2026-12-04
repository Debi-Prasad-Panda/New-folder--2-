package com.luminatv.app.data.repository

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.luminatv.app.core.database.LuminaDatabase
import com.luminatv.app.core.database.query.FilterQueryBuilderImpl
import com.luminatv.app.core.model.AuthPlacement
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.ProfileSecret
import com.luminatv.app.core.model.RawChannel
import com.luminatv.app.core.model.RawEpgProgram
import com.luminatv.app.core.model.SourceMode
import com.luminatv.app.core.security.CredentialVault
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
class ProfileAndEpgRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: LuminaDatabase
    private lateinit var prefsRepo: UserPreferencesRepositoryImpl
    private lateinit var fakeVault: InMemoryCredentialVault
    private lateinit var profileRepo: ProfileRepositoryImpl
    private lateinit var epgRepo: EpgRepositoryImpl
    private lateinit var channelRepo: ChannelRepositoryImpl

    private var nowMs = 1_700_000_000_000L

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
        val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
            produceFile = { tempFolder.newFile("profile_epg_prefs.preferences_pb") }
        )
        prefsRepo = UserPreferencesRepositoryImpl(dataStore, json)
        fakeVault = InMemoryCredentialVault()
        profileRepo = ProfileRepositoryImpl(
            database = database,
            profileDao = database.profileDao(),
            channelDao = database.channelDao(),
            epgDao = database.epgDao(),
            userLibraryDao = database.userLibraryDao(),
            streamHealthDao = database.streamHealthDao(),
            credentialVault = fakeVault,
            userPreferencesRepository = prefsRepo,
            clock = { nowMs }
        )
        epgRepo = EpgRepositoryImpl(
            database = database,
            epgDao = database.epgDao(),
            profileDao = database.profileDao()
        )
        channelRepo = ChannelRepositoryImpl(
            database = database,
            channelDao = database.channelDao(),
            epgDao = database.epgDao(),
            userLibraryDao = database.userLibraryDao(),
            profileDao = database.profileDao(),
            streamHealthDao = database.streamHealthDao(),
            filterQueryBuilder = FilterQueryBuilderImpl(clock = { nowMs }),
            languageResolver = DefaultLanguageResolver(),
            countryNormalizer = CountryNormalizer(),
            categoryNormalizer = CategoryNormalizer(),
            qualityNormalizer = QualityNormalizer(),
            userPreferencesRepository = prefsRepo,
            clock = { nowMs }
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun profileRepository_savesVaultSecretTogglesActiveAndDeletesProfileCascade() = runTest {
        val p1 = IptvProfile(
            id = "p1",
            name = "Primary REST",
            sourceMode = SourceMode.REST_JSON,
            baseUrl = "https://api.example.in/channels",
            authPlacement = AuthPlacement.HEADER_X_API_KEY
        )
        val p2 = IptvProfile(
            id = "p2",
            name = "Backup M3U",
            sourceMode = SourceMode.M3U_XMLTV,
            baseUrl = "https://cdn.example.in/playlist.m3u",
            createdAtEpochMs = 200L
        )

        profileRepo.saveProfile(p1, ProfileSecret(apiKey = "secret-1"), setActive = true)
        profileRepo.saveProfile(p2, ProfileSecret(apiKey = "secret-2"), setActive = false)

        assertEquals("p1", profileRepo.getActiveProfile()?.id)
        assertEquals("secret-1", profileRepo.getProfileWithSecret("p1")?.second?.apiKey)
        assertEquals("p1", prefsRepo.preferences.first().activeProfileId)

        profileRepo.setActiveProfile("p2")
        assertEquals("p2", profileRepo.getActiveProfile()?.id)
        assertEquals("p2", prefsRepo.preferences.first().activeProfileId)

        // Seed channels, favorites, EPG for p2 then delete p2 -> must wipe secret + rows and promote p1
        channelRepo.replaceSyncedChannels(
            "p2",
            listOf(RawChannel(externalId = "c1", name = "DD News", streamUrl = "https://x/dd.m3u8")),
            syncedAtEpochMs = nowMs
        )
        channelRepo.toggleFavorite("p2:ext:c1")
        epgRepo.replaceEpgPrograms(
            "p2",
            listOf(RawEpgProgram("dd.in", "News", startTimeEpochMs = nowMs - 1000L, endTimeEpochMs = nowMs + 1000L)),
            retainFromEpochMs = nowMs - 10_000L
        )

        profileRepo.deleteProfile("p2")
        assertNull(profileRepo.getProfile("p2"))
        assertNull(fakeVault.getSecret("p2"))
        assertFalse(epgRepo.observeHasEpgData("p2").first())
        assertTrue(database.channelDao().getChannelsForProfile("p2").isEmpty())
        assertEquals("p1", profileRepo.getActiveProfile()?.id)
        assertEquals("p1", prefsRepo.preferences.first().activeProfileId)
    }

    @Test
    fun deleteProfile_escapesLikeWildcardsSoUnderscoreDoesNotDeleteSiblingCustomListItems() = runTest {
        val profUnderscore = IptvProfile(
            id = "prof_1",
            name = "Underscore Profile",
            sourceMode = SourceMode.REST_JSON,
            baseUrl = "https://api.example.in/1"
        )
        val profSibling = IptvProfile(
            id = "profX1",
            name = "Sibling Profile",
            sourceMode = SourceMode.REST_JSON,
            baseUrl = "https://api.example.in/2"
        )
        profileRepo.saveProfile(profUnderscore, ProfileSecret(), setActive = true)
        profileRepo.saveProfile(profSibling, ProfileSecret(), setActive = false)

        channelRepo.replaceSyncedChannels(
            "prof_1",
            listOf(RawChannel(externalId = "c1", name = "DD 1", streamUrl = "https://x/1.m3u8")),
            syncedAtEpochMs = nowMs
        )
        channelRepo.replaceSyncedChannels(
            "profX1",
            listOf(RawChannel(externalId = "c2", name = "DD 2", streamUrl = "https://x/2.m3u8")),
            syncedAtEpochMs = nowMs
        )

        val listId = channelRepo.createCustomList("My Mix")
        channelRepo.addChannelToList(listId, "prof_1:ext:c1")
        channelRepo.addChannelToList(listId, "profX1:ext:c2")

        profileRepo.deleteProfile("prof_1")

        val remainingKeys = database.userLibraryDao().observeCustomListKeys(listId).first()
        assertEquals(listOf("profX1:ext:c2"), remainingKeys)
    }

    @Test
    fun epgRepository_handlesHasEpgAutoHideWindowQueriesAndChunkedOver500ChannelIds() = runTest {
        val profile = IptvProfile(
            id = "p1",
            name = "Guide Test",
            sourceMode = SourceMode.REST_JSON,
            baseUrl = "https://api.example.in/channels"
        )
        profileRepo.saveProfile(profile, ProfileSecret(), setActive = true)
        assertFalse(epgRepo.observeHasEpgData().first())

        val programs = (1..620).map { idx ->
            RawEpgProgram(
                epgChannelId = "ch-$idx.in",
                title = "Live Show $idx",
                startTimeEpochMs = nowMs - 60_000L,
                endTimeEpochMs = nowMs + 600_000L
            )
        } + RawEpgProgram(
            epgChannelId = "ch-1.in",
            title = "Next Show 1",
            startTimeEpochMs = nowMs + 600_000L,
            endTimeEpochMs = nowMs + 1_200_000L
        )

        val inserted = epgRepo.replaceEpgPrograms("p1", programs, retainFromEpochMs = nowMs - 3_600_000L)
        assertEquals(621, inserted)
        assertTrue(epgRepo.observeHasEpgData().first())

        val allIds = (1..620).map { "ch-$it.in" }
        val window = epgRepo.observeEpgWindow(
            profileId = "p1",
            epgChannelIds = allIds,
            windowStartEpochMs = nowMs - 120_000L,
            windowEndEpochMs = nowMs + 1_500_000L
        ).first()
        assertEquals(620, window.size)

        val currentNext = epgRepo.getCurrentAndNextPrograms("p1", allIds, nowEpochMs = nowMs)
        assertEquals("Live Show 1", currentNext["ch-1.in"]?.first?.title)
        assertEquals("Next Show 1", currentNext["ch-1.in"]?.second?.title)
        assertNotNull(currentNext["ch-620.in"]?.first)

        epgRepo.clearProfileEpg("p1")
        assertFalse(epgRepo.observeHasEpgData().first())
    }

    private class InMemoryCredentialVault : CredentialVault {
        private val store = mutableMapOf<String, ProfileSecret>()
        override suspend fun saveSecret(profileId: String, secret: ProfileSecret) {
            store[profileId] = secret
        }
        override suspend fun getSecret(profileId: String): ProfileSecret? = store[profileId]
        override suspend fun deleteSecret(profileId: String) {
            store.remove(profileId)
        }
    }
}
