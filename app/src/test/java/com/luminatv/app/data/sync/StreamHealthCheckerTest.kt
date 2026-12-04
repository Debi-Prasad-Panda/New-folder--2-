package com.luminatv.app.data.sync

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.luminatv.app.core.database.LuminaDatabase
import com.luminatv.app.core.database.query.FilterQueryBuilderImpl
import com.luminatv.app.core.model.RawChannel
import com.luminatv.app.core.model.StreamHealthStatus
import com.luminatv.app.core.network.NetworkModule
import com.luminatv.app.data.classifier.CategoryNormalizer
import com.luminatv.app.data.classifier.CountryNormalizer
import com.luminatv.app.data.classifier.DefaultLanguageResolver
import com.luminatv.app.data.classifier.QualityNormalizer
import com.luminatv.app.data.preferences.UserPreferencesRepositoryImpl
import com.luminatv.app.data.repository.ChannelRepositoryImpl
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
class StreamHealthCheckerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var database: LuminaDatabase
    private lateinit var prefsRepo: UserPreferencesRepositoryImpl
    private lateinit var channelRepo: ChannelRepositoryImpl
    private lateinit var healthChecker: StreamHealthChecker

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()

        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, LuminaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
            produceFile = { tempFolder.newFile("health_prefs.preferences_pb") }
        )
        val json = NetworkModule.provideJson()
        val okHttpClient = NetworkModule.provideOkHttpClient()
        prefsRepo = UserPreferencesRepositoryImpl(dataStore, json)
        channelRepo = ChannelRepositoryImpl(
            database = database,
            channelDao = database.channelDao(),
            epgDao = database.epgDao(),
            userLibraryDao = database.userLibraryDao(),
            profileDao = database.profileDao(),
            streamHealthDao = database.streamHealthDao(),
            filterQueryBuilder = FilterQueryBuilderImpl(),
            languageResolver = DefaultLanguageResolver(),
            countryNormalizer = CountryNormalizer(),
            categoryNormalizer = CategoryNormalizer(),
            qualityNormalizer = QualityNormalizer(),
            userPreferencesRepository = prefsRepo
        )
        healthChecker = StreamHealthChecker(
            okHttpClient = okHttpClient,
            channelRepository = channelRepo,
            userPreferencesRepository = prefsRepo
        )
    }

    @After
    fun tearDown() {
        database.close()
        server.shutdown()
    }

    @Test
    fun probeUrl_handlesHead200_405RangeFallback_headerPrecedence_andErrors() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/head-ok" -> {
                        if (request.method == "HEAD") MockResponse().setResponseCode(200)
                        else MockResponse().setResponseCode(400)
                    }
                    "/range-fallback" -> {
                        when (request.method) {
                            "HEAD" -> MockResponse().setResponseCode(405)
                            "GET" -> {
                                if (request.getHeader("Range") == "bytes=0-1023") {
                                    MockResponse().setResponseCode(206).setBody("ok")
                                } else {
                                    MockResponse().setResponseCode(400)
                                }
                            }
                            else -> MockResponse().setResponseCode(400)
                        }
                    }
                    "/gated" -> {
                        val ua = request.getHeader("User-Agent")
                        val ref = request.getHeader("Referer")
                        val token = request.getHeader("X-Custom-Token")
                        if (ua == "ChannelUA/1.0" && ref == "https://player.in/" && token == "tok-99") {
                            MockResponse().setResponseCode(200)
                        } else {
                            MockResponse().setResponseCode(403)
                        }
                    }
                    "/down" -> MockResponse().setResponseCode(503)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        assertEquals(
            StreamHealthStatus.VERIFIED_ONLINE,
            healthChecker.probeUrl(server.url("/head-ok").toString())
        )
        assertEquals(
            StreamHealthStatus.VERIFIED_ONLINE,
            healthChecker.probeUrl(server.url("/range-fallback").toString())
        )
        assertEquals(
            StreamHealthStatus.OFFLINE,
            healthChecker.probeUrl(server.url("/gated").toString())
        )
        assertEquals(
            StreamHealthStatus.VERIFIED_ONLINE,
            healthChecker.probeUrl(
                streamUrl = server.url("/gated").toString(),
                channelHeaders = mapOf(
                    "user-agent" to "ChannelUA/1.0",
                    "Referer" to "https://player.in/",
                    "X-Custom-Token" to "tok-99"
                ),
                globalUserAgent = "GlobalUA/9.9",
                globalHeaders = mapOf("Referer" to "https://wrong.in/")
            )
        )
        assertEquals(
            StreamHealthStatus.OFFLINE,
            healthChecker.probeUrl(server.url("/down").toString())
        )
    }

    @Test
    fun checkProfileChannels_boundsConcurrencyPersistsBatchResultsAndSupportsCancellation() = runTest {
        val activeCount = AtomicInteger(0)
        val peakActive = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val active = activeCount.incrementAndGet()
                peakActive.updateAndGet { prev -> maxOf(prev, active) }
                return try {
                    when {
                        request.path?.startsWith("/slow-") == true -> {
                            MockResponse().setResponseCode(200).setHeadersDelay(150, TimeUnit.MILLISECONDS)
                        }
                        request.path == "/fail" -> MockResponse().setResponseCode(404)
                        else -> MockResponse().setResponseCode(200)
                    }
                } finally {
                    activeCount.decrementAndGet()
                }
            }
        }

        val channels = (1..12).map { i ->
            RawChannel(
                externalId = "c$i",
                name = "Channel $i",
                streamUrl = if (i % 4 == 0) server.url("/fail").toString() else server.url("/ok-$i").toString()
            )
        }
        channelRepo.replaceSyncedChannels("prof-h", channels, syncedAtEpochMs = 100L)

        val progress = healthChecker.checkProfileChannels("prof-h", concurrency = 4)
        assertFalse(progress.isRunning)
        assertEquals(12, progress.checkedCount)
        assertEquals(12, progress.totalCount)
        assertEquals(9, progress.onlineCount)
        assertEquals(3, progress.offlineCount)
        assertTrue("Peak concurrency exceeded bound: ${peakActive.get()}", peakActive.get() <= 4)

        val persisted = database.streamHealthDao().observeHealthForProfile("prof-h").first()
        assertEquals(12, persisted.size)
        assertEquals(9, persisted.count { it.status == StreamHealthStatus.VERIFIED_ONLINE })
        assertEquals(3, persisted.count { it.status == StreamHealthStatus.OFFLINE })

        // Verify cancellation mid-run resets isRunning cleanly
        val slowChannels = (1..10).map { i ->
            RawChannel(
                externalId = "s$i",
                name = "Slow $i",
                streamUrl = server.url("/slow-$i").toString()
            )
        }
        channelRepo.replaceSyncedChannels("prof-slow", slowChannels, syncedAtEpochMs = 200L)

        val job = async {
            healthChecker.checkProfileChannels("prof-slow", concurrency = 2)
        }
        delay(80)
        job.cancel()
        try {
            job.await()
        } catch (_: CancellationException) {
            // expected
        }
        assertFalse(healthChecker.progress.value.isRunning)
    }

    @Test
    fun checkProfileChannels_overlappingRestartDoesNotPrematurelyClearIsRunning() = runTest {
        val firstRequestStarted = CompletableDeferred<Unit>()
        val secondRequestStarted = CompletableDeferred<Unit>()
        val releaseFirstRequest = CompletableDeferred<Unit>()
        val releaseSecondRequest = CompletableDeferred<Unit>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/slow-run1" -> {
                        firstRequestStarted.complete(Unit)
                        while (!releaseFirstRequest.isCompleted) {
                            Thread.sleep(10)
                        }
                        MockResponse().setResponseCode(200)
                    }
                    "/slow-run2" -> {
                        secondRequestStarted.complete(Unit)
                        while (!releaseSecondRequest.isCompleted) {
                            Thread.sleep(10)
                        }
                        MockResponse().setResponseCode(200)
                    }
                    else -> MockResponse().setResponseCode(200)
                }
            }
        }

        channelRepo.replaceSyncedChannels(
            "prof-race-1",
            listOf(RawChannel(externalId = "r1", name = "Race 1", streamUrl = server.url("/slow-run1").toString())),
            syncedAtEpochMs = 300L
        )
        channelRepo.replaceSyncedChannels(
            "prof-race-2",
            listOf(RawChannel(externalId = "r2", name = "Race 2", streamUrl = server.url("/slow-run2").toString())),
            syncedAtEpochMs = 300L
        )

        val job1 = launch(Dispatchers.IO) {
            healthChecker.checkProfileChannels("prof-race-1", concurrency = 1)
        }
        firstRequestStarted.await()
        assertTrue(healthChecker.progress.value.isRunning)

        val job2 = launch(Dispatchers.IO) {
            healthChecker.checkProfileChannels("prof-race-2", concurrency = 1)
        }
        secondRequestStarted.await()
        assertTrue(healthChecker.progress.value.isRunning)

        job1.cancel()
        releaseFirstRequest.complete(Unit)
        job1.join()
        // Cancelled run 1 must NOT clear isRunning while run 2 is still active
        assertTrue(healthChecker.progress.value.isRunning)

        releaseSecondRequest.complete(Unit)
        job2.join()
        assertFalse(healthChecker.progress.value.isRunning)
        assertEquals(1, healthChecker.progress.value.checkedCount)
        assertEquals(1, healthChecker.progress.value.onlineCount)
    }
}
