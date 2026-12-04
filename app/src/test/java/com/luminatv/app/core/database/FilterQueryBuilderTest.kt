package com.luminatv.app.core.database

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.luminatv.app.core.database.entity.ChannelEntity
import com.luminatv.app.core.database.entity.ChannelLanguageCrossRef
import com.luminatv.app.core.database.entity.EpgProgramEntity
import com.luminatv.app.core.database.entity.FavoriteEntity
import com.luminatv.app.core.database.entity.StreamHealthEntity
import com.luminatv.app.core.database.query.FilterQueryBuilderImpl
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageMatchMode
import com.luminatv.app.core.model.LanguageResolutionSource
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.StreamHealthStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class FilterQueryBuilderTest {

    private lateinit var database: LuminaDatabase
    private val nowMs = 1_700_000_000_000L
    private val queryBuilder = FilterQueryBuilderImpl(clock = { nowMs })

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, LuminaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        seedCatalog()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun seedCatalog() {
        val channels = listOf(
            channel("c1", 101, "Star+1 Sports", "SS1", "IN", "Cricket & Sports", QualityTier.UHD_4K, hevc = true, fps60 = true, epgId = "ss1.in"),
            channel("c2", 102, "A&E Documentary", "AE", "US", "Documentary", QualityTier.FHD_1080P, epgId = "ae.us"),
            channel("c3", 103, "100% News India", "NI100", "IN", "News", QualityTier.HD_720P, epgId = "ni.in"),
            channel("c4", 104, "Sony:10-HD Tamil", "S10TA", "IN", "Entertainment", QualityTier.FHD_1080P),
            channel("c5", 105, "Mystery Feed", "MYS", "", "General", QualityTier.UNKNOWN),
            channel("c6", 999, "Adult Private 18+", "ADULT", "IN", "Adult", QualityTier.HD_720P, adult = true)
        )
        database.channelDao().insertChannels(channels)
        database.channelDao().insertChannelLanguages(
            listOf(
                ChannelLanguageCrossRef("c1", LanguageCode.HINDI, 0),
                ChannelLanguageCrossRef("c1", LanguageCode.ENGLISH, 1),
                ChannelLanguageCrossRef("c2", LanguageCode.ENGLISH, 0),
                ChannelLanguageCrossRef("c3", LanguageCode.HINDI, 0),
                ChannelLanguageCrossRef("c4", LanguageCode.TAMIL, 0),
                ChannelLanguageCrossRef("c5", LanguageCode.UNSPECIFIED, 0),
                ChannelLanguageCrossRef("c6", LanguageCode.ENGLISH, 0)
            )
        )
        database.epgDao().insertPrograms(
            listOf(
                EpgProgramEntity(
                    profileId = "p1",
                    epgChannelId = "ss1.in",
                    title = "Live IPL Match",
                    description = null,
                    category = "Sports",
                    startTimeEpochMs = nowMs - 60_000L,
                    endTimeEpochMs = nowMs + 60_000L,
                    iconUrl = null
                ),
                EpgProgramEntity(
                    profileId = "p1",
                    epgChannelId = "ni.in",
                    title = "Evening Cricket Highlights",
                    description = null,
                    category = "Sports",
                    startTimeEpochMs = nowMs - 60_000L,
                    endTimeEpochMs = nowMs + 60_000L,
                    iconUrl = null
                )
            )
        )
        database.userLibraryDao().upsertFavorite(FavoriteEntity("c1", "p1", 0, nowMs))
        database.streamHealthDao().upsertHealth(
            listOf(
                StreamHealthEntity("c1", "p1", StreamHealthStatus.VERIFIED_ONLINE, 200, 30L, null, nowMs),
                StreamHealthEntity("c3", "p1", StreamHealthStatus.OFFLINE, 503, 50L, "HTTP 503", nowMs)
            )
        )
    }

    private fun channel(
        key: String,
        num: Int,
        name: String,
        callSign: String,
        country: String,
        category: String,
        quality: QualityTier,
        hevc: Boolean = false,
        fps60: Boolean = false,
        epgId: String? = null,
        adult: Boolean = false
    ) = ChannelEntity(
        stableKey = key,
        profileId = "p1",
        externalId = key,
        channelNumber = num,
        channelNumberText = num.toString(),
        name = name,
        callSign = callSign,
        streamUrl = "https://cdn.example.in/$key.m3u8",
        backupUrlsJson = "[]",
        headersJson = "{}",
        logoUrl = null,
        groupTitle = category,
        normalizedCategory = category,
        countryCode = country,
        qualityTier = quality,
        isHevc = hevc,
        is60Fps = fps60,
        epgChannelId = epgId,
        languageResolutionSource = LanguageResolutionSource.EXPLICIT,
        isAdultOrLocked = adult,
        lastSyncedAt = nowMs
    )

    @Test
    fun searchQueriesWithSpecialCharactersAndBooleanKeywords_neverThrowAndMatchAccurately() = runTest {
        val preferred = setOf(LanguageCode.HINDI)

        // Special characters that normally break raw FTS4 MATCH
        val queries = listOf(
            "Star+1" to listOf("c1"),
            "A&E" to listOf("c2"),
            "100% News" to listOf("c3"),
            "Sony:10-HD" to listOf("c4"),
            "Cricket Highlights" to listOf("c3"), // live EPG program title match!
            "104" to listOf("c4"),
            "NI100" to listOf("c3"),
            "AND OR NOT" to emptyList(),
            "+++" to emptyList(),
            "\"quoted\"" to emptyList()
        )

        queries.forEach { (search, expectedKeys) ->
            val rows = database.channelDao().getChannelsRaw(
                queryBuilder.buildChannelQuery(
                    ChannelFilterState(searchQuery = search),
                    preferred
                )
            )
            assertEquals("Mismatch for search='$search'", expectedKeys, rows.map { it.stableKey })
        }
    }

    @Test
    fun manyToManyLanguagesOnlyPreferredAndMultiFacetFilters_combineCleanly() = runTest {
        val preferred = setOf(LanguageCode.HINDI, LanguageCode.ENGLISH)

        // Bilingual c1 matches both HINDI and ENGLISH
        val hindiKeys = database.channelDao().getChannelsRaw(
            queryBuilder.buildChannelQuery(
                ChannelFilterState(selectedLanguages = setOf(LanguageCode.HINDI)),
                preferred
            )
        ).map { it.stableKey }
        assertEquals(listOf("c1", "c3"), hindiKeys)

        val englishKeys = database.channelDao().getChannelsRaw(
            queryBuilder.buildChannelQuery(
                ChannelFilterState(selectedLanguages = setOf(LanguageCode.ENGLISH)),
                preferred
            )
        ).map { it.stableKey }
        assertEquals(listOf("c1", "c2"), englishKeys)

        // ONLY_PREFERRED excludes c4 (Tamil) and c5 (Unspecified)
        val onlyPrefKeys = database.channelDao().getChannelsRaw(
            queryBuilder.buildChannelQuery(
                ChannelFilterState(languageMatchMode = LanguageMatchMode.ONLY_PREFERRED),
                preferred
            )
        ).map { it.stableKey }
        assertEquals(listOf("c1", "c3", "c2"), onlyPrefKeys)

        // UNSPECIFIED bucket matches c5
        val unspecKeys = database.channelDao().getChannelsRaw(
            queryBuilder.buildChannelQuery(
                ChannelFilterState(selectedLanguages = setOf(LanguageCode.UNSPECIFIED)),
                preferred
            )
        ).map { it.stableKey }
        assertEquals(listOf("c5"), unspecKeys)

        // Combined multi-facet filter
        val multiFacetKeys = database.channelDao().getChannelsRaw(
            queryBuilder.buildChannelQuery(
                ChannelFilterState(
                    selectedCountries = setOf("IN"),
                    selectedCategories = setOf("Cricket & Sports"),
                    selectedQualities = setOf(QualityTier.UHD_4K),
                    requireHevc = true,
                    require60Fps = true,
                    favoritesOnly = true,
                    hasEpgOnly = true,
                    verifiedOnlineOnly = true,
                    hideLockedOrAdult = true
                ),
                preferred
            )
        ).map { it.stableKey }
        assertEquals(listOf("c1"), multiFacetKeys)

        // Showing adult channels when hideLockedOrAdult = false
        val withAdult = database.channelDao().getChannelsRaw(
            queryBuilder.buildChannelQuery(
                ChannelFilterState(hideLockedOrAdult = false),
                preferred
            )
        ).map { it.stableKey }
        assertTrue("c6" in withAdult)
    }

    @Test
    fun facetCountQueries_omitZeroCountsAndOrderPreferredIndianGlobalUnspecifiedWithIndiaFirst() = runTest {
        val preferred = setOf(LanguageCode.TAMIL)

        // When filtering by country=IN, language facets still show HINDI, ENGLISH, TAMIL (cross-filtering),
        // ordered Preferred (TAMIL) -> Indian Regional (HINDI, ENGLISH) -> no zero counts
        val langFacets = database.channelDao().observeLanguageFacetsRaw(
            queryBuilder.buildLanguageCountQuery(
                ChannelFilterState(selectedCountries = setOf("IN")),
                preferred
            )
        ).first()
        assertEquals(
            listOf("TAMIL" to 1, "HINDI" to 2, "ENGLISH" to 1),
            langFacets.map { it.languageCode to it.channelCount }
        )
        assertEquals(1, langFacets.first().isPreferred)

        // Unfiltered facets include UNSPECIFIED last
        val allLangFacets = database.channelDao().observeLanguageFacetsRaw(
            queryBuilder.buildLanguageCountQuery(ChannelFilterState(), preferred)
        ).first()
        assertEquals("UNSPECIFIED", allLangFacets.last().languageCode)
        assertTrue(allLangFacets.all { it.channelCount > 0 })

        // Country facets pin IN first and omit blank country_code (c5)
        val countryFacets = database.channelDao().observeCountryFacetsRaw(
            queryBuilder.buildCountryCountQuery(ChannelFilterState())
        ).first()
        assertEquals(listOf("IN" to 3, "US" to 1), countryFacets.map { it.countryCode to it.channelCount })

        // Category facets omit Adult when hideLockedOrAdult=true and omit zero counts
        val categoryFacets = database.channelDao().observeCategoryFacetsRaw(
            queryBuilder.buildCategoryCountQuery(ChannelFilterState())
        ).first()
        assertTrue(categoryFacets.none { it.category == "Adult" })
        assertTrue(categoryFacets.all { it.channelCount > 0 })
    }

    @Test
    fun onlyPreferredMode_filtersCountryAndCategoryFacetsConsistentlyWithChannelQuery() = runTest {
        val preferred = setOf(LanguageCode.TAMIL, LanguageCode.ENGLISH)
        val onlyPrefFilter = ChannelFilterState(languageMatchMode = LanguageMatchMode.ONLY_PREFERRED)

        val channels = database.channelDao().getChannelsRaw(
            queryBuilder.buildChannelQuery(onlyPrefFilter, preferred)
        )
        assertEquals(listOf("c1", "c4", "c2"), channels.map { it.stableKey })

        val countryFacets = database.channelDao().observeCountryFacetsRaw(
            queryBuilder.buildCountryCountQuery(onlyPrefFilter, preferred)
        ).first()
        assertEquals(
            listOf("IN" to 2, "US" to 1),
            countryFacets.map { it.countryCode to it.channelCount }
        )

        val categoryFacets = database.channelDao().observeCategoryFacetsRaw(
            queryBuilder.buildCategoryCountQuery(onlyPrefFilter, preferred)
        ).first()
        assertEquals(
            listOf("Cricket & Sports" to 1, "Documentary" to 1, "Entertainment" to 1),
            categoryFacets.map { it.category to it.channelCount }
        )

        // When preferredLanguages is genuinely empty, ONLY_PREFERRED returns 0 rows across all queries
        assertTrue(
            database.channelDao().getChannelsRaw(
                queryBuilder.buildChannelQuery(onlyPrefFilter, emptySet())
            ).isEmpty()
        )
        assertTrue(
            database.channelDao().observeLanguageFacetsRaw(
                queryBuilder.buildLanguageCountQuery(onlyPrefFilter, emptySet())
            ).first().isEmpty()
        )
        assertTrue(
            database.channelDao().observeCountryFacetsRaw(
                queryBuilder.buildCountryCountQuery(onlyPrefFilter, emptySet())
            ).first().isEmpty()
        )
        assertTrue(
            database.channelDao().observeCategoryFacetsRaw(
                queryBuilder.buildCategoryCountQuery(onlyPrefFilter, emptySet())
            ).first().isEmpty()
        )

        // Legacy 1-arg calls without preferredLanguages avoid the empty-set 1=0 trap
        val legacyCountries = database.channelDao().observeCountryFacetsRaw(
            queryBuilder.buildCountryCountQuery(onlyPrefFilter)
        ).first()
        assertEquals(listOf("IN" to 3, "US" to 1), legacyCountries.map { it.countryCode to it.channelCount })

        val legacyCategories = database.channelDao().observeCategoryFacetsRaw(
            queryBuilder.buildCategoryCountQuery(onlyPrefFilter)
        ).first()
        assertTrue(legacyCategories.isNotEmpty())
    }
}
