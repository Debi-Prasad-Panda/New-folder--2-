package com.luminatv.app.data.classifier

import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.RawChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NormalizersTest {

    private val countryNormalizer = CountryNormalizer()
    private val categoryNormalizer = CategoryNormalizer()
    private val qualityNormalizer = QualityNormalizer()

    @Test
    fun countryNormalizer_normalizesHintsPrefixesTldsAndIndianLanguages() {
        assertEquals(
            "IN",
            countryNormalizer.normalize(
                RawChannel(name = "Aaj Tak", streamUrl = "https://x/1", countryHint = "ind"),
                setOf(LanguageCode.HINDI)
            )
        )
        assertEquals(
            "IN",
            countryNormalizer.normalize(
                RawChannel(name = "DD", streamUrl = "https://x/2", countryHint = "India"),
                emptySet()
            )
        )
        assertEquals(
            "GB",
            countryNormalizer.normalize(
                RawChannel(name = "BBC", streamUrl = "https://x/3", countryHint = "UK"),
                setOf(LanguageCode.ENGLISH)
            )
        )
        assertEquals(
            "GB",
            countryNormalizer.normalize(
                RawChannel(name = "ITV", streamUrl = "https://x/4", countryHint = "GBR"),
                setOf(LanguageCode.ENGLISH)
            )
        )
        assertEquals(
            "INTL",
            countryNormalizer.normalize(
                RawChannel(name = "Doc", streamUrl = "https://x/5", countryHint = "INTL"),
                setOf(LanguageCode.ENGLISH)
            )
        )
        assertEquals(
            "IN",
            countryNormalizer.normalize(
                RawChannel(name = "Maa", streamUrl = "https://x/6", category = "Tollywood"),
                setOf(LanguageCode.TELUGU)
            )
        )
        assertEquals(
            "JP",
            countryNormalizer.normalize(
                RawChannel(
                    name = "NHK World",
                    streamUrl = "https://x/7",
                    category = "Global News",
                    epgChannelId = "nhkworld.jp"
                ),
                setOf(LanguageCode.JAPANESE)
            )
        )
        assertEquals(
            "",
            countryNormalizer.normalize(
                RawChannel(name = "Test Feed", streamUrl = "https://x/8", category = "Misc"),
                setOf(LanguageCode.UNSPECIFIED)
            )
        )

        assertEquals("India", countryNormalizer.displayName("IN"))
        assertEquals("United Kingdom", countryNormalizer.displayName("GB"))
        assertEquals("United States", countryNormalizer.displayName("US"))
        assertEquals("International", countryNormalizer.displayName("INTL"))
        assertTrue(countryNormalizer.isIndia("in"))

        // English categories starting with "In " or hyphen/slash/colon "In-" compounds must NOT be misclassified as India ("IN")
        listOf(
            "In-Depth", "In-House", "In-Store", "In-Flight", "In-Person", "In-Depth News",
            "In/Out", "In:Sight", "in-depth", "in/out",
            "In Focus", "In Concert", "In House", "In the News", "In Depth",
            "in focus", "in depth", "in news", "in",
            "Indian", "Indian Movies", "Indiana", "Indiana News", "Indonesia", "Indonesia TV"
        ).forEach { cat ->
            assertEquals(
                "Unexpected country match for category='$cat'",
                "",
                countryNormalizer.normalize(
                    RawChannel(name = "Show", streamUrl = "https://x/en", category = cat),
                    setOf(LanguageCode.UNSPECIFIED)
                )
            )
        }

        // Valid India category prefixes (including standalone "IN" and delimiter-only "IN:" / "in:") must resolve to "IN"
        listOf(
            "IN", "IN:", "IN-", "IN|", "IN/", "in:",
            "IN: News", "in: news", "IN-Movies", "IN - Sports", "in - sports",
            "IN|Hindi", "IN News", "IN Sports", "India", "India - News", "India News"
        ).forEach { cat ->
            assertEquals(
                "Expected IN for category='$cat'",
                "IN",
                countryNormalizer.normalize(
                    RawChannel(name = "Show", streamUrl = "https://x/in", category = cat),
                    setOf(LanguageCode.UNSPECIFIED)
                )
            )
        }
    }

    @Test
    fun categoryNormalizer_mapsIndiaSpotlightBucketsAdultAndCustomGroups() {
        assertEquals("Cricket & Sports", categoryNormalizer.normalize("India - Cricket & Sports"))
        assertEquals("News", categoryNormalizer.normalize("Bangla News"))
        assertEquals("Movies", categoryNormalizer.normalize("Kollywood Movies"))
        assertEquals("Kids", categoryNormalizer.normalize("Kids & Cartoons"))
        assertEquals("Music", categoryNormalizer.normalize("Bollywood Music Hits"))
        assertEquals("Devotional", categoryNormalizer.normalize("Bhakti & Devotional"))
        assertEquals("Documentary", categoryNormalizer.normalize("Global Documentary"))
        assertEquals("Entertainment", categoryNormalizer.normalize("India Entertainment"))
        assertEquals("Adult", categoryNormalizer.normalize("Locked / Adult 18+", isAdultOrLocked = true))
        assertEquals("Adult", categoryNormalizer.normalize("Adult 18+"))
        assertEquals("General", categoryNormalizer.normalize("Misc"))
        assertEquals("Shopping", categoryNormalizer.normalize("shopping"))

        // Country prefix stripping positives (never returning empty string)
        assertEquals("Movies", categoryNormalizer.normalize("IN-Movies"))
        assertEquals("Cricket & Sports", categoryNormalizer.normalize("IN - Sports"))
        assertEquals("News", categoryNormalizer.normalize("IN|Hindi", channelName = "Aaj Tak News"))
        assertEquals("General", categoryNormalizer.normalize("IN|Hindi", channelName = "Star Gold"))
        assertEquals("News", categoryNormalizer.normalize("IN News"))
        assertEquals("Cooking", categoryNormalizer.normalize("IN Cooking"))
        assertEquals("News", categoryNormalizer.normalize("in: news"))
        assertEquals("Cooking", categoryNormalizer.normalize("in: cooking"))
        listOf("IN", "IN:", "IN-", "India - ").forEach { emptyAfterStrip ->
            assertEquals(
                "Expected General fallback for '$emptyAfterStrip'",
                "General",
                categoryNormalizer.normalize(emptyAfterStrip, channelName = "Sony Max")
            )
            assertEquals(
                "Expected spotlight fallback for '$emptyAfterStrip'",
                "Cricket & Sports",
                categoryNormalizer.normalize(emptyAfterStrip, channelName = "Star Sports 1")
            )
        }
        assertEquals("Cricket & Sports", categoryNormalizer.normalize("UK: Sports"))
        assertEquals("News", categoryNormalizer.normalize("US - News"))
        assertEquals("Cooking", categoryNormalizer.normalize("us: cooking"))

        // Non-country English prefixes must NOT be stripped
        listOf(
            "In-Depth", "In-House", "In-Store", "In-Flight", "In-Person",
            "In/Out", "In:Sight", "In Focus", "Us/Them", "Indian Culture"
        ).forEach { nonPrefix ->
            assertEquals(
                "Prefix unexpectedly stripped for '$nonPrefix'",
                nonPrefix,
                categoryNormalizer.normalize(nonPrefix)
            )
        }
    }

    @Test
    fun languageResolverAndCountryNormalizer_cascadeAccuratelyWithoutTrapLeaks() {
        val resolver = DefaultLanguageResolver()

        listOf("Test [PA-GE]", "Test [TE-ST]", "Test [TA-LK]", "Test [HI-GH]", "Test [GU-RU]").forEach { name ->
            val raw = RawChannel(name = name, streamUrl = "https://x/trap")
            val resolved = resolver.resolve(raw)
            assertEquals(setOf(LanguageCode.UNSPECIFIED), resolved.languages)
            assertEquals("", countryNormalizer.normalize(raw, resolved.languages))
        }

        val odiaRaw = RawChannel(name = "Feed [or-IN]", streamUrl = "https://x/or")
        val odiaResolved = resolver.resolve(odiaRaw)
        assertEquals(setOf(LanguageCode.ODIA), odiaResolved.languages)
        assertEquals("IN", countryNormalizer.normalize(odiaRaw, odiaResolved.languages))

        val assameseRaw = RawChannel(name = "Feed [as-IN]", streamUrl = "https://x/as")
        val assameseResolved = resolver.resolve(assameseRaw)
        assertEquals(setOf(LanguageCode.ASSAMESE), assameseResolved.languages)
        assertEquals("IN", countryNormalizer.normalize(assameseRaw, assameseResolved.languages))
    }

    @Test
    fun qualityNormalizer_extractsTierHevcAnd60Fps() {
        val uhd = qualityNormalizer.normalize("4K UHD HEVC 60fps", "Star Sports 4K")
        assertEquals(QualityTier.UHD_4K, uhd.tier)
        assertTrue(uhd.isHevc)
        assertTrue(uhd.is60Fps)

        val fhd = qualityNormalizer.normalize("1080p FHD", "Sony Max")
        assertEquals(QualityTier.FHD_1080P, fhd.tier)
        assertFalse(fhd.isHevc)

        val hd = qualityNormalizer.normalize(null, "News (HD)")
        assertEquals(QualityTier.HD_720P, hd.tier)

        val sd = qualityNormalizer.normalize("SD", "Classic")
        assertEquals(QualityTier.SD, sd.tier)

        val sd480 = qualityNormalizer.normalize("480p", "Classic")
        assertEquals(QualityTier.SD, sd480.tier)

        val codecOnly = qualityNormalizer.normalize(null, "Star Sports 1 Dual [HEVC] [60fps]")
        assertEquals(QualityTier.UNKNOWN, codecOnly.tier)
        assertTrue(codecOnly.isHevc)
        assertTrue(codecOnly.is60Fps)

        val plain = qualityNormalizer.normalize(null, "Plain Channel")
        assertEquals(QualityTier.UNKNOWN, plain.tier)
        assertFalse(plain.isHevc)
        assertFalse(plain.is60Fps)

        val compoundCases = listOf(
            "1080p60" to QualityTier.FHD_1080P,
            "1080p60fps" to QualityTier.FHD_1080P,
            "720p60" to QualityTier.HD_720P,
            "720p60fps" to QualityTier.HD_720P,
            "4K60" to QualityTier.UHD_4K,
            "4K60fps" to QualityTier.UHD_4K,
            "UHD60" to QualityTier.UHD_4K,
            "2160p60" to QualityTier.UHD_4K,
            "Ultra HD60" to QualityTier.UHD_4K,
            "Ultra HD60fps" to QualityTier.UHD_4K,
            "UltraHD60" to QualityTier.UHD_4K,
            "UltraHD60fps" to QualityTier.UHD_4K,
            "Ultra HD 60fps" to QualityTier.UHD_4K
        )
        compoundCases.forEach { (token, expectedTier) ->
            val res = qualityNormalizer.normalize(token, "Sports $token")
            assertEquals("Tier mismatch for $token", expectedTier, res.tier)
            assertTrue("Expected is60Fps=true for $token", res.is60Fps)
        }

        val ultraHdPlain = qualityNormalizer.normalize("Ultra HD", "Sports Ultra HD")
        assertEquals(QualityTier.UHD_4K, ultraHdPlain.tier)
        assertFalse(ultraHdPlain.is60Fps)

        listOf("Ultra HDR", "Ultra HD10", "Ultra HD600").forEach { nonFpsUltra ->
            val res = qualityNormalizer.normalize(nonFpsUltra, "Channel $nonFpsUltra")
            assertEquals("Tier mismatch for $nonFpsUltra", QualityTier.UNKNOWN, res.tier)
            assertFalse("Expected is60Fps=false for $nonFpsUltra", res.is60Fps)
        }

        val hdr = qualityNormalizer.normalize("HDR", "Channel HDR")
        assertEquals(QualityTier.UNKNOWN, hdr.tier)
        assertFalse(hdr.is60Fps)

        val hdr10 = qualityNormalizer.normalize("HDR10", "Channel HDR10")
        assertEquals(QualityTier.UNKNOWN, hdr10.tier)
        assertFalse(hdr10.is60Fps)

        val h265 = qualityNormalizer.normalize("H.265", "Channel H.265")
        assertEquals(QualityTier.UNKNOWN, h265.tier)
        assertTrue(h265.isHevc)
        assertFalse(h265.is60Fps)

        val fps600 = qualityNormalizer.normalize("600fps", "Channel 600fps")
        assertEquals(QualityTier.UNKNOWN, fps600.tier)
        assertFalse(fps600.is60Fps)

        val sd360 = qualityNormalizer.normalize("360p", "Channel 360p")
        assertEquals(QualityTier.SD, sd360.tier)
        assertFalse(sd360.is60Fps)

        // Hyphenated Ultra-HD and Full-HD variants
        val ultraHyphenPlain = qualityNormalizer.normalize("Ultra-HD", "Sports Ultra-HD")
        assertEquals(QualityTier.UHD_4K, ultraHyphenPlain.tier)
        assertFalse(ultraHyphenPlain.is60Fps)

        val ultraHyphenHevc = qualityNormalizer.normalize("ULTRA-HD HEVC", "Sports ULTRA-HD HEVC")
        assertEquals(QualityTier.UHD_4K, ultraHyphenHevc.tier)
        assertTrue(ultraHyphenHevc.isHevc)
        assertFalse(ultraHyphenHevc.is60Fps)

        listOf("Ultra-HD 60fps", "Ultra-HD60", "Ultra-HD60fps").forEach { token ->
            val res = qualityNormalizer.normalize(token, "Sports $token")
            assertEquals("Tier mismatch for $token", QualityTier.UHD_4K, res.tier)
            assertTrue("Expected is60Fps=true for $token", res.is60Fps)
        }

        val fullHyphenPlain = qualityNormalizer.normalize("Full-HD", "Movies Full-HD")
        assertEquals(QualityTier.FHD_1080P, fullHyphenPlain.tier)
        assertFalse(fullHyphenPlain.is60Fps)

        listOf("Full-HD 60fps", "Full-HD60", "Full-HD60fps").forEach { token ->
            val res = qualityNormalizer.normalize(token, "Movies $token")
            assertEquals("Tier mismatch for $token", QualityTier.FHD_1080P, res.tier)
            assertTrue("Expected is60Fps=true for $token", res.is60Fps)
        }

        listOf("Full-HD10", "Ultra-HDR", "Ultra-HD10", "Ultra-HD600").forEach { negToken ->
            val res = qualityNormalizer.normalize(negToken, "Channel $negToken")
            assertEquals("Expected UNKNOWN for $negToken", QualityTier.UNKNOWN, res.tier)
            assertFalse("Expected is60Fps=false for $negToken", res.is60Fps)
        }
    }
}
