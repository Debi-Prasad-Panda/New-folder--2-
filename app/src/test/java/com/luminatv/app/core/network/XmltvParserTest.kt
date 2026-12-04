package com.luminatv.app.core.network

import android.app.Application
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class XmltvParserTest {

    private val parser = XmltvParser()

    @Test
    fun parse_normalizesTimezoneOffsetsIncludingIstToExactUtcEpochMillis() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
              <channel id="star.plus.in">
                <display-name>Star Plus</display-name>
              </channel>
              <programme start="20261201183000 +0530" stop="20261201193000 +0530" channel="star.plus.in">
                <title lang="en">Evening Drama</title>
              </programme>
              <programme start="20261201130000 +0000" stop="20261201140000 Z" channel="bbc.uk">
                <title>World News</title>
              </programme>
              <programme start="20261201100000 -0330" stop="20261201110000 -03:30" channel="nf.ca">
                <title>Morning Show</title>
              </programme>
              <programme start="2026-12-01T18:30:00+05:30" stop="2026-12-01T14:00:00Z" channel="iso.in">
                <title>ISO Program</title>
              </programme>
            </tv>
        """.trimIndent()

        val programs = parser.parse(xml.byteInputStream())
        assertEquals(4, programs.size)

        // 18:30 +05:30 == 13:00Z
        assertEquals(
            Instant.parse("2026-12-01T13:00:00Z").toEpochMilli(),
            programs[0].startTimeEpochMs
        )
        assertEquals(
            Instant.parse("2026-12-01T14:00:00Z").toEpochMilli(),
            programs[0].endTimeEpochMs
        )

        // +0000 and Z
        assertEquals(
            Instant.parse("2026-12-01T13:00:00Z").toEpochMilli(),
            programs[1].startTimeEpochMs
        )
        assertEquals(
            Instant.parse("2026-12-01T14:00:00Z").toEpochMilli(),
            programs[1].endTimeEpochMs
        )

        // 10:00 -03:30 == 13:30Z; 11:00 -03:30 == 14:30Z
        assertEquals(
            Instant.parse("2026-12-01T13:30:00Z").toEpochMilli(),
            programs[2].startTimeEpochMs
        )
        assertEquals(
            Instant.parse("2026-12-01T14:30:00Z").toEpochMilli(),
            programs[2].endTimeEpochMs
        )

        // ISO-8601
        assertEquals(
            Instant.parse("2026-12-01T13:00:00Z").toEpochMilli(),
            programs[3].startTimeEpochMs
        )
        assertEquals(
            Instant.parse("2026-12-01T14:00:00Z").toEpochMilli(),
            programs[3].endTimeEpochMs
        )
    }

    @Test
    fun parse_extractsMetadataAndSkipsNestedUnknownSubtreesWithoutClobbering() {
        val xml = """
            <tv>
              <programme start="20261201130000" stop="202612011430" channel="ind.cricket">
                <title lang="hi">क्रिकेट लाइव</title>
                <title lang="en">India vs Australia Live</title>
                <desc>Live ODI coverage from Mumbai.</desc>
                <category>Sports</category>
                <icon src="https://img.example.in/cricket.png"/>
                <credits>
                  <title>Nested Should Not Overwrite</title>
                  <actor>Player A</actor>
                </credits>
                <rating system="CBFC">
                  <value>U</value>
                  <icon src="https://img.example.in/cbfc.png"/>
                </rating>
              </programme>
            </tv>
        """.trimIndent()

        val programs = parser.parse(xml.byteInputStream())
        assertEquals(1, programs.size)
        val p = programs[0]
        assertEquals("ind.cricket", p.epgChannelId)
        assertEquals("India vs Australia Live", p.title)
        assertEquals("Live ODI coverage from Mumbai.", p.description)
        assertEquals("Sports", p.category)
        assertEquals("https://img.example.in/cricket.png", p.iconUrl)
        assertEquals(
            Instant.parse("2026-12-01T13:00:00Z").toEpochMilli(),
            p.startTimeEpochMs
        )
        assertEquals(
            Instant.parse("2026-12-01T14:30:00Z").toEpochMilli(),
            p.endTimeEpochMs
        )
    }

    @Test
    fun parse_skipsMalformedProgrammesWithoutAborting() {
        val xml = """
            <tv>
              <programme start="20261201130000 +0530" stop="20261201140000 +0530" channel="">
                <title>Missing Channel</title>
              </programme>
              <programme start="bad-date" stop="20261201140000 +0530" channel="ch1">
                <title>Bad Start</title>
              </programme>
              <programme start="20261201140000 +0530" stop="20261201140000 +0530" channel="ch1">
                <title>Zero Duration</title>
              </programme>
              <programme start="20261201150000 +0530" stop="20261201140000 +0530" channel="ch1">
                <title>Negative Duration</title>
              </programme>
              <programme start="20261201130000 +0530" stop="20261201140000 +0530" channel="ch1">
                <title>   </title>
              </programme>
              <programme start="20261201140000 +0530" stop="20261201150000 +0530" channel="ch1">
                <title>Valid Show</title>
              </programme>
            </tv>
        """.trimIndent()

        val programs = parser.parse(xml.byteInputStream())
        assertEquals(1, programs.size)
        assertEquals("Valid Show", programs[0].title)
        assertNull(programs[0].description)
    }

    @Test
    fun parse_emptyTvReturnsEmptyList_andBrokenXmlThrowsPlaylistParseException() {
        val emptyPrograms = parser.parse("<tv/>".byteInputStream())
        assertTrue(emptyPrograms.isEmpty())

        try {
            parser.parse("<tv><programme><title>Broken & Unescaped <<></tv>".byteInputStream())
            fail("Expected PlaylistParseException on malformed XML")
        } catch (expected: PlaylistParseException) {
            assertTrue(expected.message.orEmpty().contains("XMLTV"))
        }
    }

    @Test
    fun parse_handles5000ProgrammesCleanly() {
        val count = 5_000
        val sb = StringBuilder(count * 120)
        sb.append("<tv>")
        for (i in 0 until count) {
            sb.append("<programme start=\"20261201183000 +0530\" stop=\"20261201193000 +0530\" channel=\"ch.$i\">")
            sb.append("<title>Show $i</title></programme>")
        }
        sb.append("</tv>")

        val programs = parser.parse(sb.toString().byteInputStream())
        assertEquals(count, programs.size)
        assertEquals("Show 0", programs.first().title)
        assertEquals("Show 4999", programs.last().title)
    }

    @Test
    fun parse_prefersRegionalEnglishTags_andCollectsNestedInlineTagText() {
        val xml = """
            <tv>
              <programme start="20261201183000 +0530" stop="20261201193000 +0530" channel="news.in">
                <title lang="hi">समाचार</title>
                <title lang="en-IN">Evening <b>News</b> India</title>
                <desc>Watch <i>Live</i> <b>Bulletin</b> now.</desc>
              </programme>
              <programme start="20261201193000 +0530" stop="20261201203000 +0530" channel="doc.in">
                <title lang="fr">Documentaire</title>
                <title lang="eng">Wildlife <b>Special</b></title>
              </programme>
            </tv>
        """.trimIndent()

        val programs = parser.parse(xml.byteInputStream())
        assertEquals(2, programs.size)
        assertEquals("Evening News India", programs[0].title)
        assertEquals("Watch Live Bulletin now.", programs[0].description)
        assertEquals("Wildlife Special", programs[1].title)
    }
}
