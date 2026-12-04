package com.luminatv.app.data.adapter

import android.app.Application
import com.luminatv.app.core.model.AuthPlacement
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.JsonFieldMapping
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.ProfileSecret
import com.luminatv.app.core.model.SourceMode
import com.luminatv.app.core.network.IptvHttpException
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RestJsonAdapterTest {

    private lateinit var server: MockWebServer
    private lateinit var epgServer: MockWebServer
    private lateinit var adapter: RestJsonAdapter

    @Before
    fun setUp() {
        server = MockWebServer()
        epgServer = MockWebServer()
        server.start()
        epgServer.start()

        val json = NetworkModule.provideJson()
        val client = NetworkModule.provideOkHttpClient()
        adapter = RestJsonAdapter(
            okHttpClient = client,
            restJsonParser = RestJsonParser(json),
            xmltvParser = XmltvParser(),
            previewDiagnosticsHelper = PreviewDiagnosticsHelper()
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
        epgServer.shutdown()
    }

    @Test
    fun fetchPlaylist_appliesHeaderXApiKey_bearerToken_queryParam_andCustomHeaders() = runTest {
        val payload = """
            [
              {"id": "1", "name": "DD National", "stream_url": "https://cdn.in/dd.m3u8"}
            ]
        """.trimIndent()
        repeat(3) {
            server.enqueue(MockResponse().setResponseCode(200).setBody(payload))
        }

        // 1. HEADER_X_API_KEY + custom headers
        val pHeader = IptvProfile(
            id = "p1",
            name = "REST Header",
            sourceMode = SourceMode.REST_JSON,
            baseUrl = server.url("/api/channels").toString(),
            authPlacement = AuthPlacement.HEADER_X_API_KEY,
            customHeaderName = "X-Lumina-Key"
        )
        val sHeader = ProfileSecret(
            apiKey = "secret-key-1",
            customHeaders = mapOf("X-Region" to "IN", "User-Agent" to "LuminaTest/1.0")
        )
        assertTrue(adapter.fetchPlaylist(pHeader, sHeader).isSuccess)
        val req1 = server.takeRequest()
        assertEquals("secret-key-1", req1.getHeader("X-Lumina-Key"))
        assertEquals("IN", req1.getHeader("X-Region"))
        assertEquals("LuminaTest/1.0", req1.getHeader("User-Agent"))

        // 2. BEARER_TOKEN stripping duplicate "Bearer " prefix
        val pBearer = pHeader.copy(authPlacement = AuthPlacement.BEARER_TOKEN)
        assertTrue(adapter.fetchPlaylist(pBearer, ProfileSecret(apiKey = "Bearer tok-xyz")).isSuccess)
        val req2 = server.takeRequest()
        assertEquals("Bearer tok-xyz", req2.getHeader("Authorization"))

        // 3. QUERY_PARAM preserving existing query params
        val pQuery = pHeader.copy(
            baseUrl = server.url("/api/channels?format=json").toString(),
            authPlacement = AuthPlacement.QUERY_PARAM,
            queryParamName = "token"
        )
        assertTrue(adapter.fetchPlaylist(pQuery, ProfileSecret(apiKey = "q-secret-99")).isSuccess)
        val req3 = server.takeRequest()
        assertEquals("json", req3.requestUrl?.queryParameter("format"))
        assertEquals("q-secret-99", req3.requestUrl?.queryParameter("token"))
    }

    @Test
    fun fetchPlaylist_appliesCustomFieldMappingOnWrappedPayload() = runTest {
        val body = """
            {
              "epg_url": "/guide.xml",
              "result": {
                "rows": [
                  {
                    "cid": "sun1",
                    "title": "Sun TV HD",
                    "url": "https://cdn.in/sun.m3u8",
                    "lang": "ta",
                    "region": "IN",
                    "group": "Tamil"
                  }
                ]
              }
            }
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))

        val profile = IptvProfile(
            id = "p-custom",
            name = "Custom",
            sourceMode = SourceMode.REST_JSON,
            baseUrl = server.url("/v1/feed").toString(),
            jsonFieldMapping = JsonFieldMapping(
                itemsKey = "result.rows",
                idField = "cid",
                nameField = "title",
                streamUrlField = "url",
                languageField = "lang",
                countryField = "region",
                categoryField = "group"
            )
        )
        val result = adapter.fetchPlaylist(profile, ProfileSecret(apiKey = "k")).getOrThrow()
        assertEquals(1, result.channels.size)
        assertEquals("Sun TV HD", result.channels[0].name)
        assertEquals("ta", result.channels[0].languageHint)
        assertEquals(server.url("/guide.xml").toString(), result.discoveredEpgUrl)
    }

    @Test
    fun testConnection_computesPreviewStatsWithIndiaCountAndOrderedLanguages() = runTest {
        val body = """
            {
              "channels": [
                {"id": "1", "name": "Aaj Tak", "stream_url": "https://cdn.in/1.m3u8", "country": "IN", "language": "hi", "epg_id": "aajtak"},
                {"id": "2", "name": "Sun TV", "stream_url": "https://cdn.in/2.m3u8", "country": "IN", "language": "ta"},
                {"id": "3", "name": "BBC World", "stream_url": "https://cdn.uk/3.m3u8", "country": "GB", "language": "en"},
                {"id": "4", "name": "France 24", "stream_url": "https://cdn.fr/4.m3u8", "country": "FR", "language": "fr"}
              ]
            }
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))

        val profile = IptvProfile(
            id = "p-preview",
            name = "Preview",
            sourceMode = SourceMode.REST_JSON,
            baseUrl = server.url("/channels").toString()
        )
        val preview = adapter.testConnection(profile, ProfileSecret(apiKey = "k")).getOrThrow()

        assertTrue(preview.isSuccess)
        assertTrue(preview.latencyMs >= 1L)
        assertEquals(4, preview.totalChannels)
        assertEquals(2, preview.indiaChannelCount)
        assertTrue(preview.hasEpg)
        assertEquals(listOf("Aaj Tak", "Sun TV", "BBC World", "France 24"), preview.sampleChannelNames)
        assertEquals(
            listOf(LanguageCode.HINDI, LanguageCode.ENGLISH, LanguageCode.TAMIL, LanguageCode.FRENCH),
            preview.detectedLanguages
        )
    }

    @Test
    fun fetchEpg_sendsAuthForSameOrigin_andWithholdsAuthForThirdPartyHost() = runTest {
        val xmltv = """
            <tv>
              <programme start="20261201183000 +0530" stop="20261201193000 +0530" channel="dd.in">
                <title>Evening News</title>
              </programme>
            </tv>
        """.trimIndent()
        val gzipped = ByteArrayOutputStream().use { baos ->
            GZIPOutputStream(baos).use { it.write(xmltv.toByteArray(Charsets.UTF_8)) }
            baos.toByteArray()
        }

        // Same-origin XMLTV (gzipped)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(gzipped))
        )
        val sameOriginProfile = IptvProfile(
            id = "p-same",
            name = "Same Origin",
            sourceMode = SourceMode.REST_JSON,
            baseUrl = server.url("/api/channels").toString(),
            epgUrl = "/api/epg.xml.gz",
            authPlacement = AuthPlacement.HEADER_X_API_KEY
        )
        val secret = ProfileSecret(
            apiKey = "top-secret-epg-key",
            customHeaders = mapOf("X-Custom-Auth" to "must-not-leak")
        )
        val programsSame = adapter.fetchEpg(sameOriginProfile, secret).getOrThrow()
        assertEquals(1, programsSame.size)
        val sameReq = server.takeRequest()
        assertEquals("top-secret-epg-key", sameReq.getHeader("X-API-Key"))
        assertEquals("must-not-leak", sameReq.getHeader("X-Custom-Auth"))

        // Cross-host JSON EPG
        val epgJson = """
            {
              "programs": [
                {"epg_id": "dd.in", "title": "JSON Show", "start": 1796130000, "end": 1796133600}
              ]
            }
        """.trimIndent()
        epgServer.enqueue(MockResponse().setResponseCode(200).setBody(epgJson))
        val crossHostProfile = sameOriginProfile.copy(
            epgUrl = epgServer.url("/public-epg.json").toString()
        )
        val programsCross = adapter.fetchEpg(crossHostProfile, secret).getOrThrow()
        assertEquals(1, programsCross.size)
        assertEquals("JSON Show", programsCross[0].title)
        val crossReq = epgServer.takeRequest()
        assertNull(crossReq.getHeader("X-API-Key"))
        assertNull(crossReq.getHeader("X-Custom-Auth"))
    }

    @Test
    fun fetchPlaylist_http401And403And500_failAndRedactQuerySecrets() = runTest {
        for (code in listOf(401, 403, 500)) {
            server.enqueue(MockResponse().setResponseCode(code).setBody("error"))
            val profile = IptvProfile(
                id = "p-err-$code",
                name = "Err",
                sourceMode = SourceMode.REST_JSON,
                baseUrl = server.url("/feed?api_key=super_secret_token_999").toString(),
                authPlacement = AuthPlacement.QUERY_PARAM
            )
            val res = adapter.fetchPlaylist(profile, ProfileSecret(apiKey = "super_secret_token_999"))
            assertTrue(res.isFailure)
            val ex = res.exceptionOrNull() as IptvHttpException
            assertEquals(code, ex.statusCode)
            assertFalse(ex.message.orEmpty().contains("super_secret_token_999"))
        }
    }

    @Test
    fun fetchPlaylistAndEpg_stripAuthAndCustomHeadersOnCrossHost302Redirect_whilePreservingSameOriginRedirect() = runTest {
        val payload = """
            [
              {"id": "1", "name": "DD National", "stream_url": "https://cdn.in/dd.m3u8"}
            ]
        """.trimIndent()

        // 1. Cross-host 302 redirect (server -> epgServer) with custom header + ProfileSecret.customHeaders
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", epgServer.url("/redirected-channels").toString())
        )
        epgServer.enqueue(MockResponse().setResponseCode(200).setBody(payload))

        val profile = IptvProfile(
            id = "p-redir",
            name = "Redirect Test",
            sourceMode = SourceMode.REST_JSON,
            baseUrl = server.url("/api/channels").toString(),
            authPlacement = AuthPlacement.HEADER_X_API_KEY,
            customHeaderName = "X-Lumina-Key"
        )
        val secret = ProfileSecret(
            apiKey = "secret-on-redirect",
            customHeaders = mapOf("X-Custom-Auth" to "custom-val", "User-Agent" to "LuminaAgent/1.0")
        )
        val res = adapter.fetchPlaylist(profile, secret)
        assertTrue(res.isSuccess)

        val firstHop = server.takeRequest()
        assertEquals("secret-on-redirect", firstHop.getHeader("X-Lumina-Key"))
        assertEquals("custom-val", firstHop.getHeader("X-Custom-Auth"))
        assertEquals("LuminaAgent/1.0", firstHop.getHeader("User-Agent"))

        val secondHop = epgServer.takeRequest()
        assertNull(secondHop.getHeader("X-Lumina-Key"))
        assertNull(secondHop.getHeader("X-API-Key"))
        assertNull(secondHop.getHeader("Authorization"))
        assertNull(secondHop.getHeader("X-Custom-Auth"))
        assertFalse(secondHop.getHeader("User-Agent").orEmpty().contains("LuminaAgent"))

        // 2. Same-origin 302 redirect (server -> server) preserves auth headers
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", server.url("/api/v2/channels").toString())
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody(payload))
        val sameRes = adapter.fetchPlaylist(profile, secret)
        assertTrue(sameRes.isSuccess)
        server.takeRequest() // initial hop
        val sameOriginHop = server.takeRequest()
        assertEquals("secret-on-redirect", sameOriginHop.getHeader("X-Lumina-Key"))
        assertEquals("custom-val", sameOriginHop.getHeader("X-Custom-Auth"))

        // 3. Cross-host 302 redirect on QUERY_PARAM strips leaked query secret if echoed in Location
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", epgServer.url("/public?api_key=q-secret-redir&keep=1").toString())
        )
        epgServer.enqueue(MockResponse().setResponseCode(200).setBody(payload))
        val queryProfile = profile.copy(
            authPlacement = AuthPlacement.QUERY_PARAM,
            queryParamName = "api_key"
        )
        assertTrue(adapter.fetchPlaylist(queryProfile, ProfileSecret(apiKey = "q-secret-redir")).isSuccess)
        server.takeRequest()
        val querySecondHop = epgServer.takeRequest()
        assertNull(querySecondHop.requestUrl?.queryParameter("api_key"))
        assertEquals("1", querySecondHop.requestUrl?.queryParameter("keep"))
    }
}
