package com.luminatv.app.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.luminatv.app.core.database.entity.CustomListEntity
import com.luminatv.app.core.database.entity.CustomListItemEntity
import com.luminatv.app.core.database.entity.FavoriteEntity
import com.luminatv.app.core.database.entity.SavedFilterPresetEntity
import com.luminatv.app.core.database.entity.WatchHistoryEntity
import com.luminatv.app.core.database.model.CustomListWithCountRow
import kotlinx.coroutines.flow.Flow

@Dao
interface UserLibraryDao {

    // Favorites
    @Query("SELECT * FROM favorites WHERE (:profileId IS NULL OR profile_id = :profileId) ORDER BY sort_order ASC, added_at_epoch_ms ASC")
    fun observeFavorites(profileId: String?): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites WHERE channel_stable_key = :stableKey LIMIT 1")
    suspend fun getFavorite(stableKey: String): FavoriteEntity?

    @Query("SELECT COALESCE(MAX(sort_order), -1) FROM favorites WHERE profile_id = :profileId")
    suspend fun getMaxFavoriteSortOrder(profileId: String): Int

    @Upsert
    suspend fun upsertFavorite(favorite: FavoriteEntity)

    @Upsert
    suspend fun upsertFavorites(favorites: List<FavoriteEntity>)

    @Query("DELETE FROM favorites WHERE channel_stable_key = :stableKey")
    suspend fun deleteFavorite(stableKey: String)

    @Query("DELETE FROM favorites WHERE profile_id = :profileId")
    suspend fun deleteFavoritesForProfile(profileId: String)

    // Watch History
    @Query("SELECT * FROM watch_history WHERE (:profileId IS NULL OR profile_id = :profileId) ORDER BY last_watched_at DESC LIMIT :limit")
    fun observeRecentlyWatched(profileId: String?, limit: Int): Flow<List<WatchHistoryEntity>>

    @Query("SELECT * FROM watch_history WHERE channel_stable_key = :stableKey LIMIT 1")
    suspend fun getWatchHistory(stableKey: String): WatchHistoryEntity?

    @Upsert
    suspend fun upsertWatchHistory(entry: WatchHistoryEntity)

    @Query("DELETE FROM watch_history WHERE (:profileId IS NULL OR profile_id = :profileId)")
    suspend fun clearWatchHistory(profileId: String?)

    // Saved Filter Presets
    @Query("SELECT * FROM saved_filter_presets ORDER BY is_pinned DESC, sort_order ASC, created_at_epoch_ms DESC")
    fun observeSavedPresets(): Flow<List<SavedFilterPresetEntity>>

    @Query("SELECT COALESCE(MAX(sort_order), -1) FROM saved_filter_presets")
    suspend fun getMaxPresetSortOrder(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPreset(preset: SavedFilterPresetEntity): Long

    @Query("UPDATE saved_filter_presets SET is_pinned = :isPinned WHERE id = :id")
    suspend fun updatePresetPinned(id: Long, isPinned: Boolean)

    @Query("UPDATE saved_filter_presets SET name = :name WHERE id = :id")
    suspend fun renamePreset(id: Long, name: String)

    @Query("DELETE FROM saved_filter_presets WHERE id = :id")
    suspend fun deletePreset(id: Long)

    // Custom Lists
    @Query(
        """
        SELECT cl.id, cl.name, cl.sort_order, cl.created_at_epoch_ms,
            COUNT(cli.channel_stable_key) AS channel_count
        FROM custom_lists cl
        LEFT JOIN custom_list_items cli ON cli.list_id = cl.id
        GROUP BY cl.id
        ORDER BY cl.sort_order ASC, cl.created_at_epoch_ms ASC
        """
    )
    fun observeCustomLists(): Flow<List<CustomListWithCountRow>>

    @Query("SELECT channel_stable_key FROM custom_list_items WHERE list_id = :listId ORDER BY sort_order ASC, added_at_epoch_ms ASC")
    fun observeCustomListKeys(listId: Long): Flow<List<String>>

    @Query("SELECT * FROM custom_list_items WHERE list_id = :listId ORDER BY sort_order ASC, added_at_epoch_ms ASC")
    suspend fun getCustomListItems(listId: Long): List<CustomListItemEntity>

    @Query("SELECT COALESCE(MAX(sort_order), -1) FROM custom_lists")
    suspend fun getMaxCustomListSortOrder(): Int

    @Query("SELECT COALESCE(MAX(sort_order), -1) FROM custom_list_items WHERE list_id = :listId")
    suspend fun getMaxCustomListItemSortOrder(listId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCustomList(list: CustomListEntity): Long

    @Query("UPDATE custom_lists SET name = :name WHERE id = :listId")
    suspend fun renameCustomList(listId: Long, name: String)

    @Query("DELETE FROM custom_lists WHERE id = :listId")
    suspend fun deleteCustomList(listId: Long)

    @Upsert
    suspend fun upsertCustomListItem(item: CustomListItemEntity)

    @Upsert
    suspend fun upsertCustomListItems(items: List<CustomListItemEntity>)

    @Query("DELETE FROM custom_list_items WHERE list_id = :listId AND channel_stable_key = :stableKey")
    suspend fun deleteCustomListItem(listId: Long, stableKey: String)

    @Query("DELETE FROM custom_list_items WHERE channel_stable_key LIKE :escapedProfilePrefix || '%' ESCAPE '\\'")
    suspend fun deleteCustomListItemsByProfilePrefix(escapedProfilePrefix: String)
}
