package com.luminatv.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.PrimaryKey

@Fts4(
    contentEntity = ChannelEntity::class,
    tokenizer = FtsOptions.TOKENIZER_UNICODE61
)
@Entity(tableName = "channels_fts")
data class ChannelFtsEntity(
    @PrimaryKey
    @ColumnInfo(name = "rowid")
    val rowId: Int = 0,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "call_sign")
    val callSign: String?,
    @ColumnInfo(name = "channel_number_text")
    val channelNumberText: String,
    @ColumnInfo(name = "group_title")
    val groupTitle: String,
    @ColumnInfo(name = "normalized_category")
    val normalizedCategory: String
)
