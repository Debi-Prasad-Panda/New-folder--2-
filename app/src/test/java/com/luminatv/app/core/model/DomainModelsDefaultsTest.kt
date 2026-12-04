package com.luminatv.app.core.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainModelsDefaultsTest {

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    @Test
    fun themeMode_defaultsToDark() {
        assertEquals(ThemeMode.DARK, ThemeMode.DEFAULT)
    }

    @Test
    fun channelFilterState_defaultsAndActiveFilterCount() {
        val defaultFilter = ChannelFilterState()
        assertTrue(defaultFilter.hideLockedOrAdult)
        assertEquals(ChannelSortOrder.INDIA_FIRST, defaultFilter.sortOrder)
        assertEquals(LanguageMatchMode.ANY, defaultFilter.languageMatchMode)
        assertEquals(0, defaultFilter.activeFilterCount)

        // Search query alone does not increment activeFilterCount (filter sheet badge counts facets)
        assertEquals(0, defaultFilter.copy(searchQuery = "Star Sports").activeFilterCount)

        val multiFacet = defaultFilter.copy(
            selectedLanguages = setOf(LanguageCode.HINDI, LanguageCode.TAMIL),
            languageMatchMode = LanguageMatchMode.ONLY_PREFERRED,
            selectedCountries = setOf("IN"),
            selectedCategories = setOf("Cricket & Sports"),
            selectedQualities = setOf(QualityTier.UHD_4K, QualityTier.FHD_1080P),
            requireHevc = true,
            require60Fps = true,
            favoritesOnly = true,
            hasEpgOnly = true,
            verifiedOnlineOnly = true,
            hideLockedOrAdult = false
        )
        assertEquals(11, multiFacet.activeFilterCount)
    }

    @Test
    fun jsonFieldMapping_hasExpectedRestJsonDefaults() {
        val mapping = JsonFieldMapping()
        assertEquals("id", mapping.idField)
        assertEquals("name", mapping.nameField)
        assertEquals("stream_url", mapping.streamUrlField)
        assertEquals("logo", mapping.logoField)
        assertEquals("category", mapping.categoryField)
        assertEquals("country", mapping.countryField)
        assertEquals("language", mapping.languageField)
        assertEquals("quality", mapping.qualityField)
        assertEquals("epg_id", mapping.epgIdField)
        assertEquals("number", mapping.channelNumberField)
        assertEquals("headers", mapping.headersField)
        assertEquals("backup_urls", mapping.backupUrlsField)
    }

    @Test
    fun epgProgram_isLiveAtAndProgressFractionBoundaries() {
        val program = EpgProgram(
            id = 1L,
            epgChannelId = "star-sports-1-hd",
            title = "India vs Australia - Live",
            startTimeEpochMs = 1_000L,
            endTimeEpochMs = 2_000L
        )

        assertFalse(program.isLiveAt(999L))
        assertTrue(program.isLiveAt(1_000L))
        assertTrue(program.isLiveAt(1_500L))
        assertFalse(program.isLiveAt(2_000L))

        assertEquals(0f, program.progressFractionAt(500L), 0.0001f)
        assertEquals(0.5f, program.progressFractionAt(1_500L), 0.0001f)
        assertEquals(1f, program.progressFractionAt(2_500L), 0.0001f)

        val zeroDuration = program.copy(startTimeEpochMs = 1_000L, endTimeEpochMs = 1_000L)
        assertEquals(0f, zeroDuration.progressFractionAt(1_000L), 0.0001f)
    }

    @Test
    fun channelSummary_toPlaybackTarget_mapsAllFieldsAccurately() {
        val current = EpgProgram(
            epgChannelId = "dd-national",
            title = "Morning News",
            startTimeEpochMs = 1_000L,
            endTimeEpochMs = 2_000L
        )
        val next = EpgProgram(
            epgChannelId = "dd-national",
            title = "Documentary",
            startTimeEpochMs = 2_000L,
            endTimeEpochMs = 3_000L
        )
        val summary = ChannelSummary(
            stableKey = "p1:101",
            profileId = "p1",
            externalId = "101",
            name = "DD National HD",
            channelNumber = 101,
            streamUrl = "https://example.com/dd.m3u8",
            backupUrls = listOf("https://backup.example.com/dd.m3u8"),
            logoUrl = "https://example.com/dd.png",
            category = "Entertainment",
            countryCode = "IN",
            languages = listOf(LanguageCode.HINDI, LanguageCode.ENGLISH),
            languageSource = LanguageResolutionSource.EXPLICIT,
            qualityTier = QualityTier.FHD_1080P,
            epgChannelId = "dd-national",
            currentProgram = current,
            nextProgram = next,
            isFavorite = true,
            httpHeaders = mapOf("User-Agent" to "LuminaTV/1.0")
        )

        val target = summary.toPlaybackTarget()
        assertEquals("p1:101", target.stableKey)
        assertEquals("DD National HD", target.name)
        assertEquals(101, target.channelNumber)
        assertEquals(LanguageCode.HINDI, target.primaryLanguage)
        assertEquals(listOf(LanguageCode.HINDI, LanguageCode.ENGLISH), target.languages)
        assertEquals(QualityTier.FHD_1080P, target.qualityTier)
        assertEquals("Morning News", target.currentProgramTitle)
        assertEquals("Documentary", target.nextProgramTitle)
        assertEquals(2_000L, target.currentProgramEndEpochMs)
        assertTrue(target.isFavorite)
        assertEquals(mapOf("User-Agent" to "LuminaTV/1.0"), target.httpHeaders)

        val noLangTarget = summary.copy(languages = emptyList()).toPlaybackTarget()
        assertEquals(LanguageCode.UNSPECIFIED, noLangTarget.primaryLanguage)
    }

    @Test
    fun kotlinxSerialization_roundTripsProfileFilterAndPreset() {
        val profile = IptvProfile(
            id = "profile-1",
            name = "India Fiber Live",
            sourceMode = SourceMode.REST_JSON,
            baseUrl = "https://iptv.example.com/channels",
            epgUrl = "https://iptv.example.com/epg.xml",
            authPlacement = AuthPlacement.BEARER_TOKEN,
            isActive = true,
            lastChannelCount = 420
        )
        val filter = ChannelFilterState(
            searchQuery = "cricket",
            selectedLanguages = setOf(LanguageCode.HINDI, LanguageCode.ENGLISH),
            selectedCountries = setOf("IN"),
            selectedQualities = setOf(QualityTier.UHD_4K),
            favoritesOnly = true
        )
        val preset = SavedFilterPreset(
            id = 7L,
            name = "India 4K Cricket",
            filterState = filter,
            isPinned = true,
            sortOrder = 1,
            createdAtEpochMs = 1_730_000_000_000L
        )

        assertEquals(profile, json.decodeFromString<IptvProfile>(json.encodeToString(profile)))
        assertEquals(filter, json.decodeFromString<ChannelFilterState>(json.encodeToString(filter)))
        assertEquals(preset, json.decodeFromString<SavedFilterPreset>(json.encodeToString(preset)))
    }
}
