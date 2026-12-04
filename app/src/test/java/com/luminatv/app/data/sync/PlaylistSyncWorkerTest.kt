package com.luminatv.app.data.sync

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.luminatv.app.core.database.LuminaDatabase
import com.luminatv.app.core.database.query.FilterQueryBuilderImpl
import com.luminatv.app.core.model.AuthPlacement
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageResolutionSource
import com.luminatv.app.core.model.ProfileSecret
import com.luminatv.app.core.model.SourceMode
import com.luminatv.app.core.network.M3uStreamingParser
import com.luminatv.app.core.network.NetworkModule
import com.luminatv.app.core.network.RestJsonParser
import com.luminatv.app.core.network.XmltvParser
import com.luminatv.app.core.security.CredentialVault
import com.luminatv.app.data.adapter.IptvAdapterFactory
import com.luminatv.app.data.adapter.M3uAdapter
import com.luminatv.app.data.adapter.PreviewDiagnosticsHelper
import com.luminatv.app.data.adapter.RestJsonAdapter
import com.luminatv.app.data.adapter.XtreamAdapter
import com.luminatv.app.data.classifier.CategoryNormalizer
import com.luminatv.app.data.classifier.CountryNormalizer
import com.luminatv.app.data.classifier.DefaultLanguageResolver
import com.luminatv.app.data.classifier.QualityNormalizer
import com.luminatv.app.data.preferences.UserPreferencesRepositoryImpl
import com.luminatv.app.data.repository.ChannelRepositoryImpl
import com.luminatv.app.data.repository.EpgRepositoryImpl
import com.luminatv.app.data.repository.ProfileRepositoryImpl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class PlaylistSyncWorkerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var server: MockWebServer
    private lateinit var database: LuminaDatabase
    private lateinit var prefsRepo: UserPreferencesRepositoryImpl
    private lateinit var profileRepo: ProfileRepositoryImpl
    private lateinit var channelRepo: ChannelRepositoryImpl
    private lateinit var epgRepo: EpgRepositoryImpl
    private lateinit var coordinator: PlaylistSyncCoordinator
    private var nowMs = 1_700_000_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        server = MockWebServer()
        server.start()

        database = Room.inMemoryDatabaseBuilder(context, LuminaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
            produceFile = { tempFolder.newFile("sync_worker_prefs.preferences_pb") }
        )
        val json = NetworkModule.provideJson()
        val okHttpClient = NetworkModule.provideOkHttpClient()
        prefsRepo = UserPreferencesRepositoryImpl(dataStore, json)

        val vault = object : CredentialVault {
            private val map = mutableMapOf<String, ProfileSecret>()
            override suspend fun saveSecret(profileId: String, secret: ProfileSecret) {
                map[profileId] = secret
            }
            override suspend fun getSecret(profileId: String): ProfileSecret? = map[profileId]
            override suspend fun deleteSecret(profileId: String) {
                map.remove(profileId)
            }
        }

        val languageResolver = DefaultLanguageResolver()
        val countryNormalizer = CountryNormalizer()
        val categoryNormalizer = CategoryNormalizer()
        val qualityNormalizer = QualityNormalizer()

        profileRepo = ProfileRepositoryImpl(
            database = database,
            profileDao = database.profileDao(),
            channelDao = database.channelDao(),
            epgDao = database.epgDao(),
            userLibraryDao = database.userLibraryDao(),
            streamHealthDao = database.streamHealthDao(),
            credentialVault = vault,
            userPreferencesRepository = prefsRepo,
            clock = { nowMs }
        )
        epgRepo = EpgRepositoryImpl(database, database.epgDao(), database.profileDao())
        channelRepo = ChannelRepositoryImpl(
            database = database,
            channelDao = database.channelDao(),
            epgDao = database.epgDao(),
            userLibraryDao = database.userLibraryDao(),
            profileDao = database.profileDao(),
            streamHealthDao = database.streamHealthDao(),
            filterQueryBuilder = FilterQueryBuilderImpl(clock = { nowMs }),
            languageResolver = languageResolver,
            countryNormalizer = countryNormalizer,
            categoryNormalizer = categoryNormalizer,
            qualityNormalizer = qualityNormalizer,
            userPreferencesRepository = prefsRepo,
            clock = { nowMs }
        )

        val restJsonParser = RestJsonParser(json)
        val m3uParser = M3uStreamingParser()
        val xmltvParser = XmltvParser()
        val diagnosticsHelper = PreviewDiagnosticsHelper()
        val adapterFactory = IptvAdapterFactory(
            restJsonAdapter = RestJsonAdapter(okHttpClient, restJsonParser, xmltvParser, diagnosticsHelper),
            m3uAdapter = M3uAdapter(okHttpClient, m3uParser, xmltvParser, restJsonParser, diagnosticsHelper),
            xtreamAdapter = XtreamAdapter(okHttpClient, json, xmltvParser, restJsonParser, diagnosticsHelper)
        )

        coordinator = PlaylistSyncCoordinator(
            profileRepository = profileRepo,
            credentialVault = vault,
            adapterFactory = adapterFactory,
            channelRepository = channelRepo,
            epgRepository = epgRepo,
            userPreferencesRepository = prefsRepo,
            languageResolver = languageResolver,
            countryNormalizer = countryNormalizer,
            categoryNormalizer = categoryNormalizer,
            qualityNormalizer = qualityNormalizer,
            clock = { nowMs }
        )
    }

    @After
    fun tearDown() {
        database.close()
        server.shutdown()
    }

    @Test
    fun workerSync_classifies4StagesAndPreservesOverridesFavoritesHistoryListsPresetsAcrossResync() = runTest {
        val channelsPayload = """
            [
              {
                "id": "ss1",
                "name": "Star Sports 1",
                "stream_url": "https://cdn.example.in/ss1.m3u8",
                "category": "India - Cricket & Sports",
                "country": "IN",
                "language": "hin,eng",
                "quality": "4K UHD HEVC 60fps",
                "epg_id": "ss1.in",
                "number": 101
              },
              {
                "id": "aaj",
                "name": "Aaj Tak",
                "stream_url": "https://cdn.example.in/aaj.m3u8",
                "category": "Misc",
                "epg_id": "aaj.in",
                "number": 102
              }
            ]
        """.trimIndent()
        val epgPayload = """
            <tv>
              <programme start="20231114220000 +0000" stop="20231114235000 +0000" channel="ss1.in">
                <title>Cricket Live</title>
              </programme>
            </tv>
        """.trimIndent()

        nowMs = 1_700_000_000_000L // ~ 2023-11-14T22:13:20Z

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when {
                    request.path?.startsWith("/channels") == true -> MockResponse().setResponseCode(200).setBody(channelsPayload)
                    request.path?.startsWith("/epg.xml") == true -> MockResponse().setResponseCode(200).setBody(epgPayload)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        profileRepo.saveProfile(
            IptvProfile(
                id = "prof-1",
                name = "Test India",
                sourceMode = SourceMode.REST_JSON,
                baseUrl = server.url("/channels").toString(),
                epgUrl = server.url("/epg.xml").toString(),
                authPlacement = AuthPlacement.HEADER_X_API_KEY
            ),
            ProfileSecret(apiKey = "secret-token"),
            setActive = true
        )

        val worker1 = buildWorker(profileId = "prof-1")
        val result1 = worker1.doWork()
        assertTrue(result1 is ListenableWorker.Result.Success)
        val out1 = (result1 as ListenableWorker.Result.Success).outputData
        assertEquals(2, out1.getInt(PlaylistSyncWorker.KEY_CHANNEL_COUNT, -1))
        assertEquals(1, out1.getInt(PlaylistSyncWorker.KEY_EPG_COUNT, -1))
        assertTrue(epgRepo.observeHasEpgData("prof-1").first())

        // Verify classification & user state setup
        val ss1Key = "prof-1:ext:ss1"
        val aajKey = "prof-1:ext:aaj"
        assertEquals(listOf(LanguageCode.HINDI), channelRepo.getChannel(aajKey)!!.languages)
        assertEquals(LanguageResolutionSource.NETWORK_HEURISTIC, channelRepo.getChannel(aajKey)!!.languageSource)

        channelRepo.setManualLanguageOverride(ss1Key, setOf(LanguageCode.TAMIL))
        channelRepo.toggleFavorite(ss1Key)
        channelRepo.recordWatch(ss1Key, 5_000L, nowMs)
        val listId = channelRepo.createCustomList("My Matches")
        channelRepo.addChannelToList(listId, ss1Key)
        channelRepo.saveFilterPreset("Tamil Sports", ChannelFilterState(selectedLanguages = setOf(LanguageCode.TAMIL)))

        // Re-sync! Manual override, favorite, watch history, custom list, and preset must survive
        val worker2 = buildWorker(profileId = "prof-1")
        assertTrue(worker2.doWork() is ListenableWorker.Result.Success)

        val ss1After = channelRepo.getChannel(ss1Key)!!
        assertEquals(listOf(LanguageCode.TAMIL), ss1After.languages)
        assertEquals(LanguageResolutionSource.USER_OVERRIDE, ss1After.languageSource)
        assertTrue(ss1After.isFavorite)
        assertEquals(1, ss1After.watchCount)
        assertEquals(listOf(ss1Key), channelRepo.observeCustomListChannels(listId).first().map { it.stableKey })
        assertEquals(1, channelRepo.observeSavedPresets().first().size)
    }

    @Test
    fun failureIsolation_transientRetriesNonTransientFailsWithoutWipingAndEmptyEpgClearsGuide() = runTest {
        val channelsPayload = """
            [
              {"id": "1", "name": "DD News", "stream_url": "https://cdn.example.in/dd.m3u8"}
            ]
        """.trimIndent()

        var playlistStatus = 200
        var epgStatus = 200
        var epgBody = "<tv></tv>"

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when {
                    request.path?.startsWith("/channels") == true ->
                        if (playlistStatus == 200) MockResponse().setResponseCode(200).setBody(channelsPayload)
                        else MockResponse().setResponseCode(playlistStatus)
                    request.path?.startsWith("/epg.xml") == true ->
                        if (epgStatus == 200) MockResponse().setResponseCode(200).setBody(epgBody)
                        else MockResponse().setResponseCode(epgStatus)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        profileRepo.saveProfile(
            IptvProfile(
                id = "prof-err",
                name = "Error Test",
                sourceMode = SourceMode.REST_JSON,
                baseUrl = server.url("/channels").toString(),
                epgUrl = server.url("/epg.xml").toString()
            ),
            ProfileSecret(apiKey = "super-secret-key"),
            setActive = true
        )

        // Initial sync with empty <tv></tv> succeeds and ensures EPG stays cleared (auto-hidden)
        assertTrue(buildWorker("prof-err").doWork() is ListenableWorker.Result.Success)
        assertEquals(1, channelRepo.observeTotalChannelCount().first())
        assertFalse(epgRepo.observeHasEpgData("prof-err").first())

        // EPG failure (500) during sync preserves synced channels
        epgStatus = 500
        assertTrue(buildWorker("prof-err").doWork() is ListenableWorker.Result.Success)
        assertEquals(1, channelRepo.observeTotalChannelCount().first())

        // Transient playlist 503 -> Result.retry() (when runAttemptCount < 3) AND preserves channels
        playlistStatus = 503
        val retryResult = buildWorker("prof-err", runAttemptCount = 0).doWork()
        assertEquals(ListenableWorker.Result.retry(), retryResult)
        assertEquals(1, channelRepo.observeTotalChannelCount().first())

        // Non-transient playlist 401 -> Result.failure() AND preserves channels
        playlistStatus = 401
        val failResult = buildWorker("prof-err", runAttemptCount = 0).doWork()
        assertTrue(failResult is ListenableWorker.Result.Failure)
        assertEquals(1, channelRepo.observeTotalChannelCount().first())
    }

    private fun buildWorker(profileId: String, runAttemptCount: Int = 0): PlaylistSyncWorker {
        return TestListenableWorkerBuilder<PlaylistSyncWorker>(context)
            .setInputData(workDataOf(PlaylistSyncWorker.KEY_PROFILE_ID to profileId))
            .setRunAttemptCount(runAttemptCount)
            .setWorkerFactory(object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters
                ): ListenableWorker {
                    return PlaylistSyncWorker(appContext, workerParameters, coordinator)
                }
            })
            .build()
    }
}
