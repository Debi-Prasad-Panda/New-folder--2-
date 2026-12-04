package com.luminatv.app.core.database

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import com.luminatv.app.core.database.entity.ChannelEntity
import com.luminatv.app.core.database.entity.ChannelLanguageCrossRef
import com.luminatv.app.core.database.entity.CustomListEntity
import com.luminatv.app.core.database.entity.CustomListItemEntity
import com.luminatv.app.core.database.entity.EpgProgramEntity
import com.luminatv.app.core.database.entity.FavoriteEntity
import com.luminatv.app.core.database.entity.IptvProfileEntity
import com.luminatv.app.core.database.entity.ManualLanguageOverrideEntity
import com.luminatv.app.core.database.entity.SavedFilterPresetEntity
import com.luminatv.app.core.database.entity.StreamHealthEntity
import com.luminatv.app.core.database.entity.WatchHistoryEntity
import com.luminatv.app.core.database.query.FilterQueryBuilderImpl
import com.luminatv.app.core.model.AuthPlacement
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelSortOrder
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageResolutionSource
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.SourceMode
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
class LuminaDatabaseSchemaAndFtsTest {

    private lateinit var database: LuminaDatabase
    private val queryBuilder = FilterQueryBuilderImpl(clock = { 1_000_000L })

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, LuminaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun allTwelveTablesExistAndRoundTripAcrossAllDaos() = runTest {
        val db = database.openHelper.writableDatabase
        val cursor = db.query("SELECT name FROM sqlite_master WHERE type='table'")
        val tables = mutableSetOf<String>()
        cursor.use {
            while (it.moveToNext()) {
                tables.add(it.getString(0))
            }
        }

        val expectedTables = setOf(
            "channels",
            "channel_languages",
            "channels_fts",
            "epg_programs",
            "manual_language_overrides",
            "favorites",
            "watch_history",
            "saved_filter_presets",
            "custom_lists",
            "custom_list_items",
            "iptv_profiles",
            "stream_health"
        )
        assertTrue("Missing tables: ${expectedTables - tables}", tables.containsAll(expectedTables))

        database.profileDao().upsertProfile(
            IptvProfileEntity(
                id = "p1",
                name = "India Main",
                sourceMode = SourceMode.REST_JSON,
                baseUrl = "https://api.example.in/channels",
                epgUrl = "https://api.example.in/epg.xml",
                authPlacement = AuthPlacement.HEADER_X_API_KEY,
                queryParamName = "api_key",
                customHeaderName = "X-API-Key",
                jsonFieldMappingJson = "{}",
                isActive = true,
                lastSyncedEpochMs = 100L,
                lastChannelCount = 1,
                createdAtEpochMs = 10L
            )
        )
        database.channelDao().insertChannels(
            listOf(
                ChannelEntity(
                    stableKey = "p1:ext:1",
                    profileId = "p1",
                    externalId = "1",
                    channelNumber = 101,
                    channelNumberText = "101",
                    name = "Star Sports 1 Hindi",
                    callSign = "SS1H",
                    streamUrl = "https://cdn.example.in/ss1h.m3u8",
                    backupUrlsJson = "[]",
                    headersJson = "{}",
                    logoUrl = null,
                    groupTitle = "India - Cricket & Sports",
                    normalizedCategory = "Cricket & Sports",
                    countryCode = "IN",
                    qualityTier = QualityTier.UHD_4K,
                    isHevc = true,
                    is60Fps = true,
                    epgChannelId = "ss1h.in",
                    languageResolutionSource = LanguageResolutionSource.TITLE,
                    isAdultOrLocked = false,
                    lastSyncedAt = 100L
                )
            )
        )
        database.channelDao().insertChannelLanguages(
            listOf(ChannelLanguageCrossRef("p1:ext:1", LanguageCode.HINDI, 0))
        )
        database.epgDao().insertPrograms(
            listOf(
                EpgProgramEntity(
                    profileId = "p1",
                    epgChannelId = "ss1h.in",
                    title = "IPL Final Live",
                    description = null,
                    category = "Sports",
                    startTimeEpochMs = 900_000L,
                    endTimeEpochMs = 1_200_000L,
                    iconUrl = null
                )
            )
        )
        database.channelDao().upsertManualOverride(
            ManualLanguageOverrideEntity("p1:ext:1", "p1", "HINDI,ENGLISH", 100L)
        )
        database.userLibraryDao().upsertFavorite(
            FavoriteEntity("p1:ext:1", "p1", 0, 100L)
        )
        database.userLibraryDao().upsertWatchHistory(
            WatchHistoryEntity("p1:ext:1", "p1", 500L, 4, 12_000L)
        )
        val presetId = database.userLibraryDao().insertPreset(
            SavedFilterPresetEntity(
                name = "4K Cricket",
                filterStateJson = "{}",
                isPinned = true,
                sortOrder = 0,
                createdAtEpochMs = 100L
            )
        )
        val listId = database.userLibraryDao().insertCustomList(
            CustomListEntity(name = "Weekend", sortOrder = 0, createdAtEpochMs = 100L)
        )
        database.userLibraryDao().upsertCustomListItem(
            CustomListItemEntity(listId, "p1:ext:1", 0, 100L)
        )
        database.streamHealthDao().upsertHealth(
            listOf(
                StreamHealthEntity(
                    channelStableKey = "p1:ext:1",
                    profileId = "p1",
                    status = StreamHealthStatus.VERIFIED_ONLINE,
                    httpStatusCode = 200,
                    latencyMs = 42L,
                    errorMessage = null,
                    checkedAtEpochMs = 100L
                )
            )
        )

        assertTrue(presetId > 0L)
        assertTrue(database.epgDao().observeHasEpgData("p1").first())
        assertEquals(1, database.userLibraryDao().observeFavorites("p1").first().size)
        assertEquals(1, database.userLibraryDao().observeCustomLists().first().first().channelCount)
    }

    @Test
    fun fts4TriggersAndChannelLanguagesCascadeDelete_workAutomatically() = runTest {
        val channel = ChannelEntity(
            stableKey = "p1:ext:9",
            profileId = "p1",
            externalId = "9",
            channelNumber = 9,
            channelNumberText = "9",
            name = "Zee Marathi HD",
            callSign = "ZEEMR",
            streamUrl = "https://cdn.example.in/zeemr.m3u8",
            backupUrlsJson = "[]",
            headersJson = "{}",
            logoUrl = null,
            groupTitle = "Marathi Entertainment",
            normalizedCategory = "Entertainment",
            countryCode = "IN",
            qualityTier = QualityTier.FHD_1080P,
            isHevc = false,
            is60Fps = false,
            epgChannelId = null,
            languageResolutionSource = LanguageResolutionSource.TITLE,
            isAdultOrLocked = false,
            lastSyncedAt = 100L
        )
        database.channelDao().insertChannels(listOf(channel))
        database.channelDao().insertChannelLanguages(
            listOf(
                ChannelLanguageCrossRef("p1:ext:9", LanguageCode.MARATHI, 0),
                ChannelLanguageCrossRef("p1:ext:9", LanguageCode.HINDI, 1)
            )
        )

        val ftsMatched = database.channelDao().getChannelsRaw(
            SimpleSQLiteQuery(
                "SELECT c.*, '' AS language_codes_csv, 0 AS has_manual_override, 0 AS is_favorite, " +
                    "NULL AS favorite_sort_order, NULL AS health_status, NULL AS last_watched_at, NULL AS watch_count " +
                    "FROM channels c WHERE c.rowid IN (SELECT docid FROM channels_fts WHERE channels_fts MATCH 'marathi*')"
            )
        )
        assertEquals(1, ftsMatched.size)
        assertEquals(2, database.channelDao().getLanguagesForChannel("p1:ext:9").size)

        database.channelDao().deleteChannelsForProfile("p1")
        assertEquals(0, database.channelDao().getLanguagesForChannel("p1:ext:9").size)
        val afterDelete = database.channelDao().getChannelsRaw(
            SimpleSQLiteQuery(
                "SELECT c.*, '' AS language_codes_csv, 0 AS has_manual_override, 0 AS is_favorite, " +
                    "NULL AS favorite_sort_order, NULL AS health_status, NULL AS last_watched_at, NULL AS watch_count " +
                    "FROM channels c WHERE c.rowid IN (SELECT docid FROM channels_fts WHERE channels_fts MATCH 'marathi*')"
            )
        )
        assertTrue(afterDelete.isEmpty())
    }

    @Test
    fun allChannelSortOrders_executeAndSortDeterministically() = runTest {
        val channels = listOf(
            ChannelEntity(
                stableKey = "p1:us",
                profileId = "p1",
                externalId = "us",
                channelNumber = 10,
                channelNumberText = "10",
                name = "Alpha Global 4K",
                callSign = "AG",
                streamUrl = "https://x/1",
                backupUrlsJson = "[]",
                headersJson = "{}",
                logoUrl = null,
                groupTitle = "Global",
                normalizedCategory = "General",
                countryCode = "US",
                qualityTier = QualityTier.UHD_4K,
                isHevc = true,
                is60Fps = true,
                epgChannelId = null,
                languageResolutionSource = LanguageResolutionSource.EXPLICIT,
                isAdultOrLocked = false,
                lastSyncedAt = 1L
            ),
            ChannelEntity(
                stableKey = "p1:in_ta",
                profileId = "p1",
                externalId = "in_ta",
                channelNumber = 5,
                channelNumberText = "5",
                name = "Zeta Tamil SD",
                callSign = "ZT",
                streamUrl = "https://x/2",
                backupUrlsJson = "[]",
                headersJson = "{}",
                logoUrl = null,
                groupTitle = "Tamil",
                normalizedCategory = "Entertainment",
                countryCode = "IN",
                qualityTier = QualityTier.SD,
                isHevc = false,
                is60Fps = false,
                epgChannelId = null,
                languageResolutionSource = LanguageResolutionSource.EXPLICIT,
                isAdultOrLocked = false,
                lastSyncedAt = 1L
            ),
            ChannelEntity(
                stableKey = "p1:in_hi",
                profileId = "p1",
                externalId = "in_hi",
                channelNumber = 20,
                channelNumberText = "20",
                name = "Beta Hindi FHD",
                callSign = "BH",
                streamUrl = "https://x/3",
                backupUrlsJson = "[]",
                headersJson = "{}",
                logoUrl = null,
                groupTitle = "Hindi",
                normalizedCategory = "Entertainment",
                countryCode = "IN",
                qualityTier = QualityTier.FHD_1080P,
                isHevc = false,
                is60Fps = false,
                epgChannelId = null,
                languageResolutionSource = LanguageResolutionSource.EXPLICIT,
                isAdultOrLocked = false,
                lastSyncedAt = 1L
            )
        )
        database.channelDao().insertChannels(channels)
        database.channelDao().insertChannelLanguages(
            listOf(
                ChannelLanguageCrossRef("p1:us", LanguageCode.ENGLISH, 0),
                ChannelLanguageCrossRef("p1:in_ta", LanguageCode.TAMIL, 0),
                ChannelLanguageCrossRef("p1:in_hi", LanguageCode.HINDI, 0)
            )
        )
        database.userLibraryDao().upsertWatchHistory(
            WatchHistoryEntity("p1:in_ta", "p1", lastWatchedAt = 500L, watchCount = 2)
        )
        database.userLibraryDao().upsertWatchHistory(
            WatchHistoryEntity("p1:us", "p1", lastWatchedAt = 300L, watchCount = 10)
        )

        val preferred = setOf(LanguageCode.HINDI)

        val indiaFirst = database.channelDao().getChannelsRaw(
            queryBuilder.buildChannelQuery(
                ChannelFilterState(sortOrder = ChannelSortOrder.INDIA_FIRST),
                preferred
            )
        ).map { it.stableKey }
        assertEquals(listOf("p1:in_hi", "p1:in_ta", "p1:us"), indiaFirst)

        val byNumber = database.channelDao().getChannelsRaw(
            queryBuilder.buildChannelQuery(
                ChannelFilterState(sortOrder = ChannelSortOrder.CHANNEL_NUMBER),
                preferred
            )
        ).map { it.stableKey }
        assertEquals(listOf("p1:in_ta", "p1:us", "p1:in_hi"), byNumber)

        val byName = database.channelDao().getChannelsRaw(
            queryBuilder.buildChannelQuery(
                ChannelFilterState(sortOrder = ChannelSortOrder.NAME_ASC),
                preferred
            )
        ).map { it.stableKey }
        assertEquals(listOf("p1:us", "p1:in_hi", "p1:in_ta"), byName)

        val recentlyWatched = database.channelDao().getChannelsRaw(
            queryBuilder.buildChannelQuery(
                ChannelFilterState(sortOrder = ChannelSortOrder.RECENTLY_WATCHED),
                preferred
            )
        ).map { it.stableKey }
        assertEquals(listOf("p1:in_ta", "p1:us", "p1:in_hi"), recentlyWatched)

        val mostWatched = database.channelDao().getChannelsRaw(
            queryBuilder.buildChannelQuery(
                ChannelFilterState(sortOrder = ChannelSortOrder.MOST_WATCHED),
                preferred
            )
        ).map { it.stableKey }
        assertEquals(listOf("p1:us", "p1:in_ta", "p1:in_hi"), mostWatched)

        val byQuality = database.channelDao().getChannelsRaw(
            queryBuilder.buildChannelQuery(
                ChannelFilterState(sortOrder = ChannelSortOrder.QUALITY_DESC),
                preferred
            )
        ).map { it.stableKey }
        assertEquals(listOf("p1:us", "p1:in_hi", "p1:in_ta"), byQuality)
    }
}
