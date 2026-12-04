package com.luminatv.app.core.network

import com.luminatv.app.core.model.JsonFieldMapping
import java.time.Instant
import java.util.Base64
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RestJsonParserTest {

    @OptIn(ExperimentalSerializationApi::class)
    private val parser = RestJsonParser(
        Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
            explicitNulls = false
        }
    )

    @Test
    fun parseChannels_supportsRootArrayAndWrappedEnvelopes() {
        val rootArrayJson = """
            [
              {"id": 101, "name": "DD India", "stream_url": "https://cdn.in/dd.m3u8", "country": "IN", "language": "en"}
            ]
        """.trimIndent()
        val resRoot = parser.parseChannels(rootArrayJson)
        assertEquals(1, resRoot.channels.size)
        assertEquals("101", resRoot.channels[0].externalId)

        val nestedEnvelopeJson = """
            {
              "epg_url": "https://api.example.in/epg.xml",
              "data": {
                "channels": [
                  {"id": "202", "name": "Sun TV", "stream_url": "https://cdn.in/suntv.m3u8"}
                ]
              }
            }
        """.trimIndent()
        val resNested = parser.parseChannels(nestedEnvelopeJson)
        assertEquals("https://api.example.in/epg.xml", resNested.discoveredEpgUrl)
        assertEquals(1, resNested.channels.size)
        assertEquals("Sun TV", resNested.channels[0].name)
    }

    @Test
    fun parseChannels_respectsCustomMappingAndDotPathsAndTypeCoercions() {
        val customJson = """
            {
              "payload": {
                "feeds": [
                  {
                    "meta": { "uid": 500, "num": "42", "epg": 9001 },
                    "title": "Zee Bangla HD",
                    "media": {
                      "primary": "https://cdn.in/zeebangla.m3u8",
                      "mirrors": ["https://cdn2.in/zeebangla.m3u8", "https://cdn3.in/zeebangla.m3u8"]
                    },
                    "langs": ["bn", "en"],
                    "cats": ["Entertainment", "Bengali"],
                    "req_headers": { "Referer": "https://cdn.in/", "User-Agent": "Lumina/1.0" },
                    "is_adult": 0
                  }
                ]
              }
            }
        """.trimIndent()

        val mapping = JsonFieldMapping(
            itemsKey = "payload.feeds",
            idField = "meta.uid",
            nameField = "title",
            streamUrlField = "media.primary",
            categoryField = "cats",
            languageField = "langs",
            epgIdField = "meta.epg",
            channelNumberField = "meta.num",
            headersField = "req_headers",
            backupUrlsField = "media.mirrors"
        )

        val result = parser.parseChannels(customJson, mapping)
        assertEquals(1, result.channels.size)
        val ch = result.channels[0]
        assertEquals("500", ch.externalId)
        assertEquals(42, ch.channelNumber)
        assertEquals("9001", ch.epgChannelId)
        assertEquals("Zee Bangla HD", ch.name)
        assertEquals("https://cdn.in/zeebangla.m3u8", ch.streamUrl)
        assertEquals(
            listOf("https://cdn2.in/zeebangla.m3u8", "https://cdn3.in/zeebangla.m3u8"),
            ch.backupUrls
        )
        assertEquals("bn,en", ch.languageHint)
        assertEquals("Entertainment, Bengali", ch.category)
        assertEquals(mapOf("Referer" to "https://cdn.in/", "User-Agent" to "Lumina/1.0"), ch.httpHeaders)
    }

    @Test
    fun parseChannels_skipsEntriesMissingNameOrStreamUrl() {
        val jsonText = """
            {
              "items": [
                {"id": "1", "name": "", "stream_url": "https://cdn.in/1.m3u8"},
                {"id": "2", "name": "No Url"},
                {"id": "3", "name": "Valid", "stream_url": "https://cdn.in/3.m3u8"}
              ]
            }
        """.trimIndent()

        val res = parser.parseChannels(jsonText)
        assertEquals(1, res.channels.size)
        assertEquals("Valid", res.channels[0].name)
    }

    @Test
    fun parseEpgJson_parsesTimestampsAndSkipsMalformedEntries() {
        val epgJson = """
            {
              "programs": [
                {
                  "epg_id": "aajtak.in",
                  "title": "Prime Time",
                  "desc": "Top stories",
                  "category": "News",
                  "start": "2026-12-01T18:30:00+05:30",
                  "end": "2026-12-01T19:30:00+05:30",
                  "icon": "https://img.in/aajtak.png"
                },
                {
                  "epg_id": "bad.in",
                  "title": "Inverted",
                  "start": 1796133600,
                  "end": 1796130000
                }
              ]
            }
        """.trimIndent()

        val programs = parser.parseEpgJson(epgJson)
        assertEquals(1, programs.size)
        val p = programs[0]
        assertEquals("aajtak.in", p.epgChannelId)
        assertEquals("Prime Time", p.title)
        assertEquals("Top stories", p.description)
        assertEquals("News", p.category)
        assertEquals("https://img.in/aajtak.png", p.iconUrl)
        assertEquals(Instant.parse("2026-12-01T13:00:00Z").toEpochMilli(), p.startTimeEpochMs)
        assertEquals(Instant.parse("2026-12-01T14:00:00Z").toEpochMilli(), p.endTimeEpochMs)
    }

    @Test
    fun parseShortEpgJson_decodesBase64AndFallsBackToPlainText() {
        // "IPL Final" -> SVBMIEZpbmFs, "Live Match" -> TGl2ZSBNYXRjaA==
        val shortEpg = """
            {
              "epg_listings": [
                {
                  "epg_id": "ss1.in",
                  "title": "SVBMIEZpbmFs",
                  "description": "TGl2ZSBNYXRjaA==",
                  "start_timestamp": "1796130000",
                  "stop_timestamp": "1796133600"
                },
                {
                  "title": "News",
                  "description": "Plain text summary",
                  "start": "2026-12-01 14:00:00",
                  "end": "2026-12-01 15:00:00"
                }
              ]
            }
        """.trimIndent()

        val programs = parser.parseShortEpgJson(shortEpg, fallbackChannelId = "fallback-99")
        assertEquals(2, programs.size)
        assertEquals("ss1.in", programs[0].epgChannelId)
        assertEquals("IPL Final", programs[0].title)
        assertEquals("Live Match", programs[0].description)
        assertEquals(1796130000_000L, programs[0].startTimeEpochMs)

        assertEquals("fallback-99", programs[1].epgChannelId)
        assertEquals("News", programs[1].title)
        assertEquals("Plain text summary", programs[1].description)
        assertTrue(programs[1].endTimeEpochMs > programs[1].startTimeEpochMs)
    }

    @Test
    fun parseChannels_fromInputStreamWithUtf8Bom_extractsQualityHint() {
        val bomJson = "\uFEFF" + """
            {
              "channels": [
                {
                  "id": "uhd-1",
                  "name": "Star Sports 4K",
                  "stream_url": "https://cdn.in/ss4k.m3u8",
                  "quality": "4K UHD"
                }
              ]
            }
        """.trimIndent()

        val result = parser.parseChannels(bomJson.byteInputStream())
        assertEquals(1, result.channels.size)
        assertEquals("Star Sports 4K", result.channels[0].name)
        assertEquals("4K UHD", result.channels[0].qualityHint)
    }

    @Test
    fun parseEpgJson_supportsUtcMsAndIsoKeysFromCatalogSchema() {
        val epgJson = """
            [
              {
                "epg_id": "aajtak.in",
                "title": "Aaj Tak: Live Broadcast",
                "description": "Deterministic now schedule",
                "category": "News",
                "start_utc_ms": 1796130000000,
                "end_utc_ms": 1796133600000
              },
              {
                "epg_id": "dd_national.in",
                "title": "DD National: Prime Bulletin",
                "start_iso": "2026-12-01T18:30:00.250+05:30",
                "end_iso": "2026-12-01T19:30:00.250+05:30"
              }
            ]
        """.trimIndent()

        val programs = parser.parseEpgJson(epgJson)
        assertEquals(2, programs.size)
        assertEquals("aajtak.in", programs[0].epgChannelId)
        assertEquals(1796130000000L, programs[0].startTimeEpochMs)
        assertEquals(1796133600000L, programs[0].endTimeEpochMs)

        assertEquals("dd_national.in", programs[1].epgChannelId)
        assertEquals(Instant.parse("2026-12-01T13:00:00.250Z").toEpochMilli(), programs[1].startTimeEpochMs)
        assertEquals(Instant.parse("2026-12-01T14:00:00.250Z").toEpochMilli(), programs[1].endTimeEpochMs)
    }

    @Test
    fun parseChannels_detectsIsLockedFlags_andFallsBackToChannelNumberOnlyForDefaultMapping() {
        val jsonText = """
            {
              "data": [
                {
                  "id": "ch_1",
                  "channel_number": 43,
                  "name": "Midnight Vault",
                  "stream_url": "https://cdn.in/vault.m3u8",
                  "is_locked": true
                },
                {
                  "id": "ch_2",
                  "number": 7,
                  "channel_number": 99,
                  "name": "Explicit Number",
                  "stream_url": "https://cdn.in/seven.m3u8",
                  "isLocked": false
                },
                {
                  "id": "ch_3",
                  "channel_number": 12,
                  "name": "Camel Locked",
                  "stream_url": "https://cdn.in/camel.m3u8",
                  "isLocked": true
                }
              ]
            }
        """.trimIndent()

        val defaultResult = parser.parseChannels(jsonText)
        assertEquals(3, defaultResult.channels.size)
        assertEquals(43, defaultResult.channels[0].channelNumber)
        assertTrue(defaultResult.channels[0].isAdultOrLocked)
        assertEquals(7, defaultResult.channels[1].channelNumber)
        assertFalse(defaultResult.channels[1].isAdultOrLocked)
        assertEquals(12, defaultResult.channels[2].channelNumber)
        assertTrue(defaultResult.channels[2].isAdultOrLocked)

        val customMapping = JsonFieldMapping(channelNumberField = "custom_chno")
        val customResult = parser.parseChannels(jsonText, customMapping)
        assertNull(customResult.channels[0].channelNumber)
    }

    @Test
    fun parseShortEpgJson_preservesPlainTextTitlesWhileDecodingGenuineBase64() {
        val plainTitles = listOf("Sita", "Star", "Kids", "MDEy", "News", "Live", "Film", "SitaKids")
        val itemsJson = plainTitles.joinToString(",") { title ->
            """
            {
              "epg_id": "ch.in",
              "title": "$title",
              "description": "$title",
              "start_timestamp": "1796130000",
              "stop_timestamp": "1796133600"
            }
            """.trimIndent()
        }
        val shortEpg = """
            {
              "epg_listings": [
                $itemsJson,
                {
                  "epg_id": "dd.in",
                  "title": "REQgTmF0aW9uYWw6IE1vcm5pbmcgUmVwbGF5",
                  "description": "WHRyZWFtIHBhc3QgcHJvZ3JhbSBmb3IgREQgTmF0aW9uYWw=",
                  "start_timestamp": "1796130000",
                  "stop_timestamp": "1796133600"
                }
              ]
            }
        """.trimIndent()

        val programs = parser.parseShortEpgJson(shortEpg)
        assertEquals(plainTitles.size + 1, programs.size)
        plainTitles.forEachIndexed { idx, expected ->
            assertEquals("Plain title at $idx should not be corrupted", expected, programs[idx].title)
            assertEquals("Plain desc at $idx should not be corrupted", expected, programs[idx].description)
        }
        assertEquals("DD National: Morning Replay", programs.last().title)
        assertEquals("Xtream past program for DD National", programs.last().description)
    }

    @Test
    fun parseChannels_returnsLockedTrueWhenAnyAdultOrLockedKeyIsTruthy() {
        val jsonText = """
            {
              "channels": [
                {
                  "id": "ch_bool",
                  "name": "Locked NonAdult",
                  "stream_url": "https://cdn.in/a.m3u8",
                  "is_adult": false,
                  "is_locked": true
                },
                {
                  "id": "ch_str",
                  "name": "String Flags",
                  "stream_url": "https://cdn.in/b.m3u8",
                  "is_adult": "0",
                  "is_locked": "1"
                },
                {
                  "id": "ch_adult_only",
                  "name": "Adult First",
                  "stream_url": "https://cdn.in/c.m3u8",
                  "is_adult": true,
                  "is_locked": false
                },
                {
                  "id": "ch_both_false",
                  "name": "Open Channel",
                  "stream_url": "https://cdn.in/d.m3u8",
                  "is_adult": "0",
                  "is_locked": false
                },
                {
                  "id": "ch_missing",
                  "name": "Missing Flags",
                  "stream_url": "https://cdn.in/e.m3u8"
                }
              ]
            }
        """.trimIndent()

        val result = parser.parseChannels(jsonText)
        assertEquals(5, result.channels.size)
        assertTrue(result.channels[0].isAdultOrLocked)
        assertTrue(result.channels[1].isAdultOrLocked)
        assertTrue(result.channels[2].isAdultOrLocked)
        assertFalse(result.channels[3].isAdultOrLocked)
        assertFalse(result.channels[4].isAdultOrLocked)
    }

    @Test
    fun parseShortEpgJson_preservesEightAndTwelveCharPlainTitles_andDecodesUtf8AndPunctuatedBase64() {
        val plainTitles = listOf(
            "Sita", "Star", "Kids", "MDEy", "News", "Live", "Film", "SitaKids",
            "ZeeHindi", "StarCity", "SitaCity", "KidsCity", "CityStar", "CitySita",
            "CityKids", "CityCity", "CityWide", "WideCity", "Breaking", "Cricket!",
            "News24x7", "IPL 2026", "TV1+Kids", "TV1+Star", "News24/7", "TV=="
        )
        val b64Pairs = listOf(
            "SVBMIEZpbmFs" to "IPL Final",
            "TGl2ZSBNYXRjaA==" to "Live Match",
            "REQgTmF0aW9uYWw6IE1vcm5pbmcgUmVwbGF5" to "DD National: Morning Replay",
            "TGl2ZSBU" to "Live T",
            "TmV3cyBI" to "News H",
            "TGl2ZQ==" to "Live",
            "U3Rhcg==" to "Star",
            "U2l0YQ==" to "Sita",
            "5Lit5paH" to "中文",
            "SGVsbG8r" to "Hello+",
            "U3Rhcisx" to "Star+1",
            "TmV3cyAoSEQp" to "News (HD)",
            "4KS44KSu4KS+4KSa4KS+4KSw" to "समाचार",
            "4KSG4KScIOCkpOCklQ==" to "आज तक",
            "4KSV4KSy" to "कल"
        )

        val plainJson = plainTitles.joinToString(",") { title ->
            """{"epg_id":"ch.in","title":"$title","description":"$title","start_timestamp":"1796130000","stop_timestamp":"1796133600"}"""
        }
        val b64Json = b64Pairs.joinToString(",") { (encoded, _) ->
            """{"epg_id":"ch.in","title":"$encoded","description":"$encoded","start_timestamp":"1796130000","stop_timestamp":"1796133600"}"""
        }
        val shortEpg = """{"epg_listings":[$plainJson,$b64Json]}"""

        val programs = parser.parseShortEpgJson(shortEpg)
        assertEquals(plainTitles.size + b64Pairs.size, programs.size)
        plainTitles.forEachIndexed { idx, expected ->
            assertEquals("Plain title at $idx should stay verbatim", expected, programs[idx].title)
            assertEquals("Plain desc at $idx should stay verbatim", expected, programs[idx].description)
        }
        b64Pairs.forEachIndexed { offset, (_, expected) ->
            val actual = programs[plainTitles.size + offset]
            assertEquals("Encoded title at $offset should decode", expected, actual.title)
            assertEquals("Encoded desc at $offset should decode", expected, actual.description)
        }
    }

    @Test
    fun parseShortEpgJson_preservesRealisticIndianAcronymCollisions_andDecodesAccentedSymbolsAndAcronyms() {
        val plainTitles = listOf(
            "IndiaTV1",
            "IndiaTV2",
            "IndiaTV3",
            "SUNTVTV1",
            "TVBhakti",
            "TVNickJr",
            "SURESUNT",
            "SUNTUS01",
            "TUNETUNE"
        )
        val b64Pairs = listOf(
            "UG9rw6ltb24gMTIz" to "Pokémon 123",
            "Q2Fmw6kgTGl2ZSEh" to "Café Live!!",
            "U2XDsW9yaXRhIEhE" to "Señorita HD",
            "TmV3cyB8IExpdmUh" to "News | Live!",
            "UHJpY2UgJDEwMDAh" to "Price \$1000!",
            "MjTCsEMgTXVtYmFp" to "24°C Mumbai",
            "TGluZTEKTGluZTIh" to "Line1\nLine2!",
            "TkRUVjI0" to "NDTV24",
            "Q05OLVRW" to "CNN-TV",
            "RVRW4KSt4KS+4KSw4KSk" to "ETVभारत",
            "U3RhclBsdXMx" to "StarPlus1",
            "REQtU3BvcnRz" to "DD-Sports",
            "QWFqVGFrSEQh" to "AajTakHD!",
            "4oK5NTAwIENhc2hiYWNr" to "₹500 Cashback"
        )

        val plainJson = plainTitles.joinToString(",") { title ->
            """{"epg_id":"ch.in","title":"$title","description":"$title","start_timestamp":"1796130000","stop_timestamp":"1796133600"}"""
        }
        val b64Json = b64Pairs.joinToString(",") { (encoded, _) ->
            """{"epg_id":"ch.in","title":"$encoded","description":"$encoded","start_timestamp":"1796130000","stop_timestamp":"1796133600"}"""
        }
        val shortEpg = """{"epg_listings":[$plainJson,$b64Json]}"""

        val programs = parser.parseShortEpgJson(shortEpg)
        assertEquals(plainTitles.size + b64Pairs.size, programs.size)
        plainTitles.forEachIndexed { idx, expected ->
            assertEquals("Plain title at $idx should stay verbatim", expected, programs[idx].title)
            assertEquals("Plain desc at $idx should stay verbatim", expected, programs[idx].description)
        }
        b64Pairs.forEachIndexed { offset, (_, expected) ->
            val actual = programs[plainTitles.size + offset]
            assertEquals("Encoded title at $offset should decode", expected, actual.title)
            assertEquals("Encoded desc at $offset should decode", expected, actual.description)
        }
    }

    @Test
    fun parseShortEpgJson_iteration5Hardening_preservesCollisionsAndDecodesAtBulletIndicAndAccented() {
        val plainTitles = listOf(
            "aljaodia",
            "24bangla",
            "24Talk01",
            "cituxapu",
            "TVFoxJoy"
        )
        val unpaddedNegativeAtPayloads = listOf(
            Base64.getEncoder().encodeToString("@ 9 PM".toByteArray(Charsets.UTF_8)),
            Base64.getEncoder().encodeToString("@ Live TV".toByteArray(Charsets.UTF_8)),
            Base64.getEncoder().encodeToString("News @".toByteArray(Charsets.UTF_8)),
            Base64.getEncoder().encodeToString("@".toByteArray(Charsets.UTF_8))
        )
        val preservedVerbatim = plainTitles + unpaddedNegativeAtPayloads

        val b64Targets = listOf(
            "News @ 9 PM!",
            "Match @ Nine",
            "Live • 9PM",
            "ETVभारत",
            "भारतHD1",
            "AajKhabarशो",
            "शो",
            "StarCafé",
            "ŁódźLive!",
            "Šport24!"
        )
        val b64Pairs = b64Targets.map { target ->
            Base64.getEncoder().encodeToString(target.toByteArray(Charsets.UTF_8)) to target
        }

        val verbatimJson = preservedVerbatim.joinToString(",") { value ->
            """{"epg_id":"ch.in","title":"$value","description":"$value","start_timestamp":"1796130000","stop_timestamp":"1796133600"}"""
        }
        val b64Json = b64Pairs.joinToString(",") { (encoded, _) ->
            """{"epg_id":"ch.in","title":"$encoded","description":"$encoded","start_timestamp":"1796130000","stop_timestamp":"1796133600"}"""
        }
        val shortEpg = """{"epg_listings":[$verbatimJson,$b64Json]}"""

        val programs = parser.parseShortEpgJson(shortEpg)
        assertEquals(preservedVerbatim.size + b64Pairs.size, programs.size)
        preservedVerbatim.forEachIndexed { idx, expected ->
            assertEquals("Verbatim value at $idx should stay undecoded", expected, programs[idx].title)
            assertEquals("Verbatim desc at $idx should stay undecoded", expected, programs[idx].description)
        }
        b64Pairs.forEachIndexed { offset, (_, expected) ->
            val actual = programs[preservedVerbatim.size + offset]
            assertEquals("Encoded title at $offset should decode", expected, actual.title)
            assertEquals("Encoded desc at $offset should decode", expected, actual.description)
        }
    }
}
