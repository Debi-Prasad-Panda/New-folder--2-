package com.luminatv.app.data.sync

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.luminatv.app.core.database.LuminaDatabase
import com.luminatv.app.core.database.query.FilterQueryBuilderImpl
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.ProfileSecret
import com.luminatv.app.core.model.RawChannel
import com.luminatv.app.core.model.SourceMode
import com.luminatv.app.core.model.SyncInterval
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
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
class SyncRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var database: LuminaDatabase
    private lateinit var workManager: WorkManager
    private lateinit var syncScope: CoroutineScope
    private lateinit var profileRepo: ProfileRepositoryImpl
    private lateinit var channelRepo: ChannelRepositoryImpl
    private lateinit var syncRepo: SyncRepositoryImpl

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()

        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().build()
        )
        workManager = WorkManager.getInstance(context)

        database = Room.inMemoryDatabaseBuilder(context, LuminaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
            produceFile = { tempFolder.newFile("sync_repo_prefs.preferences_pb") }
        )
        val json = NetworkModule.provideJson()
        val okHttpClient = NetworkModule.provideOkHttpClient()
        val prefsRepo = UserPreferencesRepositoryImpl(dataStore, json)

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
            userPreferencesRepository = prefsRepo
        )
        val epgRepo = EpgRepositoryImpl(database, database.epgDao(), database.profileDao())
        channelRepo = ChannelRepositoryImpl(
            database = database,
            channelDao = database.channelDao(),
            epgDao = database.epgDao(),
            userLibraryDao = database.userLibraryDao(),
            profileDao = database.profileDao(),
            streamHealthDao = database.streamHealthDao(),
            filterQueryBuilder = FilterQueryBuilderImpl(),
            languageResolver = languageResolver,
            countryNormalizer = countryNormalizer,
            categoryNormalizer = categoryNormalizer,
            qualityNormalizer = qualityNormalizer,
            userPreferencesRepository = prefsRepo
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

        val coordinator = PlaylistSyncCoordinator(
            profileRepository = profileRepo,
            credentialVault = vault,
            adapterFactory = adapterFactory,
            channelRepository = channelRepo,
            epgRepository = epgRepo,
            userPreferencesRepository = prefsRepo,
            languageResolver = languageResolver,
            countryNormalizer = countryNormalizer,
            categoryNormalizer = categoryNormalizer,
            qualityNormalizer = qualityNormalizer
        )
        val healthChecker = StreamHealthChecker(okHttpClient, channelRepo, prefsRepo)
        syncScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        syncRepo = SyncRepositoryImpl(
            workManager = workManager,
            adapterFactory = adapterFactory,
            syncCoordinator = coordinator,
            streamHealthChecker = healthChecker,
            scope = syncScope
        )
    }

    @After
    fun tearDown() {
        syncScope.cancel()
        database.close()
        server.shutdown()
    }

    @Test
    fun testConnectionSyncNowAndWorkScheduling_workEndToEnd() = runTest {
        val m3uBody = """
            #EXTM3U url-tvg="${server.url("/guide.xml")}"
            #EXTINF:-1 tvg-id="dd1.in" tvg-country="IN" tvg-language="Hindi" group-title="India News",DD News
            https://cdn.example.in/ddnews.m3u8
        """.trimIndent()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/playlist.m3u" -> MockResponse().setResponseCode(200).setBody(m3uBody)
                    "/guide.xml" -> MockResponse().setResponseCode(200).setBody("<tv></tv>")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val profile = IptvProfile(
            id = "p-m3u",
            name = "M3U Feed",
            sourceMode = SourceMode.M3U_XMLTV,
            baseUrl = server.url("/playlist.m3u").toString()
        )
        profileRepo.saveProfile(profile, ProfileSecret(), setActive = true)

        val preview = syncRepo.testConnection(profile, ProfileSecret()).getOrThrow()
        assertTrue(preview.isSuccess)
        assertEquals(1, preview.totalChannels)
        assertEquals(1, preview.indiaChannelCount)

        val syncResult = syncRepo.syncNow("p-m3u")
        assertTrue(syncResult is SyncResult.Success)
        assertEquals(1, (syncResult as SyncResult.Success).channelCount)
        assertEquals(SyncStateStatus.SUCCEEDED, syncRepo.syncStatus.value.status)
        assertEquals(server.url("/guide.xml").toString(), profileRepo.getProfile("p-m3u")?.epgUrl)

        syncRepo.enqueueImmediateSync("p-m3u")
        val immediateInfos = workManager.getWorkInfosForUniqueWork(PlaylistSyncWorker.WORK_NAME_IMMEDIATE).get()
        assertEquals(1, immediateInfos.size)

        syncRepo.schedulePeriodicSync(SyncInterval.HOURS_12, "p-m3u")
        val periodicInfos = workManager.getWorkInfosForUniqueWork(PlaylistSyncWorker.WORK_NAME_PERIODIC).get()
        assertEquals(1, periodicInfos.size)
        assertEquals(WorkInfo.State.ENQUEUED, periodicInfos.first().state)

        syncRepo.cancelPeriodicSync()
        val cancelledInfos = workManager.getWorkInfosForUniqueWork(PlaylistSyncWorker.WORK_NAME_PERIODIC).get()
        assertEquals(WorkInfo.State.CANCELLED, cancelledInfos.first().state)
        assertEquals(1, channelRepo.observeTotalChannelCount().first())
    }

    @Test
    fun startBulkHealthCheck_rapidRestartsSerializeAndKeepIsRunningConsistent() = runTest {
        val firstRunStarted = CompletableDeferred<Unit>()
        val releaseRuns = CompletableDeferred<Unit>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path == "/stream") {
                    firstRunStarted.complete(Unit)
                    while (!releaseRuns.isCompleted) {
                        Thread.sleep(10)
                    }
                    return MockResponse().setResponseCode(200)
                }
                return MockResponse().setResponseCode(404)
            }
        }

        channelRepo.replaceSyncedChannels(
            "prof-rapid",
            listOf(RawChannel(externalId = "c1", name = "Live 1", streamUrl = server.url("/stream").toString())),
            syncedAtEpochMs = 500L
        )

        syncRepo.startBulkHealthCheck("prof-rapid")
        firstRunStarted.await()
        assertTrue(syncRepo.healthCheckProgress.value.isRunning)

        syncRepo.startBulkHealthCheck("prof-rapid")
        syncRepo.startBulkHealthCheck("prof-rapid")

        releaseRuns.complete(Unit)
        withContext(Dispatchers.Default.limitedParallelism(1)) {
            withTimeout(5_000L) {
                syncRepo.healthCheckProgress.first { !it.isRunning && it.lastCompletedEpochMs != null }
            }
        }

        val finalProgress = syncRepo.healthCheckProgress.value
        assertEquals(1, finalProgress.totalCount)
        assertEquals(1, finalProgress.checkedCount)
        assertEquals(1, finalProgress.onlineCount)
    }
}
