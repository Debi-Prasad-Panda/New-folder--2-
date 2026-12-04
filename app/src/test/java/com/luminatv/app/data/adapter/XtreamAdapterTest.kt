package com.luminatv.app.data.adapter

import android.app.Application
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.ProfileSecret
import com.luminatv.app.core.model.SourceMode
import com.luminatv.app.core.network.M3uStreamingParser
import com.luminatv.app.core.network.NetworkModule
import com.luminatv.app.core.network.RestJsonParser
import com.luminatv.app.core.network.XmltvParser
import com.luminatv.app.core.network.XtreamAuthException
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class XtreamAdapterTest {

    private lateinit var server: MockWebServer
    private lateinit var xtreamAdapter: XtreamAdapter
    private lateinit var factory: IptvAdapterFactory

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()

        val json = NetworkModule.provideJson()
        val client = NetworkModule.provideOkHttpClient()
        val restJsonParser = RestJsonParser(json)
        val xmltvParser = XmltvParser()
        val previewHelper = PreviewDiagnosticsHelper()

        val restAdapter = RestJsonAdapter(client, restJsonParser, xmltvParser, previewHelper)
        val m3uAdapter = M3uAdapter(client, M3uStreamingParser(), xmltvParser, restJsonParser, previewHelper)
        xtreamAdapter = XtreamAdapter(client, json, xmltvParser, restJsonParser, previewHelper)
        factory = IptvAdapterFactory(restAdapter, m3uAdapter, xtreamAdapter)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun fetchPlaylist_mapsCategoriesAndStreams_andProducesCleanDiscoveredEpgUrl() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                val action = url.queryParameter("action")
                return when (action) {
                    null -> MockResponse().setResponseCode(200).setBody(
                        """
                        {
                          "user_info": {
                            "username": "u_india",
                            "auth": 1,
                            "status": "Active",
                            "exp_date": "4102444800",
                            "allowed_output_formats": ["ts", "m3u8"]
                          },
                          "server_info": { "timestamp_now": 1796130000 }
                        }
                        """.trimIndent()
                    )
                    "get_live_categories" -> MockResponse().setResponseCode(200).setBody(
                        """
                        [
                          {"category_id": "10", "category_name": "Hindi News"},
                          {"category_id": "20", "category_name": "Tamil"}
                        ]
                        """.trimIndent()
                    )
                    "get_live_streams" -> MockResponse().setResponseCode(200).setBody(
                        """
                        [
                          {
                            "num": 1,
                            "name": "Aaj Tak HD",
                            "stream_id": 501,
                            "stream_icon": "https://img.in/aajtak.png",
                            "epg_channel_id": "aajtak.in",
                            "category_id": "10",
                            "is_adult": "0"
                          },
                          {
                            "num": "2",
                            "name": "Sun TV Direct",
                            "stream_id": "502",
                            "epg_channel_id": "suntv.in",
                            "category_ids": [20],
                            "direct_source": "https://direct.cdn.in/suntv/master.m3u8",
                            "is_adult": 1
                          }
                        ]
                        """.trimIndent()
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val baseRoot = server.url("/").toString().trimEnd('/')
        val profile = IptvProfile(
            id = "xt-1",
            name = "Xtream Panel",
            sourceMode = SourceMode.XTREAM_CODES,
            baseUrl = "$baseRoot/player_api.php"
        )
        val secret = ProfileSecret(username = "u_india", password = "secret_pw_xyz")

        val result = xtreamAdapter.fetchPlaylist(profile, secret).getOrThrow()
        assertEquals(2, result.channels.size)
        assertEquals("$baseRoot/xmltv.php", result.discoveredEpgUrl)
        assertFalse(result.discoveredEpgUrl.orEmpty().contains("secret_pw_xyz"))
        assertFalse(result.discoveredEpgUrl.orEmpty().contains("u_india"))

        val ch1 = result.channels[0]
        assertEquals("501", ch1.externalId)
        assertEquals("Aaj Tak HD", ch1.name)
        assertEquals("Hindi News", ch1.category)
        assertEquals("aajtak.in", ch1.epgChannelId)
        assertEquals(1, ch1.channelNumber)
        assertEquals("$baseRoot/live/u_india/secret_pw_xyz/501.m3u8", ch1.streamUrl)
        assertFalse(ch1.isAdultOrLocked)

        val ch2 = result.channels[1]
        assertEquals("Tamil", ch2.category)
        assertEquals("https://direct.cdn.in/suntv/master.m3u8", ch2.streamUrl)
        assertTrue(ch2.isAdultOrLocked)
    }

    @Test
    fun fetchPlaylist_rejectsAuthZeroAndExpiredWithoutLeakingPassword() = runTest {
        // Case 1: auth == 0
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"user_info": {"auth": 0, "status": "Active"}}"""
            )
        )
        val profile = IptvProfile(
            id = "xt-fail",
            name = "Xtream Fail",
            sourceMode = SourceMode.XTREAM_CODES,
            baseUrl = server.url("/").toString()
        )
        val secret = ProfileSecret(username = "baduser", password = "never_leak_this_password")
        val res1 = xtreamAdapter.fetchPlaylist(profile, secret)
        assertTrue(res1.isFailure)
        val ex1 = res1.exceptionOrNull() as XtreamAuthException
        assertFalse(ex1.message.orEmpty().contains("never_leak_this_password"))

        // Case 2: status == "Expired"
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"user_info": {"auth": "1", "status": "Expired", "exp_date": "1600000000"}}"""
            )
        )
        val res2 = xtreamAdapter.fetchPlaylist(profile, secret)
        assertTrue(res2.isFailure)
        assertTrue(res2.exceptionOrNull() is XtreamAuthException)
    }

    @Test
    fun fetchEpg_supportsXmltvPhpAndGetShortEpgBase64() = runTest {
        val xmltv = """
            <tv>
              <programme start="20261201183000 +0530" stop="20261201193000 +0530" channel="aajtak.in">
                <title>Evening Debate</title>
              </programme>
            </tv>
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(xmltv))

        val profile = IptvProfile(
            id = "xt-epg",
            name = "Xtream EPG",
            sourceMode = SourceMode.XTREAM_CODES,
            baseUrl = server.url("/").toString()
        )
        val secret = ProfileSecret(username = "u1", password = "p1")

        val xmlPrograms = xtreamAdapter.fetchEpg(profile, secret).getOrThrow()
        assertEquals(1, xmlPrograms.size)
        assertEquals("Evening Debate", xmlPrograms[0].title)
        val req1 = server.takeRequest()
        assertEquals("/xmltv.php", req1.requestUrl?.encodedPath)
        assertEquals("u1", req1.requestUrl?.queryParameter("username"))
        assertEquals("p1", req1.requestUrl?.queryParameter("password"))

        // Short EPG Base64 JSON
        val shortJson = """
            {
              "epg_listings": [
                {
                  "title": "Q3JpY2tldCBMaXZl",
                  "description": "TGl2ZSBtYXRjaA==",
                  "start_timestamp": "1796130000",
                  "stop_timestamp": "1796133600"
                }
              ]
            }
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(shortJson))
        val shortProfile = profile.copy(
            epgUrl = "/player_api.php?action=get_short_epg&stream_id=501"
        )
        val shortPrograms = xtreamAdapter.fetchEpg(shortProfile, secret).getOrThrow()
        assertEquals(1, shortPrograms.size)
        assertEquals("501", shortPrograms[0].epgChannelId)
        assertEquals("Cricket Live", shortPrograms[0].title)
        assertEquals("Live match", shortPrograms[0].description)
    }

    @Test
    fun testConnection_returnsPreviewDiagnostics_andFactoryRoutesAllModes() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"user_info":{"auth":"1","status":"Active","allowed_output_formats":["ts"]}}"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[{"category_id":"1","category_name":"India Cricket"}]"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[{"stream_id":99,"name":"Star Sports 1 Hindi","category_id":"1"}]"""
            )
        )

        val profile = IptvProfile(
            id = "xt-prev",
            name = "Xtream Prev",
            sourceMode = SourceMode.XTREAM_CODES,
            baseUrl = server.url("/").toString()
        )
        val preview = xtreamAdapter.testConnection(profile, ProfileSecret(username = "u", password = "p")).getOrThrow()
        assertTrue(preview.isSuccess)
        assertEquals(1, preview.totalChannels)
        assertEquals(1, preview.indiaChannelCount)
        assertFalse(preview.hasEpg)

        // When a channel declares epg_channel_id (or profile.epgUrl is set), hasEpg is true
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"user_info":{"auth":"1","status":"Active","allowed_output_formats":["m3u8"]}}"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[{"category_id":"1","category_name":"India Cricket"}]"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[{"stream_id":99,"name":"Star Sports 1 Hindi","category_id":"1","epg_channel_id":"ss1.in"}]"""
            )
        )
        val previewWithEpg = xtreamAdapter.testConnection(profile, ProfileSecret(username = "u", password = "p")).getOrThrow()
        assertTrue(previewWithEpg.hasEpg)

        assertTrue(factory.get(SourceMode.REST_JSON) is RestJsonAdapter)
        assertTrue(factory.get(SourceMode.M3U_XMLTV) is M3uAdapter)
        assertTrue(factory.get(SourceMode.XTREAM_CODES) is XtreamAdapter)
    }

    @Test
    fun fetchPlaylist_handlesUtf8BomResponses_andFetchEpgRejectsBlankCredentials() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                "\uFEFF" + """{"user_info":{"auth":1,"status":"Active","allowed_output_formats":["m3u8"]}}"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                "\uFEFF" + """[{"category_id":"10","category_name":"Hindi News"}]"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                "\uFEFF" + """[{"num":1,"name":"Aaj Tak","stream_id":501,"category_id":"10","epg_channel_id":"aajtak.in"}]"""
            )
        )

        val profile = IptvProfile(
            id = "xt-bom",
            name = "Xtream BOM",
            sourceMode = SourceMode.XTREAM_CODES,
            baseUrl = server.url("/").toString()
        )
        val res = xtreamAdapter.fetchPlaylist(profile, ProfileSecret(username = "u1", password = "p1")).getOrThrow()
        assertEquals(1, res.channels.size)
        assertEquals("Hindi News", res.channels[0].category)

        val blankUserEpg = xtreamAdapter.fetchEpg(profile, ProfileSecret(username = "  ", password = "p1"))
        assertTrue(blankUserEpg.isFailure)
        assertTrue(blankUserEpg.exceptionOrNull() is XtreamAuthException)

        val blankPassEpg = xtreamAdapter.fetchEpg(profile, ProfileSecret(username = "u1", password = ""))
        assertTrue(blankPassEpg.isFailure)
        assertTrue(blankPassEpg.exceptionOrNull() is XtreamAuthException)
    }

    @Test
    fun fetchEpg_preservesBaseSubpathForRelativeEpgUrl_andFetchLiveStreamsDetectsLockedKeys() = runTest {
        val xmltv = """
            <tv>
              <programme start="20261201183000 +0530" stop="20261201193000 +0530" channel="dd.in">
                <title>Subpath EPG Show</title>
              </programme>
            </tv>
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(xmltv))

        val baseRoot = server.url("/").toString().trimEnd('/')
        val subpathProfile = IptvProfile(
            id = "xt-sub",
            name = "Xtream Subpath",
            sourceMode = SourceMode.XTREAM_CODES,
            baseUrl = "$baseRoot/iptv/player_api.php",
            epgUrl = "xmltv.php"
        )
        val secret = ProfileSecret(username = "u_sub", password = "p_sub")
        val epgPrograms = xtreamAdapter.fetchEpg(subpathProfile, secret).getOrThrow()
        assertEquals(1, epgPrograms.size)
        assertEquals("Subpath EPG Show", epgPrograms[0].title)

        val epgReq = server.takeRequest()
        assertEquals("/iptv/xmltv.php", epgReq.requestUrl?.encodedPath)
        assertEquals("u_sub", epgReq.requestUrl?.queryParameter("username"))
        assertEquals("p_sub", epgReq.requestUrl?.queryParameter("password"))

        // Locked key variants on get_live_streams
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"user_info":{"auth":"1","status":"Active","allowed_output_formats":["m3u8"]}}"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[{"category_id":"1","category_name":"General"}]"""
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                [
                  {"num":1,"name":"Locked Str","stream_id":101,"category_id":"1","is_adult":"0","is_locked":"1"},
                  {"num":2,"name":"Locked Camel","stream_id":102,"category_id":"1","is_adult":"0","isLocked":true},
                  {"num":3,"name":"Open Feed","stream_id":103,"category_id":"1","is_adult":"0","is_locked":"0"}
                ]
                """.trimIndent()
            )
        )

        val playlist = xtreamAdapter.fetchPlaylist(subpathProfile, secret).getOrThrow()
        assertEquals(3, playlist.channels.size)
        assertTrue(playlist.channels[0].isAdultOrLocked)
        assertTrue(playlist.channels[1].isAdultOrLocked)
        assertFalse(playlist.channels[2].isAdultOrLocked)
    }
}
