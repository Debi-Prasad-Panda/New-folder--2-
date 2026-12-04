package com.luminatv.app.core.database

import android.content.Context
import androidx.room.Room
import com.luminatv.app.core.database.dao.ChannelDao
import com.luminatv.app.core.database.dao.EpgDao
import com.luminatv.app.core.database.dao.ProfileDao
import com.luminatv.app.core.database.dao.StreamHealthDao
import com.luminatv.app.core.database.dao.UserLibraryDao
import com.luminatv.app.core.database.dao.VodDao
import com.luminatv.app.core.database.query.FilterQueryBuilder
import com.luminatv.app.core.database.query.FilterQueryBuilderImpl
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideLuminaDatabase(
        @ApplicationContext context: Context
    ): LuminaDatabase {
        return Room.databaseBuilder(
            context,
            LuminaDatabase::class.java,
            LuminaDatabase.DATABASE_NAME
        )
            .fallbackToDestructiveMigration()
            .build()
    }

    @Provides
    fun provideChannelDao(db: LuminaDatabase): ChannelDao = db.channelDao()

    @Provides
    fun provideEpgDao(db: LuminaDatabase): EpgDao = db.epgDao()

    @Provides
    fun provideUserLibraryDao(db: LuminaDatabase): UserLibraryDao = db.userLibraryDao()

    @Provides
    fun provideProfileDao(db: LuminaDatabase): ProfileDao = db.profileDao()

    @Provides
    fun provideStreamHealthDao(db: LuminaDatabase): StreamHealthDao = db.streamHealthDao()

    @Provides
    fun provideVodDao(db: LuminaDatabase): VodDao = db.vodDao()

    @Provides
    @Singleton
    fun provideFilterQueryBuilder(): FilterQueryBuilder = FilterQueryBuilderImpl()
}
