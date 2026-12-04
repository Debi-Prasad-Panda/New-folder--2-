package com.luminatv.app.core.database.query

import androidx.sqlite.db.SupportSQLiteQuery
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.LanguageCode

interface FilterQueryBuilder {
    fun buildChannelQuery(
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>
    ): SupportSQLiteQuery

    fun buildLanguageCountQuery(
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>
    ): SupportSQLiteQuery

    fun buildCountryCountQuery(
        filter: ChannelFilterState
    ): SupportSQLiteQuery

    fun buildCategoryCountQuery(
        filter: ChannelFilterState
    ): SupportSQLiteQuery

    fun buildChannelQuery(
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>,
        profileId: String?,
        nowEpochMs: Long
    ): SupportSQLiteQuery = buildChannelQuery(filter, preferredLanguages)

    fun buildLanguageCountQuery(
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>,
        profileId: String?,
        nowEpochMs: Long
    ): SupportSQLiteQuery = buildLanguageCountQuery(filter, preferredLanguages)

    fun buildCountryCountQuery(
        filter: ChannelFilterState,
        profileId: String?,
        nowEpochMs: Long
    ): SupportSQLiteQuery = buildCountryCountQuery(filter)

    fun buildCountryCountQuery(
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>
    ): SupportSQLiteQuery = buildCountryCountQuery(filter)

    fun buildCountryCountQuery(
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>,
        profileId: String?,
        nowEpochMs: Long
    ): SupportSQLiteQuery = buildCountryCountQuery(filter, preferredLanguages)

    fun buildCategoryCountQuery(
        filter: ChannelFilterState,
        profileId: String?,
        nowEpochMs: Long
    ): SupportSQLiteQuery = buildCategoryCountQuery(filter)

    fun buildCategoryCountQuery(
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>
    ): SupportSQLiteQuery = buildCategoryCountQuery(filter)

    fun buildCategoryCountQuery(
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>,
        profileId: String?,
        nowEpochMs: Long
    ): SupportSQLiteQuery = buildCategoryCountQuery(filter, preferredLanguages)
}
