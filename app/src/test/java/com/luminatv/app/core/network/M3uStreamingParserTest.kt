package com.luminatv.app.core.network

import java.io.BufferedReader
import java.io.StringReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uStreamingParserTest {

    private val parser = M3uStreamingParser()

    @Test
    fun parse_extractsUrlTvgFromExtM3uHeader_quotedUnquotedAndCommaList() {
        val m3uQuotedList = """
            #EXTM3U url-tvg="https://epg.example.in/guide.xml.gz, https://backup.example.in/epg.xml"
            #EXTINF:-1,DD National
            https://cdn.example.in/dd.m3u8
        """.trimIndent()
        val res1 = parser.parse(m3uQuotedList.byteInputStream())
        assertEquals("https://epg.example.in/guide.xml.gz", res1.discoveredEpgUrl)

        val m3uXTvg = """
            #EXTM3U x-tvg-url=https://epg.example.in/xguide.xml
            #EXTINF:-1,Star Plus
            https://cdn.example.in/star.m3u8
        """.trimIndent()
        val res2 = parser.parse(m3uXTvg.byteInputStream())
        assertEquals("https://epg.example.in/xguide.xml", res2.discoveredEpgUrl)
    }

    @Test
    fun parse_extractsAllExtInfAttributes_includingQuotedCommasAndEscapedQuotes() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="ndtv.in" tvg-name="NDTV \"24x7\"" tvg-logo="https://img.example.in/ndtv.png" group-title="News, India" tvg-country="IN" tvg-language="en,hi" tvg-chno="101" censored="0",NDTV 24x7, India
            https://stream.example.in/ndtv/index.m3u8
            #EXTINF:-1 tvg-id="adult.1" group-title="Locked" adult="1",Private Channel
            https://stream.example.in/private/index.m3u8
        """.trimIndent()

        val result = parser.parse(m3u.byteInputStream())
        assertEquals(2, result.channels.size)

        val ch = result.channels[0]
        assertEquals("ndtv.in", ch.externalId)
        assertEquals("ndtv.in", ch.epgChannelId)
        assertEquals("NDTV 24x7, India", ch.name)
        assertEquals("https://img.example.in/ndtv.png", ch.logoUrl)
        assertEquals("News, India", ch.category)
        assertEquals("IN", ch.countryHint)
        assertEquals("en,hi", ch.languageHint)
        assertEquals(101, ch.channelNumber)
        assertFalse(ch.isAdultOrLocked)

        assertTrue(result.channels[1].isAdultOrLocked)
    }

    @Test
    fun parse_handlesExtVlcOptHeadersAndPipeDelimitedUrlHeaders() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="sony.in",Sony Max
            #EXTVLCOPT:http-user-agent=LuminaPlayer/2.0 (Android; key=abc)
            #EXTVLCOPT:http-referrer=https://origin.example.in/live
            #EXTVLCOPT:http-cookie=session=xyz123
            https://cdn.example.in/sony/playlist.m3u8|Origin=https://origin.example.in&User-Agent=OverrideAgent/3.0
        """.trimIndent()

        val result = parser.parse(m3u.byteInputStream())
        assertEquals(1, result.channels.size)
        val ch = result.channels[0]
        assertEquals("https://cdn.example.in/sony/playlist.m3u8", ch.streamUrl)
        assertEquals("OverrideAgent/3.0", ch.httpHeaders["User-Agent"])
        assertEquals("https://origin.example.in/live", ch.httpHeaders["Referer"])
        assertEquals("session=xyz123", ch.httpHeaders["Cookie"])
        assertEquals("https://origin.example.in", ch.httpHeaders["Origin"])
    }

    @Test
    fun parse_usesExtGrpFallbackWhenGroupTitleMissing_andPrefersGroupTitleWhenPresent() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1,Sun TV
            #EXTGRP:Tamil Entertainment
            https://cdn.example.in/suntv.m3u8
            #EXTINF:-1 group-title="Sports",Star Sports 1 Hindi
            #EXTGRP:Ignored Group
            https://cdn.example.in/ss1.m3u8
        """.trimIndent()

        val result = parser.parse(m3u.byteInputStream())
        assertEquals(2, result.channels.size)
        assertEquals("Tamil Entertainment", result.channels[0].category)
        assertEquals("Sports", result.channels[1].category)
    }

    @Test
    fun parse_stripsUtf8Bom_andHandlesCrlfLineEndings() {
        val m3u = "\uFEFF#EXTM3U url-tvg=\"https://epg.in/xml\"\r\n" +
            "#EXTINF:-1 tvg-language=\"hi\",Aaj Tak\r\n" +
            "https://cdn.example.in/aajtak.m3u8\r\n"

        val result = parser.parse(BufferedReader(StringReader(m3u)))
        assertEquals("https://epg.in/xml", result.discoveredEpgUrl)
        assertEquals(1, result.channels.size)
        assertEquals("Aaj Tak", result.channels[0].name)
        assertEquals("hi", result.channels[0].languageHint)
    }

    @Test
    fun parse_skipsOrphanExtInf_andRejectsHtmlErrorPayloads() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1,Orphan Without Url
            #EXTINF:-1,Valid Channel
            https://cdn.example.in/valid.ts
            #EXTINF:-1,Html Error Channel
            <html><body>502 Bad Gateway</body></html>
            https://cdn.example.in/dangling-after-html.ts
        """.trimIndent()

        val result = parser.parse(m3u.byteInputStream())
        assertEquals(1, result.channels.size)
        assertEquals("Valid Channel", result.channels[0].name)
        assertNull(result.discoveredEpgUrl)
    }

    @Test
    fun parse_streams12500ChannelsWithoutMemorySpike() {
        val count = 12_500
        val sb = StringBuilder(count * 96)
        sb.append("#EXTM3U url-tvg=\"https://epg.example.in/all.xml\"\n")
        for (i in 1..count) {
            sb.append("#EXTINF:-1 tvg-id=\"ch.$i\" group-title=\"India\" tvg-language=\"hi\",Channel $i\n")
            sb.append("https://cdn.example.in/live/$i.m3u8\n")
        }

        val result = parser.parse(BufferedReader(StringReader(sb.toString())))
        assertEquals(count, result.channels.size)
        assertEquals("Channel 1", result.channels.first().name)
        assertEquals("Channel 12500", result.channels.last().name)
    }

    @Test
    fun parse_preservesPipeInQueryString_andAmpersandsInPipeHeaders() {
        val m3u = """
            #EXTM3U url-tvg="" x-tvg-url="https://epg.example.in/fallback.xml"
            #EXTINF:-1 tvg-id = "ch1" group-title = "News",SpaceEq
            https://cdn.in/live.m3u8?filter=a|b&token=xyz
            #EXTINF:-1 tvg-id="ch2",PipeReferer
            https://cdn.in/live2.m3u8|Referer=https://example.com/watch?a=1&b=2&User-Agent=MyAgent%2F1.0
        """.trimIndent()

        val result = parser.parse(m3u.byteInputStream())
        assertEquals("https://epg.example.in/fallback.xml", result.discoveredEpgUrl)
        assertEquals(2, result.channels.size)

        val ch1 = result.channels[0]
        assertEquals("ch1", ch1.externalId)
        assertEquals("News", ch1.category)
        assertEquals("SpaceEq", ch1.name)
        assertEquals("https://cdn.in/live.m3u8?filter=a|b&token=xyz", ch1.streamUrl)
        assertTrue(ch1.httpHeaders.isEmpty())

        val ch2 = result.channels[1]
        assertEquals("https://cdn.in/live2.m3u8", ch2.streamUrl)
        assertEquals("https://example.com/watch?a=1&b=2", ch2.httpHeaders["Referer"])
        assertEquals("MyAgent%2F1.0", ch2.httpHeaders["User-Agent"])
        assertEquals(2, ch2.httpHeaders.size)
    }

    @Test
    fun parse_splitsMultiPipeHeaders_andPreservesHyphenatedPipeQueryParams() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="multi.pipe",MultiPipe
            https://cdn.in/live.m3u8|User-Agent=MyAgent|Referer=https://example.com
            #EXTINF:-1 tvg-id="query.hyphen",QueryHyphenPipe
            https://cdn.in/live.m3u8?filter=a|b-c=1&token=xyz
            #EXTINF:-1 tvg-id="query.plus.headers",QueryPipePlusHeaders
            https://cdn.in/live.m3u8?filter=a|b&token=xyz|Referer=https://example.com/p?x=1&y=2&X-Custom-Token=tok99
            #EXTINF:-1 tvg-id="query.hyphen.plus.multipipe",QueryHyphenPlusMultiPipe
            https://cdn.in/live.m3u8?filter=a|b-c=1&token=xyz|User-Agent=MyAgent|Referer=https://example.com
        """.trimIndent()

        val result = parser.parse(m3u.byteInputStream())
        assertEquals(4, result.channels.size)

        val ch0 = result.channels[0]
        assertEquals("https://cdn.in/live.m3u8", ch0.streamUrl)
        assertEquals(mapOf("User-Agent" to "MyAgent", "Referer" to "https://example.com"), ch0.httpHeaders)

        val ch1 = result.channels[1]
        assertEquals("https://cdn.in/live.m3u8?filter=a|b-c=1&token=xyz", ch1.streamUrl)
        assertTrue(ch1.httpHeaders.isEmpty())

        val ch2 = result.channels[2]
        assertEquals("https://cdn.in/live.m3u8?filter=a|b&token=xyz", ch2.streamUrl)
        assertEquals(
            mapOf("Referer" to "https://example.com/p?x=1&y=2", "X-Custom-Token" to "tok99"),
            ch2.httpHeaders
        )

        val ch3 = result.channels[3]
        assertEquals("https://cdn.in/live.m3u8?filter=a|b-c=1&token=xyz", ch3.streamUrl)
        assertEquals(mapOf("User-Agent" to "MyAgent", "Referer" to "https://example.com"), ch3.httpHeaders)
    }

    @Test
    fun parse_handlesCustomSingleWordHeaders_andPipesInsideHeaderValues() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="custom.amp",CustomAndStandard
            https://cdn.in/live.m3u8|CustomToken=abc123&User-Agent=Agent1
            #EXTINF:-1 tvg-id="custom.after.query",CustomWithStrongAfterQuery
            https://cdn.in/live.m3u8?token=xyz|CustomToken=abc123&User-Agent=Agent1
            #EXTINF:-1 tvg-id="pipe.in.referer",PipeInReferer
            https://cdn.in/live.m3u8|User-Agent=Agent1|Referer=https://example.com/a|b
            #EXTINF:-1 tvg-id="pipe.in.referer.middle",PipeInRefererFollowedByOrigin
            https://cdn.in/live.m3u8?filter=a|b&token=xyz|User-Agent=Agent1|Referer=https://example.com/a|b|Origin=https://example.com
            #EXTINF:-1 tvg-id="pipe.in.referer.query",PipeAndHyphenInRefererQuery
            https://cdn.in/live.m3u8|Referer=https://example.com/watch?filter=a|b-c=1|User-Agent=Agent1
        """.trimIndent()

        val result = parser.parse(m3u.byteInputStream())
        assertEquals(5, result.channels.size)

        val ch0 = result.channels[0]
        assertEquals("https://cdn.in/live.m3u8", ch0.streamUrl)
        assertEquals(mapOf("CustomToken" to "abc123", "User-Agent" to "Agent1"), ch0.httpHeaders)

        val ch1 = result.channels[1]
        assertEquals("https://cdn.in/live.m3u8?token=xyz", ch1.streamUrl)
        assertEquals(mapOf("CustomToken" to "abc123", "User-Agent" to "Agent1"), ch1.httpHeaders)

        val ch2 = result.channels[2]
        assertEquals("https://cdn.in/live.m3u8", ch2.streamUrl)
        assertEquals(mapOf("User-Agent" to "Agent1", "Referer" to "https://example.com/a|b"), ch2.httpHeaders)

        val ch3 = result.channels[3]
        assertEquals("https://cdn.in/live.m3u8?filter=a|b&token=xyz", ch3.streamUrl)
        assertEquals(
            mapOf(
                "User-Agent" to "Agent1",
                "Referer" to "https://example.com/a|b",
                "Origin" to "https://example.com"
            ),
            ch3.httpHeaders
        )

        val ch4 = result.channels[4]
        assertEquals("https://cdn.in/live.m3u8", ch4.streamUrl)
        assertEquals(
            mapOf("Referer" to "https://example.com/watch?filter=a|b-c=1", "User-Agent" to "Agent1"),
            ch4.httpHeaders
        )
    }

    @Test
    fun parse_stripsEmptyPipeHeaders_andPreservesLowercaseQueryParamsWithoutBreakingTitleCaseHeaders() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="empty.single",EmptySingle
            https://cdn.in/live.m3u8|User-Agent=
            #EXTINF:-1 tvg-id="empty.first",EmptyFirst
            https://cdn.in/live.m3u8|User-Agent=|Referer=https://example.com
            #EXTINF:-1 tvg-id="empty.second",EmptySecond
            https://cdn.in/live.m3u8|Referer=https://example.com/a|User-Agent=
            #EXTINF:-1 tvg-id="query.from",QueryWithFrom
            https://cdn.in/live.m3u8?filter=a|b=1&from=0
            #EXTINF:-1 tvg-id="query.lower.headers",QueryWithLowercaseHostRangeAccept
            https://cdn.in/live.m3u8?filter=a|b=1&host=1&range=0-10&accept=json
            #EXTINF:-1 tvg-id="query.titlecase.headers",QueryPlusTitleCaseHostAndRange
            https://cdn.in/live.m3u8?token=1|Host=cdn.example.com&Range=bytes=0-
        """.trimIndent()

        val result = parser.parse(m3u.byteInputStream())
        assertEquals(6, result.channels.size)

        val ch0 = result.channels[0]
        assertEquals("https://cdn.in/live.m3u8", ch0.streamUrl)
        assertTrue(ch0.httpHeaders.isEmpty())

        val ch1 = result.channels[1]
        assertEquals("https://cdn.in/live.m3u8", ch1.streamUrl)
        assertEquals(mapOf("Referer" to "https://example.com"), ch1.httpHeaders)

        val ch2 = result.channels[2]
        assertEquals("https://cdn.in/live.m3u8", ch2.streamUrl)
        assertEquals(mapOf("Referer" to "https://example.com/a"), ch2.httpHeaders)

        val ch3 = result.channels[3]
        assertEquals("https://cdn.in/live.m3u8?filter=a|b=1&from=0", ch3.streamUrl)
        assertTrue(ch3.httpHeaders.isEmpty())

        val ch4 = result.channels[4]
        assertEquals("https://cdn.in/live.m3u8?filter=a|b=1&host=1&range=0-10&accept=json", ch4.streamUrl)
        assertTrue(ch4.httpHeaders.isEmpty())

        val ch5 = result.channels[5]
        assertEquals("https://cdn.in/live.m3u8?token=1", ch5.streamUrl)
        assertEquals(mapOf("Host" to "cdn.example.com", "Range" to "bytes=0-"), ch5.httpHeaders)
    }

    @Test
    fun parse_detectsAdultAndLockedFlagsAcrossAllVariantsWithoutElvisShortCircuit() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="ch.locked" locked="1",Locked Flag
            https://cdn.in/locked.m3u8
            #EXTINF:-1 tvg-id="ch.is_locked" is_locked="true",Snake IsLocked
            https://cdn.in/is_locked.m3u8
            #EXTINF:-1 tvg-id="ch.isLocked" isLocked="1",Camel IsLocked
            https://cdn.in/isLocked.m3u8
            #EXTINF:-1 tvg-id="ch.is-adult" is-adult="yes",Kebab IsAdult
            https://cdn.in/is_adult.m3u8
            #EXTINF:-1 tvg-id="ch.mixed" censored="0" is_locked="1",CensoredFalseLockedTrue
            https://cdn.in/mixed.m3u8
            #EXTINF:-1 tvg-id="ch.open" censored="0" adult="false" is_locked="0",AllFalsy
            https://cdn.in/open.m3u8
        """.trimIndent()

        val result = parser.parse(m3u.byteInputStream())
        assertEquals(6, result.channels.size)
        assertTrue(result.channels[0].isAdultOrLocked)
        assertTrue(result.channels[1].isAdultOrLocked)
        assertTrue(result.channels[2].isAdultOrLocked)
        assertTrue(result.channels[3].isAdultOrLocked)
        assertTrue(result.channels[4].isAdultOrLocked)
        assertFalse(result.channels[5].isAdultOrLocked)
    }
}
