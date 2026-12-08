package com.luminatv.app.core.database.query

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelSortOrder
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageMatchMode
import com.luminatv.app.core.model.StreamHealthStatus
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FilterQueryBuilderImpl(
    private val clock: () -> Long
) : FilterQueryBuilder {

    @Inject
    constructor() : this({ System.currentTimeMillis() })

    override fun buildChannelQuery(
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>
    ): SupportSQLiteQuery = buildChannelQuery(
        filter = filter,
        preferredLanguages = preferredLanguages,
        profileId = null,
        nowEpochMs = clock()
    )

    override fun buildLanguageCountQuery(
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>
    ): SupportSQLiteQuery = buildLanguageCountQuery(
        filter = filter,
        preferredLanguages = preferredLanguages,
        profileId = null,
        nowEpochMs = clock()
    )

    override fun buildCountryCountQuery(
        filter: ChannelFilterState
    ): SupportSQLiteQuery = buildCountryCountQueryInternal(
        filter = filter,
        preferredLanguages = null,
        profileId = null,
        nowEpochMs = clock()
    )

    override fun buildCountryCountQuery(
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>
    ): SupportSQLiteQuery = buildCountryCountQueryInternal(
        filter = filter,
        preferredLanguages = preferredLanguages,
        profileId = null,
        nowEpochMs = clock()
    )

    override fun buildCategoryCountQuery(
        filter: ChannelFilterState
    ): SupportSQLiteQuery = buildCategoryCountQueryInternal(
        filter = filter,
        preferredLanguages = null,
        profileId = null,
        nowEpochMs = clock()
    )

    override fun buildCategoryCountQuery(
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>
    ): SupportSQLiteQuery = buildCategoryCountQueryInternal(
        filter = filter,
        preferredLanguages = preferredLanguages,
        profileId = null,
        nowEpochMs = clock()
    )

    override fun buildChannelQuery(
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>,
        profileId: String?,
        nowEpochMs: Long
    ): SupportSQLiteQuery {
        val args = mutableListOf<Any>()
        val sql = StringBuilder()

        sql.append(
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
            WHERE 
            """.trimIndent()
        )

        appendProfileScope(sql, args, profileId)
        appendCommonFilters(
            sql = sql,
            args = args,
            filter = filter,
            preferredLanguages = preferredLanguages,
            nowEpochMs = nowEpochMs,
            includeLanguageFilter = true,
            includeCountryFilter = true,
            includeCategoryFilter = true
        )
        appendSortOrder(sql, args, filter.sortOrder, preferredLanguages)

        return SimpleSQLiteQuery(sql.toString(), args.toTypedArray())
    }

    override fun buildLanguageCountQuery(
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>,
        profileId: String?,
        nowEpochMs: Long
    ): SupportSQLiteQuery {
        val args = mutableListOf<Any>()
        val sql = StringBuilder()
        val cleanPreferred = preferredLanguages.filter { it != LanguageCode.UNSPECIFIED }

        sql.append("SELECT cl.language_code AS language_code, ")
        sql.append("COUNT(DISTINCT c.stable_key) AS channel_count, ")
        if (cleanPreferred.isNotEmpty()) {
            sql.append("CASE WHEN cl.language_code IN (")
            appendPlaceholders(sql, cleanPreferred.size)
            cleanPreferred.forEach { args.add(it.name) }
            sql.append(") THEN 1 ELSE 0 END AS is_preferred ")
        } else {
            sql.append("0 AS is_preferred ")
        }
        sql.append(
            """
            FROM channels c
            INNER JOIN channel_languages cl ON cl.channel_stable_key = c.stable_key
            LEFT JOIN favorites f ON f.channel_stable_key = c.stable_key
            LEFT JOIN watch_history wh ON wh.channel_stable_key = c.stable_key
            LEFT JOIN stream_health sh ON sh.channel_stable_key = c.stable_key
            WHERE 
            """.trimIndent()
        )

        appendProfileScope(sql, args, profileId)
        appendCommonFilters(
            sql = sql,
            args = args,
            filter = filter,
            preferredLanguages = preferredLanguages,
            nowEpochMs = nowEpochMs,
            includeLanguageFilter = false,
            includeCountryFilter = true,
            includeCategoryFilter = true
        )
        if (filter.languageMatchMode == LanguageMatchMode.ONLY_PREFERRED) {
            if (cleanPreferred.isEmpty()) {
                sql.append(" AND 1 = 0")
            } else {
                sql.append(" AND cl.language_code IN (")
                appendPlaceholders(sql, cleanPreferred.size)
                cleanPreferred.forEach { args.add(it.name) }
                sql.append(")")
            }
        }

        sql.append(" GROUP BY cl.language_code")
        sql.append(" HAVING COUNT(DISTINCT c.stable_key) > 0")
        sql.append(
            " ORDER BY is_preferred DESC, " +
                "$LANGUAGE_PRIORITY_CASE_SQL ASC, " +
                "channel_count DESC, " +
                "cl.language_code ASC"
        )

        return SimpleSQLiteQuery(sql.toString(), args.toTypedArray())
    }

    override fun buildCountryCountQuery(
        filter: ChannelFilterState,
        profileId: String?,
        nowEpochMs: Long
    ): SupportSQLiteQuery = buildCountryCountQueryInternal(
        filter = filter,
        preferredLanguages = null,
        profileId = profileId,
        nowEpochMs = nowEpochMs
    )

    override fun buildCountryCountQuery(
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>,
        profileId: String?,
        nowEpochMs: Long
    ): SupportSQLiteQuery = buildCountryCountQueryInternal(
        filter = filter,
        preferredLanguages = preferredLanguages,
        profileId = profileId,
        nowEpochMs = nowEpochMs
    )

    private fun buildCountryCountQueryInternal(
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>?,
        profileId: String?,
        nowEpochMs: Long
    ): SupportSQLiteQuery {
        val args = mutableListOf<Any>()
        val sql = StringBuilder()

        sql.append(
            """
            SELECT UPPER(c.country_code) AS country_code,
                   COUNT(DISTINCT c.stable_key) AS channel_count
            FROM channels c
            LEFT JOIN favorites f ON f.channel_stable_key = c.stable_key
            LEFT JOIN watch_history wh ON wh.channel_stable_key = c.stable_key
            LEFT JOIN stream_health sh ON sh.channel_stable_key = c.stable_key
            WHERE 
            """.trimIndent()
        )

        appendProfileScope(sql, args, profileId)
        appendCommonFilters(
            sql = sql,
            args = args,
            filter = filter,
            preferredLanguages = preferredLanguages,
            nowEpochMs = nowEpochMs,
            includeLanguageFilter = true,
            includeCountryFilter = false,
            includeCategoryFilter = true
        )
        sql.append(" AND TRIM(c.country_code) != '' ")
        sql.append(
            """
            GROUP BY UPPER(c.country_code)
            HAVING COUNT(DISTINCT c.stable_key) > 0
            ORDER BY CASE WHEN UPPER(c.country_code) = 'IN' THEN 0 ELSE 1 END ASC,
                     channel_count DESC,
                     UPPER(c.country_code) ASC
            """.trimIndent()
        )

        return SimpleSQLiteQuery(sql.toString(), args.toTypedArray())
    }

    override fun buildCategoryCountQuery(
        filter: ChannelFilterState,
        profileId: String?,
        nowEpochMs: Long
    ): SupportSQLiteQuery = buildCategoryCountQueryInternal(
        filter = filter,
        preferredLanguages = null,
        profileId = profileId,
        nowEpochMs = nowEpochMs
    )

    override fun buildCategoryCountQuery(
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>,
        profileId: String?,
        nowEpochMs: Long
    ): SupportSQLiteQuery = buildCategoryCountQueryInternal(
        filter = filter,
        preferredLanguages = preferredLanguages,
        profileId = profileId,
        nowEpochMs = nowEpochMs
    )

    private fun buildCategoryCountQueryInternal(
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>?,
        profileId: String?,
        nowEpochMs: Long
    ): SupportSQLiteQuery {
        val args = mutableListOf<Any>()
        val sql = StringBuilder()

        sql.append(
            """
            SELECT c.normalized_category AS category,
                   COUNT(DISTINCT c.stable_key) AS channel_count
            FROM channels c
            LEFT JOIN favorites f ON f.channel_stable_key = c.stable_key
            LEFT JOIN watch_history wh ON wh.channel_stable_key = c.stable_key
            LEFT JOIN stream_health sh ON sh.channel_stable_key = c.stable_key
            WHERE 
            """.trimIndent()
        )

        appendProfileScope(sql, args, profileId)
        appendCommonFilters(
            sql = sql,
            args = args,
            filter = filter,
            preferredLanguages = preferredLanguages,
            nowEpochMs = nowEpochMs,
            includeLanguageFilter = true,
            includeCountryFilter = true,
            includeCategoryFilter = false
        )
        sql.append(" AND TRIM(c.normalized_category) != '' ")
        sql.append(
            """
            GROUP BY c.normalized_category
            HAVING COUNT(DISTINCT c.stable_key) > 0
            ORDER BY channel_count DESC,
                     c.normalized_category COLLATE NOCASE ASC
            """.trimIndent()
        )

        return SimpleSQLiteQuery(sql.toString(), args.toTypedArray())
    }

    private fun appendProfileScope(
        sql: StringBuilder,
        args: MutableList<Any>,
        profileId: String?
    ) {
        if (profileId != null) {
            sql.append("c.profile_id = ?")
            args.add(profileId)
        } else {
            sql.append(
                "(NOT EXISTS (SELECT 1 FROM iptv_profiles WHERE is_active = 1) " +
                    "OR c.profile_id = (SELECT id FROM iptv_profiles WHERE is_active = 1 LIMIT 1))"
            )
        }
    }

    private fun appendCommonFilters(
        sql: StringBuilder,
        args: MutableList<Any>,
        filter: ChannelFilterState,
        preferredLanguages: Set<LanguageCode>?,
        nowEpochMs: Long,
        includeLanguageFilter: Boolean,
        includeCountryFilter: Boolean,
        includeCategoryFilter: Boolean
    ) {
        if (includeLanguageFilter && filter.selectedLanguages.isNotEmpty()) {
            sql.append(" AND EXISTS (SELECT 1 FROM channel_languages cl WHERE cl.channel_stable_key = c.stable_key AND cl.language_code IN (")
            appendPlaceholders(sql, filter.selectedLanguages.size)
            filter.selectedLanguages.forEach { args.add(it.name) }
            sql.append("))")
        }

        if (filter.languageMatchMode == LanguageMatchMode.ONLY_PREFERRED && preferredLanguages != null) {
            val cleanPreferred = preferredLanguages.filter { it != LanguageCode.UNSPECIFIED }
            if (cleanPreferred.isEmpty()) {
                sql.append(" AND 1 = 0")
            } else {
                sql.append(" AND EXISTS (SELECT 1 FROM channel_languages cl_pref WHERE cl_pref.channel_stable_key = c.stable_key AND cl_pref.language_code IN (")
                appendPlaceholders(sql, cleanPreferred.size)
                cleanPreferred.forEach { args.add(it.name) }
                sql.append("))")
            }
        }

        if (includeCountryFilter && filter.selectedCountries.isNotEmpty()) {
            val countries = filter.selectedCountries
                .map { it.trim().uppercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }
            if (countries.isNotEmpty()) {
                sql.append(" AND UPPER(c.country_code) IN (")
                appendPlaceholders(sql, countries.size)
                countries.forEach { args.add(it) }
                sql.append(")")
            }
        }

        if (includeCategoryFilter && filter.selectedCategories.isNotEmpty()) {
            val categories = filter.selectedCategories
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }
            if (categories.isNotEmpty()) {
                sql.append(" AND LOWER(c.normalized_category) IN (")
                appendPlaceholders(sql, categories.size)
                categories.forEach { args.add(it) }
                sql.append(")")
            }
        }

        if (filter.selectedQualities.isNotEmpty()) {
            sql.append(" AND c.quality_tier IN (")
            appendPlaceholders(sql, filter.selectedQualities.size)
            filter.selectedQualities.forEach { args.add(it.name) }
            sql.append(")")
        }

        if (filter.requireHevc) {
            sql.append(" AND c.is_hevc = 1")
        }
        if (filter.require60Fps) {
            sql.append(" AND c.is_60_fps = 1")
        }
        if (filter.favoritesOnly) {
            sql.append(" AND f.channel_stable_key IS NOT NULL")
        }
        if (filter.hasEpgOnly) {
            sql.append(
                " AND EXISTS (SELECT 1 FROM epg_programs ep_has " +
                    "WHERE ep_has.profile_id = c.profile_id AND ep_has.epg_channel_id = c.epg_channel_id)"
            )
        }
        if (filter.verifiedOnlineOnly) {
            sql.append(" AND sh.status = ?")
            args.add(StreamHealthStatus.VERIFIED_ONLINE.name)
        }
        if (filter.hideLockedOrAdult) {
            sql.append(" AND c.is_adult_or_locked = 0")
        }

        val trimmedSearch = filter.searchQuery.trim()
        if (trimmedSearch.isNotEmpty()) {
            val ftsExpr = sanitizeFtsPrefixQuery(trimmedSearch)
            val likeArg = "%${escapeSqlLike(trimmedSearch.lowercase(Locale.ROOT))}%"

            sql.append(" AND (")
            if (ftsExpr != null) {
                sql.append("c.rowid IN (SELECT docid FROM channels_fts WHERE channels_fts MATCH ?) OR ")
                args.add(ftsExpr)
            }
            sql.append("LOWER(c.name) LIKE ? ESCAPE '\\' ")
            args.add(likeArg)
            sql.append("OR LOWER(COALESCE(c.call_sign, '')) LIKE ? ESCAPE '\\' ")
            args.add(likeArg)
            sql.append("OR LOWER(c.normalized_category) LIKE ? ESCAPE '\\' ")
            args.add(likeArg)
            sql.append("OR LOWER(c.group_title) LIKE ? ESCAPE '\\' ")
            args.add(likeArg)
            sql.append("OR c.channel_number_text LIKE ? ESCAPE '\\' ")
            args.add(likeArg)
            sql.append(
                "OR EXISTS (" +
                    "SELECT 1 FROM epg_programs ep_s " +
                    "WHERE ep_s.profile_id = c.profile_id " +
                    "AND ep_s.epg_channel_id = c.epg_channel_id " +
                    "AND ep_s.start_time_epoch_ms <= ? " +
                    "AND ep_s.end_time_epoch_ms > ? " +
                    "AND LOWER(ep_s.title) LIKE ? ESCAPE '\\'" +
                    ")"
            )
            args.add(nowEpochMs)
            args.add(nowEpochMs)
            args.add(likeArg)
            sql.append(")")
        }
    }

    private fun appendSortOrder(
        sql: StringBuilder,
        args: MutableList<Any>,
        sortOrder: ChannelSortOrder,
        preferredLanguages: Set<LanguageCode>
    ) {
        sql.append(" ORDER BY ")
        when (sortOrder) {
            ChannelSortOrder.INDIA_FIRST -> {
                sql.append("CASE WHEN UPPER(c.country_code) = 'IN' THEN 0 ELSE 1 END ASC, ")
                val cleanPreferred = preferredLanguages.filter { it != LanguageCode.UNSPECIFIED }
                if (cleanPreferred.isNotEmpty()) {
                    sql.append("CASE WHEN EXISTS (SELECT 1 FROM channel_languages cl_p WHERE cl_p.channel_stable_key = c.stable_key AND cl_p.language_code IN (")
                    appendPlaceholders(sql, cleanPreferred.size)
                    cleanPreferred.forEach { args.add(it.name) }
                    sql.append(")) THEN 0 ELSE 1 END ASC, ")
                }
                sql.append(
                    "COALESCE((SELECT MIN($CHANNEL_LANG_PRIORITY_CASE_SQL) " +
                        "FROM channel_languages cl_r WHERE cl_r.channel_stable_key = c.stable_key), 999) ASC, "
                )
                sql.append("COALESCE(c.channel_number, 2147483647) ASC, c.name COLLATE NOCASE ASC")
            }

            ChannelSortOrder.CHANNEL_NUMBER -> {
                sql.append("COALESCE(c.channel_number, 2147483647) ASC, c.name COLLATE NOCASE ASC")
            }

            ChannelSortOrder.NAME_ASC -> {
                sql.append("c.name COLLATE NOCASE ASC, COALESCE(c.channel_number, 2147483647) ASC")
            }

            ChannelSortOrder.RECENTLY_WATCHED -> {
                sql.append("CASE WHEN wh.last_watched_at IS NULL THEN 1 ELSE 0 END ASC, ")
                sql.append("COALESCE(wh.last_watched_at, 0) DESC, c.name COLLATE NOCASE ASC")
            }

            ChannelSortOrder.MOST_WATCHED -> {
                sql.append("COALESCE(wh.watch_count, 0) DESC, COALESCE(wh.last_watched_at, 0) DESC, c.name COLLATE NOCASE ASC")
            }

            ChannelSortOrder.QUALITY_DESC -> {
                sql.append(
                    "CASE c.quality_tier " +
                        "WHEN 'UHD_4K' THEN 4 " +
                        "WHEN 'FHD_1080P' THEN 3 " +
                        "WHEN 'HD_720P' THEN 2 " +
                        "WHEN 'SD' THEN 1 " +
                        "ELSE 0 END DESC, "
                )
                sql.append("c.is_60_fps DESC, c.is_hevc DESC, c.name COLLATE NOCASE ASC")
            }
        }
    }

    private fun appendPlaceholders(sql: StringBuilder, count: Int) {
        for (i in 0 until count) {
            if (i > 0) sql.append(", ")
            sql.append("?")
        }
    }

    internal companion object {
        private val FTS_TOKEN_REGEX = Regex("[\\p{L}\\p{N}]+")

        internal fun sanitizeFtsPrefixQuery(raw: String): String? {
            val tokens = FTS_TOKEN_REGEX.findAll(raw.trim())
                .map { it.value.lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }
                .map { "$it*" }
                .toList()
            return if (tokens.isEmpty()) null else tokens.joinToString(" ")
        }

        internal fun escapeSqlLike(raw: String): String {
            return buildString(raw.length) {
                for (ch in raw) {
                    when (ch) {
                        '\\', '%', '_' -> {
                            append('\\')
                            append(ch)
                        }
                        else -> append(ch)
                    }
                }
            }
        }

        private const val LANGUAGE_PRIORITY_CASE_SQL =
            "CASE cl.language_code " +
                "WHEN 'HINDI' THEN 1 " +
                "WHEN 'ENGLISH' THEN 2 " +
                "WHEN 'TAMIL' THEN 3 " +
                "WHEN 'TELUGU' THEN 4 " +
                "WHEN 'MALAYALAM' THEN 5 " +
                "WHEN 'KANNADA' THEN 6 " +
                "WHEN 'BENGALI' THEN 7 " +
                "WHEN 'MARATHI' THEN 8 " +
                "WHEN 'PUNJABI' THEN 9 " +
                "WHEN 'GUJARATI' THEN 10 " +
                "WHEN 'ODIA' THEN 11 " +
                "WHEN 'URDU' THEN 12 " +
                "WHEN 'ASSAMESE' THEN 13 " +
                "WHEN 'BHOJPURI' THEN 14 " +
                "WHEN 'UNSPECIFIED' THEN 10000 " +
                "ELSE 1000 END"

        private const val CHANNEL_LANG_PRIORITY_CASE_SQL =
            "CASE cl_r.language_code " +
                "WHEN 'HINDI' THEN 1 " +
                "WHEN 'ENGLISH' THEN 2 " +
                "WHEN 'TAMIL' THEN 3 " +
                "WHEN 'TELUGU' THEN 4 " +
                "WHEN 'MALAYALAM' THEN 5 " +
                "WHEN 'KANNADA' THEN 6 " +
                "WHEN 'BENGALI' THEN 7 " +
                "WHEN 'MARATHI' THEN 8 " +
                "WHEN 'PUNJABI' THEN 9 " +
                "WHEN 'GUJARATI' THEN 10 " +
                "WHEN 'ODIA' THEN 11 " +
                "WHEN 'URDU' THEN 12 " +
                "WHEN 'ASSAMESE' THEN 13 " +
                "WHEN 'BHOJPURI' THEN 14 " +
                "ELSE 999 END"
    }
}
