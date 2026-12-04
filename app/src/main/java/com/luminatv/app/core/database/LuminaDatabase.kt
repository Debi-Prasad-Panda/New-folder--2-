package com.luminatv.app.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.luminatv.app.core.database.converter.LuminaTypeConverters
import com.luminatv.app.core.database.dao.ChannelDao
import com.luminatv.app.core.database.dao.EpgDao
import com.luminatv.app.core.database.dao.ProfileDao
import com.luminatv.app.core.database.dao.StreamHealthDao
import com.luminatv.app.core.database.dao.UserLibraryDao
import com.luminatv.app.core.database.dao.VodDao
import com.luminatv.app.core.database.entity.ChannelEntity
import com.luminatv.app.core.database.entity.ChannelFtsEntity
import com.luminatv.app.core.database.entity.ChannelLanguageCrossRef
import com.luminatv.app.core.database.entity.CustomListEntity
import com.luminatv.app.core.database.entity.CustomListItemEntity
import com.luminatv.app.core.database.entity.EpgProgramEntity
import com.luminatv.app.core.database.entity.FavoriteEntity
import com.luminatv.app.core.database.entity.IptvProfileEntity
import com.luminatv.app.core.database.entity.ManualLanguageOverrideEntity
import com.luminatv.app.core.database.entity.SavedFilterPresetEntity
import com.luminatv.app.core.database.entity.SeriesEntity
import com.luminatv.app.core.database.entity.StreamHealthEntity
import com.luminatv.app.core.database.entity.VodEntity
import com.luminatv.app.core.database.entity.WatchHistoryEntity

@Database(
    entities = [
        ChannelEntity::class,
        ChannelLanguageCrossRef::class,
        ChannelFtsEntity::class,
        EpgProgramEntity::class,
        ManualLanguageOverrideEntity::class,
        FavoriteEntity::class,
        WatchHistoryEntity::class,
        SavedFilterPresetEntity::class,
        CustomListEntity::class,
        CustomListItemEntity::class,
        IptvProfileEntity::class,
        StreamHealthEntity::class,
        VodEntity::class,
        SeriesEntity::class
    ],
    version = 2,
    exportSchema = true
)
@TypeConverters(LuminaTypeConverters::class)
abstract class LuminaDatabase : RoomDatabase() {
    abstract fun channelDao(): ChannelDao
    abstract fun epgDao(): EpgDao
    abstract fun userLibraryDao(): UserLibraryDao
    abstract fun profileDao(): ProfileDao
    abstract fun streamHealthDao(): StreamHealthDao
    abstract fun vodDao(): VodDao

    companion object {
        const val DATABASE_NAME = "luminatv.db"
    }
}
