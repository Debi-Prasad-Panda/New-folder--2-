package com.luminatv.app.data.adapter

import android.app.Application
import com.luminatv.app.core.model.AuthPlacement
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.ProfileSecret
import com.luminatv.app.core.model.SourceMode
import com.luminatv.app.core.network.IptvHttpException
import com.luminatv.app.core.network.M3uStreamingParser
import com.luminatv.app.core.network.NetworkModule
import com.luminatv.app.core.network.RestJsonParser
import com.luminatv.app.core.network.XmltvParser
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class M3uAdapterTest {

    private lateinit var server: MockWebServer
    private lateinit var epgServer: MockWebServer
    private lateinit var adapter: M3uAdapter

    @Before
    fun setUp() {
        server = MockWebServer()
        epgServer = MockWebServer()
        server.start()
        epgServer.start()

        val json = NetworkModule.provideJson()
        val client = NetworkModule.provideOkHttpClient()
        adapter = M3uAdapter(
            okHttpClient = client,
            m3uStreamingParser = M3uStreamingParser(),
            xmltvParser = XmltvParser(),
            restJsonParser = RestJsonParser(json),
            previewDiagnosticsHelper = PreviewDiagnosticsHelper()
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
        epgServer.shutdown()
    }

    @Test
    fun fetchPlaylist_streamsM3u8AndResolvesRelativeUrlTvg() = runTest {
        val m3u = """
            #EXTM3U url-tvg="/epg/india-guide.xml.gz"
            #EXTINF:-1 tvg-id="dd.news" tvg-country="IN" tvg-language="hi" group-title="News",DD News
            #EXTVLCOPT:http-user-agent=Lumina/1.0
            https://cdn.example.in/ddnews.m3u8
            #EXTINF:-1 tvg-id="etv.telugu" tvg-language="te" group-title="Telugu",ETV Telugu
            https://cdn.example.in/etv.m3u8
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(m3u))

        val profile = IptvProfile(
            id = "m3u-1",
            name = "India M3U",
            sourceMode = SourceMode.M3U_XMLTV,
            baseUrl = server.url("/playlists/india.m3u8").toString(),
            authPlacement = AuthPlacement.BEARER_TOKEN
        )
        val result = adapter.fetchPlaylist(profile, ProfileSecret(apiKey = "m3u-token")).getOrThrow()

        assertEquals(2, result.channels.size)
        assertEquals("Lumina/1.0", result.channels[0].httpHeaders["User-Agent"])
        assertEquals(server.url("/epg/india-guide.xml.gz").toString(), result.discoveredEpgUrl)

        val req = server.takeRequest()
        assertEquals("Bearer m3u-token", req.getHeader("Authorization"))
    }

    @Test
    fun fetchPlaylist_supportsInlineExtM3uPayload() = runTest {
        val inline = """
            #EXTM3U
            #EXTINF:-1 tvg-language="ta" group-title="Tamil",Kalaignar TV
            https://cdn.example.in/kalaignar.m3u8
        """.trimIndent()

        val profile = IptvProfile(
            id = "m3u-inline",
            name = "Inline",
            sourceMode = SourceMode.M3U_XMLTV,
            baseUrl = inline
        )
        val res = adapter.fetchPlaylist(profile, ProfileSecret()).getOrThrow()
        assertEquals(1, res.channels.size)
        assertEquals("Kalaignar TV", res.channels[0].name)
    }

    @Test
    fun testConnection_computesPreviewDiagnostics() = runTest {
        val m3u = """
            #EXTM3U url-tvg="/guide.xml"
            #EXTINF:-1 tvg-id="star.hi" tvg-country="IN" tvg-language="hi",Star Plus
            https://cdn.example.in/star.m3u8
            #EXTINF:-1 tvg-id="asianet.ml" tvg-language="ml",Asianet
            https://cdn.example.in/asianet.m3u8
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(m3u))

        val profile = IptvProfile(
            id = "m3u-prev",
            name = "Preview",
            sourceMode = SourceMode.M3U_XMLTV,
            baseUrl = server.url("/list.m3u").toString()
        )
        val preview = adapter.testConnection(profile, ProfileSecret()).getOrThrow()
        assertTrue(preview.isSuccess)
        assertEquals(2, preview.totalChannels)
        assertEquals(2, preview.indiaChannelCount)
        assertTrue(preview.hasEpg)
        assertEquals(listOf(LanguageCode.HINDI, LanguageCode.MALAYALAM), preview.detectedLanguages)
    }

    @Test
    fun fetchEpg_handlesGzippedXmltv_andCrossHostAuthGuard() = runTest {
        val xml = """
            <tv>
              <programme start="20261201183000 +0530" stop="20261201190000 +0530" channel="dd.news">
                <title>Samachar</title>
              </programme>
            </tv>
        """.trimIndent()
        val gzipped = ByteArrayOutputStream().use { baos ->
            GZIPOutputStream(baos).use { it.write(xml.toByteArray(Charsets.UTF_8)) }
            baos.toByteArray()
        }
        epgServer.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(gzipped)))

        val profile = IptvProfile(
            id = "m3u-epg",
            name = "EPG",
            sourceMode = SourceMode.M3U_XMLTV,
            baseUrl = server.url("/playlist.m3u").toString(),
            epgUrl = epgServer.url("/guide.xml.gz").toString(),
            authPlacement = AuthPlacement.HEADER_X_API_KEY
        )
        val programs = adapter.fetchEpg(profile, ProfileSecret(apiKey = "private-m3u-key")).getOrThrow()
        assertEquals(1, programs.size)
        assertEquals("Samachar", programs[0].title)
        assertNull(epgServer.takeRequest().getHeader("X-API-Key"))
    }

    @Test
    fun fetchPlaylist_handlesHttp500Cleanly() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("Internal error"))
        val profile = IptvProfile(
            id = "m3u-500",
            name = "Fail",
            sourceMode = SourceMode.M3U_XMLTV,
            baseUrl = server.url("/broken.m3u").toString()
        )
        val res = adapter.fetchPlaylist(profile, ProfileSecret())
        assertTrue(res.isFailure)
        val ex = res.exceptionOrNull() as IptvHttpException
        assertEquals(500, ex.statusCode)
    }
}
