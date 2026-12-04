package com.luminatv.app.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import com.luminatv.app.core.database.entity.ChannelEntity
import com.luminatv.app.core.database.entity.ChannelLanguageCrossRef
import com.luminatv.app.core.database.entity.EpgProgramEntity
import com.luminatv.app.core.database.entity.FavoriteEntity
import com.luminatv.app.core.database.entity.IptvProfileEntity
import com.luminatv.app.core.database.entity.ManualLanguageOverrideEntity
import com.luminatv.app.core.database.entity.StreamHealthEntity
import com.luminatv.app.core.database.entity.WatchHistoryEntity
import com.luminatv.app.core.database.model.CategoryFacetRow
import com.luminatv.app.core.database.model.ChannelHealthRow
import com.luminatv.app.core.database.model.ChannelQueryRow
import com.luminatv.app.core.database.model.CountryFacetRow
import com.luminatv.app.core.database.model.LanguageFacetRow
import com.luminatv.app.core.model.LanguageResolutionSource
import kotlinx.coroutines.flow.Flow

@Dao
interface ChannelDao {

    @RawQuery(
        observedEntities = [
            ChannelEntity::class,
            ChannelLanguageCrossRef::class,
            FavoriteEntity::class,
            WatchHistoryEntity::class,
            StreamHealthEntity::class,
            EpgProgramEntity::class,
            ManualLanguageOverrideEntity::class,
            IptvProfileEntity::class
        ]
    )
    fun observeChannelsRaw(query: SupportSQLiteQuery): Flow<List<ChannelQueryRow>>

    @RawQuery
    suspend fun getChannelsRaw(query: SupportSQLiteQuery): List<ChannelQueryRow>

    @RawQuery(
        observedEntities = [
            ChannelEntity::class,
            ChannelLanguageCrossRef::class,
            FavoriteEntity::class,
            StreamHealthEntity::class,
            EpgProgramEntity::class,
            ManualLanguageOverrideEntity::class,
            IptvProfileEntity::class
        ]
    )
    fun observeLanguageFacetsRaw(query: SupportSQLiteQuery): Flow<List<LanguageFacetRow>>

    @RawQuery(
        observedEntities = [
            ChannelEntity::class,
            ChannelLanguageCrossRef::class,
            FavoriteEntity::class,
            StreamHealthEntity::class,
            EpgProgramEntity::class,
            IptvProfileEntity::class
        ]
    )
    fun observeCountryFacetsRaw(query: SupportSQLiteQuery): Flow<List<CountryFacetRow>>

    @RawQuery(
        observedEntities = [
            ChannelEntity::class,
            ChannelLanguageCrossRef::class,
            FavoriteEntity::class,
            StreamHealthEntity::class,
            EpgProgramEntity::class,
            IptvProfileEntity::class
        ]
    )
    fun observeCategoryFacetsRaw(query: SupportSQLiteQuery): Flow<List<CategoryFacetRow>>

    @Query(
        """
        SELECT c.*,
            (SELECT GROUP_CONCAT(cl2.language_code || ':' || cl2.priority_index, ',')
             FROM channel_languages cl2
             WHERE cl2.channel_stable_key = c.stable_key) AS language_codes_csv,
            EXISTS (SELECT 1 FROM manual_language_overrides mlo WHERE mlo.channel_stable_key = c.stable_key) AS has_manual_override,
            (f.channel_stable_key IS NOT NULL) AS is_favorite,
            f.sort_order AS favorite_sort_order,
            sh.status AS health_status,
            wh.last_watched_at AS last_watched_at,
            wh.watch_count AS watch_count
        FROM channels c
        LEFT JOIN favorites f ON f.channel_stable_key = c.stable_key
        LEFT JOIN watch_history wh ON wh.channel_stable_key = c.stable_key
        LEFT JOIN stream_health sh ON sh.channel_stable_key = c.stable_key
        WHERE c.stable_key = :stableKey
        LIMIT 1
        """
    )
    fun observeChannelRow(stableKey: String): Flow<ChannelQueryRow?>

    @Query(
        """
        SELECT c.*,
            (SELECT GROUP_CONCAT(cl2.language_code || ':' || cl2.priority_index, ',')
             FROM channel_languages cl2
             WHERE cl2.channel_stable_key = c.stable_key) AS language_codes_csv,
            EXISTS (SELECT 1 FROM manual_language_overrides mlo WHERE mlo.channel_stable_key = c.stable_key) AS has_manual_override,
            (f.channel_stable_key IS NOT NULL) AS is_favorite,
            f.sort_order AS favorite_sort_order,
            sh.status AS health_status,
            wh.last_watched_at AS last_watched_at,
            wh.watch_count AS watch_count
        FROM channels c
        LEFT JOIN favorites f ON f.channel_stable_key = c.stable_key
        LEFT JOIN watch_history wh ON wh.channel_stable_key = c.stable_key
        LEFT JOIN stream_health sh ON sh.channel_stable_key = c.stable_key
        WHERE c.stable_key = :stableKey
        LIMIT 1
        """
    )
    suspend fun getChannelRow(stableKey: String): ChannelQueryRow?

    @Query(
        """
        SELECT c.*,
            (SELECT GROUP_CONCAT(cl2.language_code || ':' || cl2.priority_index, ',')
             FROM channel_languages cl2
             WHERE cl2.channel_stable_key = c.stable_key) AS language_codes_csv,
            EXISTS (SELECT 1 FROM manual_language_overrides mlo WHERE mlo.channel_stable_key = c.stable_key) AS has_manual_override,
            1 AS is_favorite,
            f.sort_order AS favorite_sort_order,
            sh.status AS health_status,
            wh.last_watched_at AS last_watched_at,
            wh.watch_count AS watch_count
        FROM channels c
        INNER JOIN favorites f ON f.channel_stable_key = c.stable_key
        LEFT JOIN watch_history wh ON wh.channel_stable_key = c.stable_key
        LEFT JOIN stream_health sh ON sh.channel_stable_key = c.stable_key
        WHERE (:profileId IS NULL OR c.profile_id = :profileId)
        ORDER BY f.sort_order ASC, f.added_at_epoch_ms ASC, c.name COLLATE NOCASE ASC
        """
    )
    fun observeFavoriteChannelRows(profileId: String?): Flow<List<ChannelQueryRow>>

    @Query(
        """
        SELECT c.*,
            (SELECT GROUP_CONCAT(cl2.language_code || ':' || cl2.priority_index, ',')
             FROM channel_languages cl2
             WHERE cl2.channel_stable_key = c.stable_key) AS language_codes_csv,
            EXISTS (SELECT 1 FROM manual_language_overrides mlo WHERE mlo.channel_stable_key = c.stable_key) AS has_manual_override,
            (f.channel_stable_key IS NOT NULL) AS is_favorite,
            f.sort_order AS favorite_sort_order,
            sh.status AS health_status,
            wh.last_watched_at AS last_watched_at,
            wh.watch_count AS watch_count
        FROM channels c
        INNER JOIN watch_history wh ON wh.channel_stable_key = c.stable_key
        LEFT JOIN favorites f ON f.channel_stable_key = c.stable_key
        LEFT JOIN stream_health sh ON sh.channel_stable_key = c.stable_key
        WHERE (:profileId IS NULL OR c.profile_id = :profileId)
        ORDER BY wh.last_watched_at DESC, c.name COLLATE NOCASE ASC
        LIMIT :limit
        """
    )
    fun observeRecentlyWatchedRows(profileId: String?, limit: Int): Flow<List<ChannelQueryRow>>

    @Query(
        """
        SELECT c.*,
            (SELECT GROUP_CONCAT(cl2.language_code || ':' || cl2.priority_index, ',')
             FROM channel_languages cl2
             WHERE cl2.channel_stable_key = c.stable_key) AS language_codes_csv,
            EXISTS (SELECT 1 FROM manual_language_overrides mlo WHERE mlo.channel_stable_key = c.stable_key) AS has_manual_override,
            (f.channel_stable_key IS NOT NULL) AS is_favorite,
            f.sort_order AS favorite_sort_order,
            sh.status AS health_status,
            wh.last_watched_at AS last_watched_at,
            wh.watch_count AS watch_count
        FROM channels c
        INNER JOIN custom_list_items cli ON cli.channel_stable_key = c.stable_key
        LEFT JOIN favorites f ON f.channel_stable_key = c.stable_key
        LEFT JOIN watch_history wh ON wh.channel_stable_key = c.stable_key
        LEFT JOIN stream_health sh ON sh.channel_stable_key = c.stable_key
        WHERE cli.list_id = :listId
        ORDER BY cli.sort_order ASC, cli.added_at_epoch_ms ASC, c.name COLLATE NOCASE ASC
        """
    )
    fun observeCustomListChannelRows(listId: Long): Flow<List<ChannelQueryRow>>

    @Query("SELECT * FROM channels WHERE stable_key = :stableKey LIMIT 1")
    suspend fun getChannelByKey(stableKey: String): ChannelEntity?

    @Query("SELECT COUNT(*) FROM channels WHERE (:profileId IS NULL OR profile_id = :profileId)")
    fun observeChannelCount(profileId: String?): Flow<Int>

    @Query("SELECT * FROM channels WHERE profile_id = :profileId ORDER BY COALESCE(channel_number, 2147483647) ASC, name COLLATE NOCASE ASC")
    suspend fun getChannelsForProfile(profileId: String): List<ChannelEntity>

    @Query("SELECT stable_key, profile_id, stream_url, headers_json FROM channels WHERE profile_id = :profileId ORDER BY COALESCE(channel_number, 2147483647) ASC, name COLLATE NOCASE ASC")
    suspend fun getHealthTargetsForProfile(profileId: String): List<ChannelHealthRow>

    @Query("SELECT * FROM channel_languages WHERE channel_stable_key = :stableKey ORDER BY priority_index ASC")
    suspend fun getLanguagesForChannel(stableKey: String): List<ChannelLanguageCrossRef>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChannels(channels: List<ChannelEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChannelLanguages(refs: List<ChannelLanguageCrossRef>)

    @Query("DELETE FROM channels WHERE profile_id = :profileId")
    suspend fun deleteChannelsForProfile(profileId: String)

    @Query("DELETE FROM channel_languages WHERE channel_stable_key = :stableKey")
    suspend fun deleteLanguagesForChannel(stableKey: String)

    @Query("UPDATE channels SET language_resolution_source = :source WHERE stable_key = :stableKey")
    suspend fun updateLanguageResolutionSource(stableKey: String, source: LanguageResolutionSource)

    @Query("SELECT * FROM manual_language_overrides WHERE profile_id = :profileId")
    suspend fun getManualOverridesForProfile(profileId: String): List<ManualLanguageOverrideEntity>

    @Query("SELECT * FROM manual_language_overrides WHERE channel_stable_key = :stableKey LIMIT 1")
    suspend fun getManualOverride(stableKey: String): ManualLanguageOverrideEntity?

    @Upsert
    suspend fun upsertManualOverride(override: ManualLanguageOverrideEntity)

    @Query("DELETE FROM manual_language_overrides WHERE channel_stable_key = :stableKey")
    suspend fun deleteManualOverride(stableKey: String)

    @Query("DELETE FROM manual_language_overrides WHERE profile_id = :profileId")
    suspend fun deleteManualOverridesForProfile(profileId: String)
}
