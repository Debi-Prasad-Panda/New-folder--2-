package com.luminatv.app.data.classifier

import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageResolutionSource
import com.luminatv.app.core.model.RawChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageResolverTest {

    private val resolver: LanguageResolver = DefaultLanguageResolver()

    private fun channel(
        name: String,
        category: String? = null,
        languageHint: String? = null
    ) = RawChannel(
        externalId = "id-${name.hashCode()}",
        name = name,
        streamUrl = "https://stream.example.in/live/ch.m3u8",
        category = category,
        languageHint = languageHint
    )

    @Test
    fun stage1_explicitMetadata_handlesMultiLanguageBcp47AndAliases() {
        val multi = resolver.resolve(channel("Star Sports 1", languageHint = "hin,eng"))
        assertEquals(setOf(LanguageCode.HINDI, LanguageCode.ENGLISH), multi.languages)
        assertEquals(LanguageResolutionSource.EXPLICIT, multi.source)

        val slash = resolver.resolve(channel("Dual Feed", languageHint = "Hindi / English"))
        assertEquals(setOf(LanguageCode.HINDI, LanguageCode.ENGLISH), slash.languages)
        assertEquals(LanguageResolutionSource.EXPLICIT, slash.source)

        val pipeSemiAmpPlus = listOf("hi|en", "hi;en", "Hindi & English", "hi+en")
        pipeSemiAmpPlus.forEach { hint ->
            val res = resolver.resolve(channel("Feed $hint", languageHint = hint))
            assertEquals(setOf(LanguageCode.HINDI, LanguageCode.ENGLISH), res.languages)
            assertEquals(LanguageResolutionSource.EXPLICIT, res.source)
        }

        assertEquals(
            setOf(LanguageCode.HINDI),
            resolver.resolve(channel("Feed", languageHint = "hi-IN")).languages
        )
        assertEquals(
            setOf(LanguageCode.ENGLISH),
            resolver.resolve(channel("Feed", languageHint = "en-US")).languages
        )
        assertEquals(
            setOf(LanguageCode.TAMIL),
            resolver.resolve(channel("Feed", languageHint = "ta_IN")).languages
        )
        assertEquals(
            setOf(LanguageCode.PUNJABI),
            resolver.resolve(channel("Feed", languageHint = "pa-Guru-IN")).languages
        )

        listOf("ory", "oriya", "odia").forEach { odiaHint ->
            assertEquals(
                setOf(LanguageCode.ODIA),
                resolver.resolve(channel("Feed", languageHint = odiaHint)).languages
            )
        }
        assertEquals(
            setOf(LanguageCode.BENGALI),
            resolver.resolve(channel("Feed", languageHint = "bangla")).languages
        )
        assertEquals(
            setOf(LanguageCode.PUNJABI),
            resolver.resolve(channel("Feed", languageHint = "panjabi")).languages
        )
        assertEquals(
            setOf(LanguageCode.CHINESE),
            resolver.resolve(channel("Feed", languageHint = "mandarin")).languages
        )

        val wrappedHindi = resolver.resolve(channel("Feed", languageHint = "(Hindi)"))
        assertEquals(setOf(LanguageCode.HINDI), wrappedHindi.languages)
        assertEquals(LanguageResolutionSource.EXPLICIT, wrappedHindi.source)

        val englishUk = resolver.resolve(channel("Feed", languageHint = "English [UK]"))
        assertEquals(setOf(LanguageCode.ENGLISH), englishUk.languages)
        assertEquals(LanguageResolutionSource.EXPLICIT, englishUk.source)

        val chineseSimplified = resolver.resolve(channel("Feed", languageHint = "Chinese (Simplified)"))
        assertEquals(setOf(LanguageCode.CHINESE), chineseSimplified.languages)
        assertEquals(LanguageResolutionSource.EXPLICIT, chineseSimplified.source)

        val wrappedHindiRegion = resolver.resolve(channel("Feed", languageHint = "(Hindi) [IN]"))
        assertEquals(setOf(LanguageCode.HINDI), wrappedHindiRegion.languages)
        assertEquals(LanguageResolutionSource.EXPLICIT, wrappedHindiRegion.source)

        val hindiOrEnglish = resolver.resolve(channel("Feed", languageHint = "Hindi or English"))
        assertEquals(setOf(LanguageCode.HINDI, LanguageCode.ENGLISH), hindiOrEnglish.languages)
        assertEquals(LanguageResolutionSource.EXPLICIT, hindiOrEnglish.source)

        val hindiAndEnglish = resolver.resolve(channel("Feed", languageHint = "Hindi and English"))
        assertEquals(setOf(LanguageCode.HINDI, LanguageCode.ENGLISH), hindiAndEnglish.languages)
        assertEquals(LanguageResolutionSource.EXPLICIT, hindiAndEnglish.source)

        val stage1CompoundCases = listOf(
            "(Hindi or English) [IN]" to setOf(LanguageCode.HINDI, LanguageCode.ENGLISH),
            "(Hindi/English) [IN]" to setOf(LanguageCode.HINDI, LanguageCode.ENGLISH),
            "[Hindi, English] (IN)" to setOf(LanguageCode.HINDI, LanguageCode.ENGLISH),
            "[hin/eng] (IN)" to setOf(LanguageCode.HINDI, LanguageCode.ENGLISH),
            "Hindi, (Tamil / Telugu)" to setOf(LanguageCode.HINDI, LanguageCode.TAMIL, LanguageCode.TELUGU),
            "(Hindi) + (English) [IN]" to setOf(LanguageCode.HINDI, LanguageCode.ENGLISH),
            "Hindi (or) English" to setOf(LanguageCode.HINDI, LanguageCode.ENGLISH),
            "Hindi (and) English" to setOf(LanguageCode.HINDI, LanguageCode.ENGLISH),
            "((Hindi) or (English)) [IN]" to setOf(LanguageCode.HINDI, LanguageCode.ENGLISH),
            "(Hindi) [IN] or (English) [US]" to setOf(LanguageCode.HINDI, LanguageCode.ENGLISH),
            "English (UK) / Hindi (IN)" to setOf(LanguageCode.ENGLISH, LanguageCode.HINDI),
            "Hindi (India (IN))" to setOf(LanguageCode.HINDI),
            "Hindi [IN] (Dubbed)" to setOf(LanguageCode.HINDI),
            "((Hindi))" to setOf(LanguageCode.HINDI),
            "or-IN" to setOf(LanguageCode.ODIA)
        )
        stage1CompoundCases.forEach { (hint, expected) ->
            val res = resolver.resolve(channel("Unknown Feed", languageHint = hint))
            assertEquals("Failed for languageHint=$hint", expected, res.languages)
            assertEquals("Wrong source for languageHint=$hint", LanguageResolutionSource.EXPLICIT, res.source)
        }

        // "und", malformed brackets, conjunction-only, and country-only hints fall through to UNSPECIFIED
        listOf("und", "(und)", "xyz,, ; unknown_lang", "(()", "Hindi (", "Hindi )", ")(", "(or)", "or", "and", "[IN]")
            .forEach { unspecHint ->
                val res = resolver.resolve(channel("Unknown Feed 99", languageHint = unspecHint))
                assertEquals(
                    "Unexpected match for languageHint=$unspecHint",
                    setOf(LanguageCode.UNSPECIFIED),
                    res.languages
                )
                assertEquals(
                    "Unexpected source for languageHint=$unspecHint",
                    LanguageResolutionSource.UNSPECIFIED,
                    res.source
                )
            }
    }

    @Test
    fun stage2_groupTitle_resolvesLanguageAndCinemaTokensWithoutShortIsoFalsePositives() {
        val groupCases = listOf(
            "India - Hindi" to LanguageCode.HINDI,
            "IN: Telugu" to LanguageCode.TELUGU,
            "Kollywood Movies" to LanguageCode.TAMIL,
            "Tollywood" to LanguageCode.TELUGU,
            "Mollywood" to LanguageCode.MALAYALAM,
            "Sandalwood" to LanguageCode.KANNADA,
            "Bangla News" to LanguageCode.BENGALI,
            "Odia Entertainment" to LanguageCode.ODIA
        )
        groupCases.forEach { (group, expected) ->
            val result = resolver.resolve(channel("Generic Stream", category = group))
            assertEquals("Failed for group=$group", setOf(expected), result.languages)
            assertEquals("Wrong source for group=$group", LanguageResolutionSource.GROUP, result.source)
        }

        // Must NOT match 2-letter tokens like uk/it/or/as or TitleCase/non-ISO bracket tags in group titles
        listOf("UK News", "IT & Tech", "News or Info", "As Seen on TV").forEach { trapGroup ->
            val result = resolver.resolve(channel("Generic Feed", category = trapGroup))
            assertEquals(
                "False positive for group=$trapGroup -> ${result.languages}",
                setOf(LanguageCode.UNSPECIFIED),
                result.languages
            )
            assertEquals(LanguageResolutionSource.UNSPECIFIED, result.source)
        }

        val bcp47GroupCases = listOf(
            "India [hi-IN]" to setOf(LanguageCode.HINDI),
            "World (en-US)" to setOf(LanguageCode.ENGLISH),
            "South [ta_IN]" to setOf(LanguageCode.TAMIL),
            "North [pa-Guru-IN]" to setOf(LanguageCode.PUNJABI),
            "India [HI-IN]" to setOf(LanguageCode.HINDI),
            "India [hi-in]" to setOf(LanguageCode.HINDI),
            "News [EN-US]" to setOf(LanguageCode.ENGLISH),
            "Asia [zh-Hans]" to setOf(LanguageCode.CHINESE),
            "Asia [zh-Hant]" to setOf(LanguageCode.CHINESE),
            "LatAm [es-419]" to setOf(LanguageCode.SPANISH),
            "UK [en-UK]" to setOf(LanguageCode.ENGLISH),
            "India [or-IN]" to setOf(LanguageCode.ODIA),
            "India (or-IN)" to setOf(LanguageCode.ODIA),
            "India [OR-IN]" to setOf(LanguageCode.ODIA),
            "India [or-in]" to setOf(LanguageCode.ODIA),
            "India [ory-IN]" to setOf(LanguageCode.ODIA),
            "India [as-IN]" to setOf(LanguageCode.ASSAMESE),
            "India (as-IN)" to setOf(LanguageCode.ASSAMESE),
            "India [AS-IN]" to setOf(LanguageCode.ASSAMESE),
            "India [as-in]" to setOf(LanguageCode.ASSAMESE),
            "Europe [it-IT]" to setOf(LanguageCode.ITALIAN),
            "Asia [id-ID]" to setOf(LanguageCode.INDONESIAN),
            "Asia [ms-MY]" to setOf(LanguageCode.MALAY),
            "Europe [uk-UA]" to setOf(LanguageCode.UKRAINIAN),
            "India [pa-IN]" to setOf(LanguageCode.PUNJABI),
            "Asia [ta-LK]" to setOf(LanguageCode.TAMIL),
            "Asia [fa-IR]" to setOf(LanguageCode.PERSIAN),
            "Asia [si-LK]" to setOf(LanguageCode.SINHALA),
            "Europe [ru-BY]" to setOf(LanguageCode.RUSSIAN),
            "Europe [de-LI]" to setOf(LanguageCode.GERMAN),
            "Europe [it-CH]" to setOf(LanguageCode.ITALIAN),
            "Asia [ZH-HANS]" to setOf(LanguageCode.CHINESE),
            "Asia [zh-hans]" to setOf(LanguageCode.CHINESE),
            "India [PA-GURU-IN]" to setOf(LanguageCode.PUNJABI),
            "LatAm [ES-419]" to setOf(LanguageCode.SPANISH),
            "UK [EN-UK]" to setOf(LanguageCode.ENGLISH),
            "India [TA-IN]" to setOf(LanguageCode.TAMIL),
            "India [TE-IN]" to setOf(LanguageCode.TELUGU),
            "India [ML-IN]" to setOf(LanguageCode.MALAYALAM),
            "India [KN-IN]" to setOf(LanguageCode.KANNADA),
            "India [BN-IN]" to setOf(LanguageCode.BENGALI),
            "Asia [BN-BD]" to setOf(LanguageCode.BENGALI),
            "India [MR-IN]" to setOf(LanguageCode.MARATHI),
            "India [GU-IN]" to setOf(LanguageCode.GUJARATI),
            "Asia [UR-PK]" to setOf(LanguageCode.URDU),
            "Dual (Hindi / English)" to setOf(LanguageCode.HINDI, LanguageCode.ENGLISH)
        )
        bcp47GroupCases.forEach { (group, expected) ->
            val result = resolver.resolve(channel("Generic Feed", category = group))
            assertEquals("Failed for BCP-47 group=$group", expected, result.languages)
            assertEquals("Wrong source for BCP-47 group=$group", LanguageResolutionSource.GROUP, result.source)
        }

        val negativeBracketedGroups = listOf(
            "Music (Hi-Fi)",
            "Music [HI-FI]",
            "Music [hi-fi]",
            "Channel [Hi-Tech]",
            "Comedy [Mr-Bean]",
            "Sci-Fi (Si-Fi)",
            "Co-op [Ko-Op]",
            "Channel [En-Core]",
            "Travel [Vi-Va]",
            "Channel [Hi-In]",
            "Audio [Hi-Res]",
            "Channel [En-Route]",
            "Channel [hi-tech]",
            "Channel [HI-TECH]",
            "Channel [ko-op]",
            "Channel [hi-HD]",
            "Show [TV-18]",
            "News [uk]",
            "Feed [in]",
            "Show (or)",
            "Show (as)",
            "Channel [as-TV]",
            "Channel [or-HD]",
            "Channel [HI-TV]",
            "Channel [hi-tv]",
            "Channel [hi-TV]",
            "Channel [EN-TV]",
            "Channel [MR-TV]",
            "Channel [TE-CH]",
            "Channel [NE-WS]",
            "Feed [und-IN]",
            "Feed [UND-IN]",
            "News [it]",
            "News [id]",
            "News [ms]",
            "Channel [PA-GE]",
            "Channel [FA-ST]",
            "Channel [FR-EE]",
            "Channel [TE-ST]",
            "Channel [te-st]",
            "Channel [PL-US]",
            "Channel [TA-LK]",
            "Channel [ta-lk]",
            "Channel [TE-AM]",
            "Channel [HI-GH]",
            "Channel [DE-MO]",
            "Channel [GU-RU]",
            "Channel [SI-DE]",
            "Channel [VI-SA]",
            "Channel [HI-RE]",
            "Channel [HI-VE]",
            "Channel [TA-PE]",
            "Channel [TA-SK]",
            "Channel [KN-EE]",
            "Channel [PA-IR]",
            "Channel [PA-SS]",
            "Channel [PA-ST]",
            "Channel [UR-GE]",
            "Channel [FR-OM]",
            "Channel [DE-AD]",
            "Channel [DE-AL]",
            "Channel [DE-BT]",
            "Channel [DE-SK]",
            "Channel [AR-MY]",
            "Channel [RU-SH]",
            "Channel [TR-EE]",
            "Channel [FA-KE]",
            "Channel [FA-ME]",
            "Channel [NE-AR]",
            "Channel [NE-AT]",
            "Channel [NE-ST]",
            "Channel [SI-GN]",
            "Channel [VI-BE]",
            "Channel [TH-IS]",
            "Channel [PL-UG]",
            "Channel [PA-IN]",
            "Channel [pa-in]",
            "Channel [FA-IR]",
            "Channel [SI-LK]",
            "Channel [RU-BY]",
            "Channel [DE-LI]",
            "Channel [IT-CH]",
            "Channel [NE-IN]",
            "Channel [ES-PY]",
            "Channel [TH-US]",
            "Channel [RU-IN]",
            "Channel [TA-KE]",
            "Channel [HI-DE]",
            "Channel [SPA-IN]",
            "Channel [CHI-NA]",
            "Channel [FRE-SH]",
            "Channel [DUT-CH]",
            "Channel [MAY-BE]",
            "Channel [HI-JAVA]",
            "Channel [hi-modi]",
            "Channel [PAN-ARAB]"
        )
        negativeBracketedGroups.forEach { trapGroup ->
            val result = resolver.resolve(channel("Generic Feed", category = trapGroup))
            assertEquals(
                "False positive for group=$trapGroup -> ${result.languages}",
                setOf(LanguageCode.UNSPECIFIED),
                result.languages
            )
            assertEquals(LanguageResolutionSource.UNSPECIFIED, result.source)
        }
    }

    @Test
    fun stage3_titleQualifiers_resolveAccuratelyAndAvoidBrandTraps() {
        val titleCases = listOf(
            "Star Sports 1 Hindi" to setOf(LanguageCode.HINDI),
            "Discovery Channel Tamil" to setOf(LanguageCode.TAMIL),
            "Nickelodeon Telugu" to setOf(LanguageCode.TELUGU),
            "Cartoon Network (Malayalam)" to setOf(LanguageCode.MALAYALAM),
            "Pogo [HI]" to setOf(LanguageCode.HINDI),
            "Feed (TA/TE)" to setOf(LanguageCode.TAMIL, LanguageCode.TELUGU),
            "Kollywood Gold" to setOf(LanguageCode.TAMIL),
            "Prag News Assamese" to setOf(LanguageCode.ASSAMESE),
            "Channel (Hindi or English)" to setOf(LanguageCode.HINDI, LanguageCode.ENGLISH),
            "Zee TV [hi-IN]" to setOf(LanguageCode.HINDI),
            "News World (en-US)" to setOf(LanguageCode.ENGLISH),
            "Sun Feed [ta_IN]" to setOf(LanguageCode.TAMIL),
            "PTC Feed [pa-Guru-IN]" to setOf(LanguageCode.PUNJABI),
            "Feed [HI-IN]" to setOf(LanguageCode.HINDI),
            "Feed [hi-in]" to setOf(LanguageCode.HINDI),
            "Feed [EN-US]" to setOf(LanguageCode.ENGLISH),
            "Feed [zh-Hans]" to setOf(LanguageCode.CHINESE),
            "Feed [zh-Hant]" to setOf(LanguageCode.CHINESE),
            "Feed [es-419]" to setOf(LanguageCode.SPANISH),
            "Feed [en-UK]" to setOf(LanguageCode.ENGLISH),
            "Channel (Hindi / English)" to setOf(LanguageCode.HINDI, LanguageCode.ENGLISH)
        )
        titleCases.forEach { (title, expected) ->
            val result = resolver.resolve(channel(title, category = "General"))
            assertEquals("Failed for title=$title", expected, result.languages)
            assertEquals("Wrong source for title=$title", LanguageResolutionSource.TITLE, result.source)
            assertFalse("Odia false positive in $title", LanguageCode.ODIA in result.languages)
        }

        val bcp47TitleCases = listOf(
            "Feed [or-IN]" to setOf(LanguageCode.ODIA),
            "Feed (or-IN)" to setOf(LanguageCode.ODIA),
            "Feed [OR-IN]" to setOf(LanguageCode.ODIA),
            "Feed [or-in]" to setOf(LanguageCode.ODIA),
            "Feed [ory-IN]" to setOf(LanguageCode.ODIA),
            "Feed [as-IN]" to setOf(LanguageCode.ASSAMESE),
            "Feed (as-IN)" to setOf(LanguageCode.ASSAMESE),
            "Feed [AS-IN]" to setOf(LanguageCode.ASSAMESE),
            "Feed [as-in]" to setOf(LanguageCode.ASSAMESE),
            "Feed [it-IT]" to setOf(LanguageCode.ITALIAN),
            "Feed [id-ID]" to setOf(LanguageCode.INDONESIAN),
            "Feed [ms-MY]" to setOf(LanguageCode.MALAY),
            "Feed [uk-UA]" to setOf(LanguageCode.UKRAINIAN),
            "Feed [pa-IN]" to setOf(LanguageCode.PUNJABI),
            "Feed [ta-LK]" to setOf(LanguageCode.TAMIL),
            "Feed [fa-IR]" to setOf(LanguageCode.PERSIAN),
            "Feed [si-LK]" to setOf(LanguageCode.SINHALA),
            "Feed [ru-BY]" to setOf(LanguageCode.RUSSIAN),
            "Feed [de-LI]" to setOf(LanguageCode.GERMAN),
            "Feed [it-CH]" to setOf(LanguageCode.ITALIAN),
            "Feed [ZH-HANS]" to setOf(LanguageCode.CHINESE),
            "Feed [zh-hans]" to setOf(LanguageCode.CHINESE),
            "Feed [PA-GURU-IN]" to setOf(LanguageCode.PUNJABI),
            "Feed [ES-419]" to setOf(LanguageCode.SPANISH),
            "Feed [EN-UK]" to setOf(LanguageCode.ENGLISH),
            "Feed [TA-IN]" to setOf(LanguageCode.TAMIL),
            "Feed [TE-IN]" to setOf(LanguageCode.TELUGU),
            "Feed [ML-IN]" to setOf(LanguageCode.MALAYALAM),
            "Feed [KN-IN]" to setOf(LanguageCode.KANNADA),
            "Feed [BN-IN]" to setOf(LanguageCode.BENGALI),
            "Feed [BN-BD]" to setOf(LanguageCode.BENGALI),
            "Feed [MR-IN]" to setOf(LanguageCode.MARATHI),
            "Feed [GU-IN]" to setOf(LanguageCode.GUJARATI),
            "Feed [UR-PK]" to setOf(LanguageCode.URDU)
        )
        bcp47TitleCases.forEach { (title, expected) ->
            val result = resolver.resolve(channel(title, category = "General"))
            assertEquals("Failed for BCP-47 title=$title", expected, result.languages)
            assertEquals("Wrong source for BCP-47 title=$title", LanguageResolutionSource.TITLE, result.source)
        }

        val brandTraps = listOf(
            "History TV18",
            "Discovery",
            "Discovery Science",
            "Channel V",
            "MTV",
            "National Geographic",
            "Animal Planet",
            "CNN",
            "BBC World News",
            "Orange TV",
            "TV9",
            "News (HD)",
            "News [uk]",
            "Feed [in]",
            "Show (or)",
            "Show (as)",
            "Audio [Hi-Res]",
            "Music (Hi-Fi)",
            "Music [HI-FI]",
            "Music [hi-fi]",
            "Channel [Hi-Tech]",
            "Comedy [Mr-Bean]",
            "Sci-Fi (Si-Fi)",
            "Co-op [Ko-Op]",
            "Channel [En-Core]",
            "Travel [Vi-Va]",
            "Channel [Hi-In]",
            "Channel [En-Route]",
            "Channel [hi-tech]",
            "Channel [HI-TECH]",
            "Channel [ko-op]",
            "Channel [hi-HD]",
            "Show [TV-18]",
            "Channel [as-TV]",
            "Channel [or-HD]",
            "Channel [HI-TV]",
            "Channel [hi-tv]",
            "Channel [hi-TV]",
            "Channel [EN-TV]",
            "Channel [MR-TV]",
            "Channel [TE-CH]",
            "Channel [NE-WS]",
            "Feed [und-IN]",
            "Feed [UND-IN]",
            "News [it]",
            "News [id]",
            "News [ms]",
            "Test [PA-GE]",
            "Test [FA-ST]",
            "Test [FR-EE]",
            "Test [TE-ST]",
            "Test [te-st]",
            "Test [PL-US]",
            "Test [TA-LK]",
            "Test [ta-lk]",
            "Test [TE-AM]",
            "Test [HI-GH]",
            "Test [DE-MO]",
            "Test [GU-RU]",
            "Test [SI-DE]",
            "Test [VI-SA]",
            "Test [HI-RE]",
            "Test [HI-VE]",
            "Test [TA-PE]",
            "Test [TA-SK]",
            "Test [KN-EE]",
            "Test [PA-IR]",
            "Test [PA-SS]",
            "Test [PA-ST]",
            "Test [UR-GE]",
            "Test [FR-OM]",
            "Test [DE-AD]",
            "Test [DE-AL]",
            "Test [DE-BT]",
            "Test [DE-SK]",
            "Test [AR-MY]",
            "Test [RU-SH]",
            "Test [TR-EE]",
            "Test [FA-KE]",
            "Test [FA-ME]",
            "Test [NE-AR]",
            "Test [NE-AT]",
            "Test [NE-ST]",
            "Test [SI-GN]",
            "Test [VI-BE]",
            "Test [TH-IS]",
            "Test [PL-UG]",
            "Test [PA-IN]",
            "Test [pa-in]",
            "Test [FA-IR]",
            "Test [SI-LK]",
            "Test [RU-BY]",
            "Test [DE-LI]",
            "Test [IT-CH]",
            "Test [NE-IN]",
            "Test [ES-PY]",
            "Test [TH-US]",
            "Test [RU-IN]",
            "Test [TA-KE]",
            "Test [HI-DE]",
            "Test [SPA-IN]",
            "Test [CHI-NA]",
            "Test [FRE-SH]",
            "Test [DUT-CH]",
            "Test [MAY-BE]",
            "Test [HI-JAVA]",
            "Test [hi-modi]",
            "Test [PAN-ARAB]",
            "Star+1",
            "A:B Live",
            "Test Stream 99"
        )
        brandTraps.forEach { trap ->
            val result = resolver.resolve(channel(trap, category = "Misc"))
            assertEquals(
                "Brand trap matched unexpectedly for $trap: ${result.languages}",
                setOf(LanguageCode.UNSPECIFIED),
                result.languages
            )
            assertEquals(LanguageResolutionSource.UNSPECIFIED, result.source)
        }
    }

    @Test
    fun stage4_broadcasterHeuristics_coverAll14IndianLanguagesWithoutSubstringCollisions() {
        val heuristicCases = listOf(
            "Aaj Tak" to LanguageCode.HINDI,
            "Star Plus" to LanguageCode.HINDI,
            "Sony Sab" to LanguageCode.HINDI,
            "Zee TV" to LanguageCode.HINDI,
            "Colors" to LanguageCode.HINDI,
            "Sun TV" to LanguageCode.TAMIL,
            "Vijay TV" to LanguageCode.TAMIL,
            "KTV" to LanguageCode.TAMIL,
            "ETV Telugu" to LanguageCode.TELUGU,
            "Gemini TV" to LanguageCode.TELUGU,
            "Star Maa" to LanguageCode.TELUGU,
            "Asianet" to LanguageCode.MALAYALAM,
            "Surya TV" to LanguageCode.MALAYALAM,
            "Mazhavil Manorama" to LanguageCode.MALAYALAM,
            "Udaya TV" to LanguageCode.KANNADA,
            "Star Suvarna" to LanguageCode.KANNADA,
            "Colors Kannada" to LanguageCode.KANNADA,
            "Star Jalsha" to LanguageCode.BENGALI,
            "Zee Bangla" to LanguageCode.BENGALI,
            "ABP Ananda" to LanguageCode.BENGALI,
            "Zee Marathi" to LanguageCode.MARATHI,
            "Star Pravah" to LanguageCode.MARATHI,
            "PTC Punjabi" to LanguageCode.PUNJABI,
            "Colors Gujarati" to LanguageCode.GUJARATI,
            "Tarang" to LanguageCode.ODIA,
            "Zee Sarthak" to LanguageCode.ODIA,
            "DD Odia" to LanguageCode.ODIA,
            "Rang" to LanguageCode.ASSAMESE,
            "News18 Assam" to LanguageCode.ASSAMESE,
            "DD Kashir" to LanguageCode.URDU,
            "B4U Bhojpuri" to LanguageCode.BHOJPURI
        )

        heuristicCases.forEach { (name, expected) ->
            // Note: test with blank category and blank languageHint so Stage 4 is exercised for networks
            // that don't contain explicit language names in the title
            val result = resolver.resolve(channel(name, category = "Misc"))
            assertEquals("Failed for broadcaster=$name", setOf(expected), result.languages)
            assertTrue(
                "Expected TITLE or NETWORK_HEURISTIC for $name, got ${result.source}",
                result.source == LanguageResolutionSource.NETWORK_HEURISTIC ||
                    result.source == LanguageResolutionSource.TITLE
            )
        }

        // Verify Tarang specifically hits NETWORK_HEURISTIC as ODIA, never ASSAMESE ("Rang")
        val tarang = resolver.resolve(channel("Tarang"))
        assertEquals(setOf(LanguageCode.ODIA), tarang.languages)
        assertEquals(LanguageResolutionSource.NETWORK_HEURISTIC, tarang.source)

        val rang = resolver.resolve(channel("Rang"))
        assertEquals(setOf(LanguageCode.ASSAMESE), rang.languages)
        assertEquals(LanguageResolutionSource.NETWORK_HEURISTIC, rang.source)

        val colorsInfinity = resolver.resolve(channel("Colors Infinity"))
        assertEquals(setOf(LanguageCode.ENGLISH), colorsInfinity.languages)
        assertEquals(LanguageResolutionSource.NETWORK_HEURISTIC, colorsInfinity.source)

        val colorsInfinityHd = resolver.resolve(channel("Colors Infinity HD"))
        assertEquals(setOf(LanguageCode.ENGLISH), colorsInfinityHd.languages)
        assertEquals(LanguageResolutionSource.NETWORK_HEURISTIC, colorsInfinityHd.source)

        val colorsHindi = resolver.resolve(channel("Colors"))
        assertEquals(setOf(LanguageCode.HINDI), colorsHindi.languages)
        assertEquals(LanguageResolutionSource.NETWORK_HEURISTIC, colorsHindi.source)

        val news24 = resolver.resolve(channel("24 News"))
        assertEquals(setOf(LanguageCode.MALAYALAM), news24.languages)
        assertEquals(LanguageResolutionSource.NETWORK_HEURISTIC, news24.source)

        val france24 = resolver.resolve(channel("France 24 News"))
        assertEquals(setOf(LanguageCode.UNSPECIFIED), france24.languages)
        assertEquals(LanguageResolutionSource.UNSPECIFIED, france24.source)

        val news24Intl = resolver.resolve(channel("24 News International"))
        assertEquals(setOf(LanguageCode.UNSPECIFIED), news24Intl.languages)
        assertEquals(LanguageResolutionSource.UNSPECIFIED, news24Intl.source)

        val weTv = resolver.resolve(channel("We TV"))
        assertEquals(setOf(LanguageCode.UNSPECIFIED), weTv.languages)
        assertEquals(LanguageResolutionSource.UNSPECIFIED, weTv.source)

        val weTvMalayalam = resolver.resolve(channel("We TV Malayalam"))
        assertEquals(setOf(LanguageCode.MALAYALAM), weTvMalayalam.languages)

        val kairaliWe = resolver.resolve(channel("Kairali We"))
        assertEquals(setOf(LanguageCode.MALAYALAM), kairaliWe.languages)
        assertEquals(LanguageResolutionSource.NETWORK_HEURISTIC, kairaliWe.source)
    }

    @Test
    fun manualOverride_takesPrecedenceOverAllStagesAndClearsCleanly() {
        val raw = channel("Star Sports 1", category = "India - Cricket & Sports", languageHint = "hin,eng")
        val overridden = resolver.resolve(raw, manualOverride = setOf(LanguageCode.PUNJABI))
        assertEquals(setOf(LanguageCode.PUNJABI), overridden.languages)
        assertEquals(LanguageResolutionSource.USER_OVERRIDE, overridden.source)

        val restoredNull = resolver.resolve(raw, manualOverride = null)
        assertEquals(setOf(LanguageCode.HINDI, LanguageCode.ENGLISH), restoredNull.languages)
        assertEquals(LanguageResolutionSource.EXPLICIT, restoredNull.source)

        val restoredEmpty = resolver.resolve(raw, manualOverride = emptySet())
        assertEquals(setOf(LanguageCode.HINDI, LanguageCode.ENGLISH), restoredEmpty.languages)
        assertEquals(LanguageResolutionSource.EXPLICIT, restoredEmpty.source)
    }
}
