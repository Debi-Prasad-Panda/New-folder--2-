package com.luminatv.app.data.repository

import androidx.room.withTransaction
import com.luminatv.app.core.database.LuminaDatabase
import com.luminatv.app.core.database.converter.DatabaseJsonSerializer
import com.luminatv.app.core.database.dao.ChannelDao
import com.luminatv.app.core.database.dao.EpgDao
import com.luminatv.app.core.database.dao.ProfileDao
import com.luminatv.app.core.database.dao.StreamHealthDao
import com.luminatv.app.core.database.dao.UserLibraryDao
import com.luminatv.app.core.database.entity.ChannelEntity
import com.luminatv.app.core.database.entity.ChannelLanguageCrossRef
import com.luminatv.app.core.database.entity.CustomListEntity
import com.luminatv.app.core.database.entity.CustomListItemEntity
import com.luminatv.app.core.database.entity.EpgProgramEntity
import com.luminatv.app.core.database.entity.FavoriteEntity
import com.luminatv.app.core.database.entity.ManualLanguageOverrideEntity
import com.luminatv.app.core.database.entity.SavedFilterPresetEntity
import com.luminatv.app.core.database.entity.StreamHealthEntity
import com.luminatv.app.core.database.entity.WatchHistoryEntity
import com.luminatv.app.core.database.model.ChannelQueryRow
import com.luminatv.app.core.database.query.FilterQueryBuilder
import com.luminatv.app.core.model.CategoryFacetCount
import com.luminatv.app.core.model.ChannelFilterState
import com.luminatv.app.core.model.ChannelSummary
import com.luminatv.app.core.model.CountryFacetCount
import com.luminatv.app.core.model.EpgProgram
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageFacetCount
import com.luminatv.app.core.model.LanguageResolutionSource
import com.luminatv.app.core.model.RawChannel
import com.luminatv.app.core.model.SavedFilterPreset
import com.luminatv.app.core.model.StreamHealthStatus
import com.luminatv.app.data.classifier.CategoryNormalizer
import com.luminatv.app.data.classifier.CountryNormalizer
import com.luminatv.app.data.classifier.LanguageResolver
import com.luminatv.app.data.classifier.QualityNormalizer
import com.luminatv.app.data.preferences.UserPreferencesRepository
import com.luminatv.app.data.sync.ChannelStableKeyGenerator
import com.luminatv.app.data.sync.ClassifiedChannelRecord
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class ChannelRepositoryImpl internal constructor(
    private val database: LuminaDatabase,
    private val channelDao: ChannelDao,
    private val epgDao: EpgDao,
    private val userLibraryDao: UserLibraryDao,
    private val profileDao: ProfileDao,
    private val streamHealthDao: StreamHealthDao,
    private val filterQueryBuilder: FilterQueryBuilder,
    private val languageResolver: LanguageResolver,
    private val countryNormalizer: CountryNormalizer,
    private val categoryNormalizer: CategoryNormalizer,
    private val qualityNormalizer: QualityNormalizer,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val clock: () -> Long = { System.currentTimeMillis() }
) : ChannelRepository {

    @Inject
    constructor(
        database: LuminaDatabase,
        channelDao: ChannelDao,
        epgDao: EpgDao,
        userLibraryDao: UserLibraryDao,
        profileDao: ProfileDao,
        streamHealthDao: StreamHealthDao,
        filterQueryBuilder: FilterQueryBuilder,
        languageResolver: LanguageResolver,
        countryNormalizer: CountryNormalizer,
        categoryNormalizer: CategoryNormalizer,
        qualityNormalizer: QualityNormalizer,
        userPreferencesRepository: UserPreferencesRepository
    ) : this(
        database = database,
        channelDao = channelDao,
        epgDao = epgDao,
        userLibraryDao = userLibraryDao,
        profileDao = profileDao,
        streamHealthDao = streamHealthDao,
        filterQueryBuilder = filterQueryBuilder,
        languageResolver = languageResolver,
        countryNormalizer = countryNormalizer,
        categoryNormalizer = categoryNormalizer,
        qualityNormalizer = qualityNormalizer,
        userPreferencesRepository = userPreferencesRepository,
        clock = { System.currentTimeMillis() }
    )

    private val preferredLanguagesFlow: Flow<Set<LanguageCode>> =
        userPreferencesRepository.preferences
            .map { it.preferredLanguages }
            .distinctUntilChanged()

    override fun observeFilteredChannels(filter: ChannelFilterState): Flow<List<ChannelSummary>> {
        return combine(
            profileDao.observeActiveProfileId(),
            preferredLanguagesFlow
        ) { activeProfileId, preferredLanguages ->
            activeProfileId to preferredLanguages
        }.flatMapLatest { (activeProfileId, preferredLanguages) ->
            val nowMs = clock()
            val query = filterQueryBuilder.buildChannelQuery(
                filter = filter,
                preferredLanguages = preferredLanguages,
                profileId = activeProfileId,
                nowEpochMs = nowMs
            )
            val rowsFlow = channelDao.observeChannelsRaw(query)
            if (activeProfileId != null) {
                combine(
                    rowsFlow,
                    epgDao.observeActiveAndUpcomingForProfile(activeProfileId, nowMs)
                ) { rows, epgEntities ->
                    mapRowsWithEpgEntities(rows, epgEntities, clock())
                }
            } else {
                rowsFlow.map { rows ->
                    enrichRowsWithCurrentEpg(rows, clock())
                }
            }
        }
    }

    override fun observeLanguageFacets(filter: ChannelFilterState): Flow<List<LanguageFacetCount>> {
        return combine(
            profileDao.observeActiveProfileId(),
            preferredLanguagesFlow
        ) { activeProfileId, preferredLanguages ->
            activeProfileId to preferredLanguages
        }.flatMapLatest { (activeProfileId, preferredLanguages) ->
            val query = filterQueryBuilder.buildLanguageCountQuery(
                filter = filter,
                preferredLanguages = preferredLanguages,
                profileId = activeProfileId,
                nowEpochMs = clock()
            )
            channelDao.observeLanguageFacetsRaw(query).map { rows ->
                rows.map { row ->
                    LanguageFacetCount(
                        language = LanguageCode.fromStorageKey(row.languageCode),
                        count = row.channelCount,
                        isPreferred = row.isPreferred == 1
                    )
                }
            }
        }
    }

    override fun observeCountryFacets(filter: ChannelFilterState): Flow<List<CountryFacetCount>> {
        return combine(
            profileDao.observeActiveProfileId(),
            preferredLanguagesFlow
        ) { activeProfileId, preferredLanguages ->
            activeProfileId to preferredLanguages
        }.flatMapLatest { (activeProfileId, preferredLanguages) ->
            val query = filterQueryBuilder.buildCountryCountQuery(
                filter = filter,
                preferredLanguages = preferredLanguages,
                profileId = activeProfileId,
                nowEpochMs = clock()
            )
            channelDao.observeCountryFacetsRaw(query).map { rows ->
                rows.map { row ->
                    CountryFacetCount(
                        countryCode = row.countryCode,
                        displayName = countryNormalizer.displayName(row.countryCode),
                        count = row.channelCount,
                        isIndia = countryNormalizer.isIndia(row.countryCode)
                    )
                }
            }
        }
    }

    override fun observeCategoryFacets(filter: ChannelFilterState): Flow<List<CategoryFacetCount>> {
        return combine(
            profileDao.observeActiveProfileId(),
            preferredLanguagesFlow
        ) { activeProfileId, preferredLanguages ->
            activeProfileId to preferredLanguages
        }.flatMapLatest { (activeProfileId, preferredLanguages) ->
            val query = filterQueryBuilder.buildCategoryCountQuery(
                filter = filter,
                preferredLanguages = preferredLanguages,
                profileId = activeProfileId,
                nowEpochMs = clock()
            )
            channelDao.observeCategoryFacetsRaw(query).map { rows ->
                rows.map { row ->
                    CategoryFacetCount(
                        category = row.category,
                        count = row.channelCount
                    )
                }
            }
        }
    }

    override suspend fun setManualLanguageOverride(
        channelStableKey: String,
        languages: Set<LanguageCode>
    ) {
        database.withTransaction {
            val channel = channelDao.getChannelByKey(channelStableKey) ?: return@withTransaction
            val ordered = normalizeLanguageList(languages)
            val nowMs = clock()

            channelDao.upsertManualOverride(
                ManualLanguageOverrideEntity(
                    channelStableKey = channelStableKey,
                    profileId = channel.profileId,
                    languagesCsv = ordered.joinToString(",") { it.name },
                    updatedAtEpochMs = nowMs
                )
            )
            channelDao.deleteLanguagesForChannel(channelStableKey)
            channelDao.insertChannelLanguages(
                ordered.mapIndexed { index, lang ->
                    ChannelLanguageCrossRef(
                        channelStableKey = channelStableKey,
                        languageCode = lang,
                        priorityIndex = index
                    )
                }
            )
            channelDao.updateLanguageResolutionSource(
                stableKey = channelStableKey,
                source = LanguageResolutionSource.USER_OVERRIDE
            )
        }
    }

    override suspend fun clearManualLanguageOverride(channelStableKey: String) {
        database.withTransaction {
            val channel = channelDao.getChannelByKey(channelStableKey) ?: return@withTransaction
            channelDao.deleteManualOverride(channelStableKey)

            val reconstructedRaw = RawChannel(
                externalId = channel.externalId,
                name = channel.name,
                streamUrl = channel.streamUrl,
                backupUrls = DatabaseJsonSerializer.decodeStringList(channel.backupUrlsJson),
                channelNumber = channel.channelNumber,
                logoUrl = channel.logoUrl,
                category = channel.groupTitle.ifBlank { channel.normalizedCategory },
                countryHint = channel.countryCode.takeIf { it.isNotBlank() },
                languageHint = null,
                qualityHint = null,
                epgChannelId = channel.epgChannelId,
                httpHeaders = DatabaseJsonSerializer.decodeStringMap(channel.headersJson),
                isAdultOrLocked = channel.isAdultOrLocked
            )

            val resolved = languageResolver.resolve(reconstructedRaw, manualOverride = null)
            val ordered = resolved.languages.toList().ifEmpty { listOf(LanguageCode.UNSPECIFIED) }

            channelDao.deleteLanguagesForChannel(channelStableKey)
            channelDao.insertChannelLanguages(
                ordered.mapIndexed { index, lang ->
                    ChannelLanguageCrossRef(
                        channelStableKey = channelStableKey,
                        languageCode = lang,
                        priorityIndex = index
                    )
                }
            )
            channelDao.updateLanguageResolutionSource(
                stableKey = channelStableKey,
                source = resolved.source
            )
        }
    }

    override fun observeChannel(stableKey: String): Flow<ChannelSummary?> {
        return channelDao.observeChannelRow(stableKey).map { row ->
            row?.let { enrichRowsWithCurrentEpg(listOf(it), clock()).firstOrNull() }
        }
    }

    override suspend fun getChannel(stableKey: String): ChannelSummary? {
        val row = channelDao.getChannelRow(stableKey) ?: return null
        return enrichRowsWithCurrentEpg(listOf(row), clock()).firstOrNull()
    }

    override fun observeTotalChannelCount(): Flow<Int> {
        return profileDao.observeActiveProfileId().flatMapLatest { activeProfileId ->
            channelDao.observeChannelCount(activeProfileId)
        }
    }

    override fun observeFavorites(): Flow<List<ChannelSummary>> {
        return profileDao.observeActiveProfileId().flatMapLatest { activeProfileId ->
            channelDao.observeFavoriteChannelRows(activeProfileId).map { rows ->
                enrichRowsWithCurrentEpg(rows, clock())
            }
        }
    }

    override suspend fun toggleFavorite(channelStableKey: String): Boolean {
        return database.withTransaction {
            val existing = userLibraryDao.getFavorite(channelStableKey)
            if (existing != null) {
                userLibraryDao.deleteFavorite(channelStableKey)
                false
            } else {
                val profileId = resolveChannelProfileId(channelStableKey)
                val nextOrder = userLibraryDao.getMaxFavoriteSortOrder(profileId) + 1
                userLibraryDao.upsertFavorite(
                    FavoriteEntity(
                        channelStableKey = channelStableKey,
                        profileId = profileId,
                        sortOrder = nextOrder,
                        addedAtEpochMs = clock()
                    )
                )
                true
            }
        }
    }

    override suspend fun setFavorite(channelStableKey: String, isFavorite: Boolean) {
        database.withTransaction {
            val existing = userLibraryDao.getFavorite(channelStableKey)
            if (isFavorite) {
                if (existing == null) {
                    val profileId = resolveChannelProfileId(channelStableKey)
                    val nextOrder = userLibraryDao.getMaxFavoriteSortOrder(profileId) + 1
                    userLibraryDao.upsertFavorite(
                        FavoriteEntity(
                            channelStableKey = channelStableKey,
                            profileId = profileId,
                            sortOrder = nextOrder,
                            addedAtEpochMs = clock()
                        )
                    )
                }
            } else if (existing != null) {
                userLibraryDao.deleteFavorite(channelStableKey)
            }
        }
    }

    override suspend fun reorderFavorites(orderedStableKeys: List<String>) {
        if (orderedStableKeys.isEmpty()) return
        database.withTransaction {
            val updated = orderedStableKeys.mapIndexedNotNull { index, stableKey ->
                userLibraryDao.getFavorite(stableKey)?.copy(sortOrder = index)
            }
            if (updated.isNotEmpty()) {
                userLibraryDao.upsertFavorites(updated)
            }
        }
    }

    override fun observeRecentlyWatched(limit: Int): Flow<List<ChannelSummary>> {
        val safeLimit = limit.coerceAtLeast(1)
        return profileDao.observeActiveProfileId().flatMapLatest { activeProfileId ->
            channelDao.observeRecentlyWatchedRows(activeProfileId, safeLimit).map { rows ->
                enrichRowsWithCurrentEpg(rows, clock())
            }
        }
    }

    override suspend fun recordWatch(
        channelStableKey: String,
        durationDeltaMs: Long,
        watchedAtEpochMs: Long
    ) {
        database.withTransaction {
            val existing = userLibraryDao.getWatchHistory(channelStableKey)
            val profileId = existing?.profileId ?: resolveChannelProfileId(channelStableKey)
            val safeDelta = durationDeltaMs.coerceAtLeast(0L)
            userLibraryDao.upsertWatchHistory(
                WatchHistoryEntity(
                    channelStableKey = channelStableKey,
                    profileId = profileId,
                    lastWatchedAt = watchedAtEpochMs,
                    watchCount = (existing?.watchCount ?: 0) + 1,
                    lastDurationMs = (existing?.lastDurationMs ?: 0L) + safeDelta
                )
            )
        }
    }

    override suspend fun clearWatchHistory() {
        val activeProfileId = profileDao.getActiveProfile()?.id
        userLibraryDao.clearWatchHistory(activeProfileId)
    }

    override fun observeSavedPresets(): Flow<List<SavedFilterPreset>> {
        return userLibraryDao.observeSavedPresets().map { entities ->
            entities.map { entity ->
                SavedFilterPreset(
                    id = entity.id,
                    name = entity.name,
                    filterState = DatabaseJsonSerializer.decodeFilterState(entity.filterStateJson),
                    isPinned = entity.isPinned,
                    sortOrder = entity.sortOrder,
                    createdAtEpochMs = entity.createdAtEpochMs
                )
            }
        }
    }

    override suspend fun saveFilterPreset(
        name: String,
        filterState: ChannelFilterState,
        isPinned: Boolean
    ): Long {
        val nextOrder = userLibraryDao.getMaxPresetSortOrder() + 1
        return userLibraryDao.insertPreset(
            SavedFilterPresetEntity(
                name = name.trim(),
                filterStateJson = DatabaseJsonSerializer.encodeFilterState(filterState),
                isPinned = isPinned,
                sortOrder = nextOrder,
                createdAtEpochMs = clock()
            )
        )
    }

    override suspend fun togglePresetPinned(presetId: Long, isPinned: Boolean) {
        userLibraryDao.updatePresetPinned(presetId, isPinned)
    }

    override suspend fun renameFilterPreset(presetId: Long, newName: String) {
        val cleanName = newName.trim()
        if (cleanName.isNotEmpty()) {
            userLibraryDao.renamePreset(presetId, cleanName)
        }
    }

    override suspend fun deleteFilterPreset(presetId: Long) {
        userLibraryDao.deletePreset(presetId)
    }

    override fun observeCustomLists(): Flow<List<CustomChannelList>> {
        return userLibraryDao.observeCustomLists().map { rows ->
            rows.map { row ->
                CustomChannelList(
                    id = row.id,
                    name = row.name,
                    sortOrder = row.sortOrder,
                    channelCount = row.channelCount,
                    createdAtEpochMs = row.createdAtEpochMs
                )
            }
        }
    }

    override fun observeCustomListChannels(listId: Long): Flow<List<ChannelSummary>> {
        return channelDao.observeCustomListChannelRows(listId).map { rows ->
            enrichRowsWithCurrentEpg(rows, clock())
        }
    }

    override suspend fun createCustomList(name: String): Long {
        val nextOrder = userLibraryDao.getMaxCustomListSortOrder() + 1
        return userLibraryDao.insertCustomList(
            CustomListEntity(
                name = name.trim(),
                sortOrder = nextOrder,
                createdAtEpochMs = clock()
            )
        )
    }

    override suspend fun renameCustomList(listId: Long, newName: String) {
        val cleanName = newName.trim()
        if (cleanName.isNotEmpty()) {
            userLibraryDao.renameCustomList(listId, cleanName)
        }
    }

    override suspend fun deleteCustomList(listId: Long) {
        userLibraryDao.deleteCustomList(listId)
    }

    override suspend fun addChannelToList(listId: Long, channelStableKey: String) {
        database.withTransaction {
            val nextOrder = userLibraryDao.getMaxCustomListItemSortOrder(listId) + 1
            userLibraryDao.upsertCustomListItem(
                CustomListItemEntity(
                    listId = listId,
                    channelStableKey = channelStableKey,
                    sortOrder = nextOrder,
                    addedAtEpochMs = clock()
                )
            )
        }
    }

    override suspend fun removeChannelFromList(listId: Long, channelStableKey: String) {
        userLibraryDao.deleteCustomListItem(listId, channelStableKey)
    }

    override suspend fun reorderCustomList(listId: Long, orderedStableKeys: List<String>) {
        if (orderedStableKeys.isEmpty()) return
        database.withTransaction {
            val existingByKey = userLibraryDao.getCustomListItems(listId)
                .associateBy { it.channelStableKey }
            val updated = orderedStableKeys.mapIndexedNotNull { index, key ->
                existingByKey[key]?.copy(sortOrder = index)
            }
            if (updated.isNotEmpty()) {
                userLibraryDao.upsertCustomListItems(updated)
            }
        }
    }

    override suspend fun getManualLanguageOverrides(
        profileId: String
    ): Map<String, Set<LanguageCode>> {
        return channelDao.getManualOverridesForProfile(profileId)
            .associate { entity ->
                entity.channelStableKey to parseOverrideCsv(entity.languagesCsv)
            }
    }

    override suspend fun getAllManualLanguageOverrides(): Map<String, Set<LanguageCode>> {
        val activeProfileId = profileDao.getActiveProfile()?.id ?: return emptyMap()
        return getManualLanguageOverrides(activeProfileId)
    }

    override suspend fun replaceClassifiedChannels(
        profileId: String,
        channels: List<ClassifiedChannelRecord>,
        syncedAtEpochMs: Long
    ): Int {
        val entities = ArrayList<ChannelEntity>(channels.size)
        val crossRefs = ArrayList<ChannelLanguageCrossRef>(channels.size * 2)

        for (record in channels) {
            entities.add(
                ChannelEntity(
                    stableKey = record.stableKey,
                    profileId = profileId,
                    externalId = record.externalId,
                    channelNumber = record.channelNumber,
                    channelNumberText = record.channelNumber?.toString().orEmpty(),
                    name = record.name,
                    callSign = record.callSign,
                    streamUrl = record.streamUrl,
                    backupUrlsJson = DatabaseJsonSerializer.encodeStringList(record.backupUrls),
                    headersJson = DatabaseJsonSerializer.encodeStringMap(record.httpHeaders),
                    logoUrl = record.logoUrl,
                    groupTitle = record.groupTitle,
                    normalizedCategory = record.category,
                    countryCode = record.countryCode,
                    qualityTier = record.qualityTier,
                    isHevc = record.isHevc,
                    is60Fps = record.is60Fps,
                    epgChannelId = record.epgChannelId,
                    languageResolutionSource = record.languageSource,
                    isAdultOrLocked = record.isAdultOrLocked,
                    lastSyncedAt = syncedAtEpochMs
                )
            )

            val langs = record.languages.toList().ifEmpty { listOf(LanguageCode.UNSPECIFIED) }
            langs.forEachIndexed { index, lang ->
                crossRefs.add(
                    ChannelLanguageCrossRef(
                        channelStableKey = record.stableKey,
                        languageCode = lang,
                        priorityIndex = index
                    )
                )
            }
        }

        database.withTransaction {
            channelDao.deleteChannelsForProfile(profileId)
            entities.chunked(SQL_INSERT_BATCH_SIZE).forEach { batch ->
                channelDao.insertChannels(batch)
            }
            crossRefs.chunked(SQL_INSERT_BATCH_SIZE).forEach { batch ->
                channelDao.insertChannelLanguages(batch)
            }
            streamHealthDao.pruneOrphanedHealth(profileId)
        }

        return entities.size
    }

    override suspend fun replaceSyncedChannels(
        profileId: String,
        rawChannels: List<RawChannel>,
        syncedAtEpochMs: Long
    ): Int {
        val overrides = getManualLanguageOverrides(profileId)
        val seenKeys = HashSet<String>(rawChannels.size)
        val classified = rawChannels.map { raw ->
            val stableKey = ChannelStableKeyGenerator.generate(profileId, raw, seenKeys)
            val override = overrides[stableKey]
            val resolvedLanguage = languageResolver.resolve(raw, override)
            val countryCode = countryNormalizer.normalize(raw, resolvedLanguage.languages)
            val category = categoryNormalizer.normalize(
                rawCategory = raw.category,
                channelName = raw.name,
                isAdultOrLocked = raw.isAdultOrLocked
            )
            val quality = qualityNormalizer.normalize(raw.qualityHint, raw.name)
            val callSign = raw.externalId?.trim()?.takeIf { it.isNotEmpty() }
                ?: raw.epgChannelId?.substringBefore('.')?.trim()?.takeIf { it.isNotEmpty() }

            ClassifiedChannelRecord(
                stableKey = stableKey,
                profileId = profileId,
                externalId = raw.externalId,
                name = raw.name,
                channelNumber = raw.channelNumber,
                streamUrl = raw.streamUrl,
                backupUrls = raw.backupUrls,
                logoUrl = raw.logoUrl,
                category = category,
                groupTitle = raw.category?.trim().orEmpty(),
                callSign = callSign,
                countryCode = countryCode,
                languages = resolvedLanguage.languages,
                languageSource = resolvedLanguage.source,
                hasManualLanguageOverride = resolvedLanguage.source == LanguageResolutionSource.USER_OVERRIDE,
                qualityTier = quality.tier,
                isHevc = quality.isHevc,
                is60Fps = quality.is60Fps,
                epgChannelId = raw.epgChannelId,
                httpHeaders = raw.httpHeaders,
                isAdultOrLocked = raw.isAdultOrLocked
            )
        }
        return replaceClassifiedChannels(profileId, classified, syncedAtEpochMs)
    }

    override suspend fun getChannelsForHealthCheck(profileId: String): List<ChannelHealthTarget> {
        return channelDao.getHealthTargetsForProfile(profileId).map { row ->
            ChannelHealthTarget(
                stableKey = row.stableKey,
                profileId = row.profileId,
                streamUrl = row.streamUrl,
                httpHeaders = DatabaseJsonSerializer.decodeStringMap(row.headersJson)
            )
        }
    }

    override suspend fun updateStreamHealthBatch(
        profileId: String,
        updates: Map<String, StreamHealthUpdate>,
        checkedAtEpochMs: Long
    ) {
        if (updates.isEmpty()) return
        val entities = updates.entries.map { (stableKey, update) ->
            StreamHealthEntity(
                channelStableKey = stableKey,
                profileId = profileId,
                status = update.status,
                httpStatusCode = update.httpStatusCode,
                latencyMs = update.latencyMs,
                errorMessage = update.errorMessage,
                checkedAtEpochMs = checkedAtEpochMs
            )
        }
        entities.chunked(SQL_INSERT_BATCH_SIZE).forEach { batch ->
            streamHealthDao.upsertHealth(batch)
        }
    }

    private suspend fun resolveChannelProfileId(channelStableKey: String): String {
        return channelDao.getChannelByKey(channelStableKey)?.profileId
            ?: profileDao.getActiveProfile()?.id
            ?: ""
    }

    private suspend fun enrichRowsWithCurrentEpg(
        rows: List<ChannelQueryRow>,
        nowEpochMs: Long
    ): List<ChannelSummary> {
        if (rows.isEmpty()) return emptyList()
        val idsByProfile = rows
            .mapNotNull { row ->
                val epgId = row.epgChannelId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                row.profileId to epgId
            }
            .groupBy({ it.first }, { it.second })

        if (idsByProfile.isEmpty()) {
            return rows.map { row -> toChannelSummary(row, null, null) }
        }

        val allEntities = ArrayList<EpgProgramEntity>()
        val lookaheadEnd = nowEpochMs + CURRENT_NEXT_LOOKAHEAD_MS
        for ((profileId, epgIds) in idsByProfile) {
            epgIds.distinct().chunked(EPG_IN_CHUNK_SIZE).forEach { chunk ->
                allEntities.addAll(
                    epgDao.getCurrentAndUpcomingPrograms(
                        profileId = profileId,
                        epgChannelIds = chunk,
                        nowEpochMs = nowEpochMs,
                        lookaheadEndEpochMs = lookaheadEnd
                    )
                )
            }
        }
        return mapRowsWithEpgEntities(rows, allEntities, nowEpochMs)
    }

    private fun mapRowsWithEpgEntities(
        rows: List<ChannelQueryRow>,
        epgEntities: List<EpgProgramEntity>,
        nowEpochMs: Long
    ): List<ChannelSummary> {
        val groupedPrograms = epgEntities.groupBy { it.profileId to it.epgChannelId }
        return rows.map { row ->
            val epgId = row.epgChannelId?.takeIf { it.isNotBlank() }
            val programs = if (epgId != null) {
                groupedPrograms[row.profileId to epgId].orEmpty()
            } else {
                emptyList()
            }
            val currentEntity = programs.firstOrNull {
                it.startTimeEpochMs <= nowEpochMs && it.endTimeEpochMs > nowEpochMs
            }
            val nextEntity = if (currentEntity != null) {
                programs.firstOrNull { it.startTimeEpochMs >= currentEntity.endTimeEpochMs }
            } else {
                programs.firstOrNull { it.startTimeEpochMs > nowEpochMs }
            }
            toChannelSummary(
                row = row,
                currentProgram = currentEntity?.toModel(),
                nextProgram = nextEntity?.toModel()
            )
        }
    }

    private fun toChannelSummary(
        row: ChannelQueryRow,
        currentProgram: EpgProgram?,
        nextProgram: EpgProgram?
    ): ChannelSummary {
        return ChannelSummary(
            stableKey = row.stableKey,
            profileId = row.profileId,
            externalId = row.externalId,
            name = row.name,
            channelNumber = row.channelNumber,
            streamUrl = row.streamUrl,
            backupUrls = DatabaseJsonSerializer.decodeStringList(row.backupUrlsJson),
            logoUrl = row.logoUrl,
            category = row.normalizedCategory,
            countryCode = row.countryCode,
            languages = parseLanguageCsv(row.languageCodesCsv),
            languageSource = row.languageResolutionSource,
            hasManualLanguageOverride = row.hasManualOverride,
            qualityTier = row.qualityTier,
            isHevc = row.isHevc,
            is60Fps = row.is60Fps,
            epgChannelId = row.epgChannelId,
            currentProgram = currentProgram,
            nextProgram = nextProgram,
            isFavorite = row.isFavorite,
            favoriteOrder = row.favoriteSortOrder,
            healthStatus = row.healthStatus ?: StreamHealthStatus.UNKNOWN,
            isAdultOrLocked = row.isAdultOrLocked,
            httpHeaders = DatabaseJsonSerializer.decodeStringMap(row.headersJson),
            lastWatchedEpochMs = row.lastWatchedAt,
            watchCount = row.watchCount ?: 0
        )
    }

    private fun parseLanguageCsv(csv: String?): List<LanguageCode> {
        if (csv.isNullOrBlank()) return listOf(LanguageCode.UNSPECIFIED)
        val parsed = csv.split(',')
            .mapNotNull { entry ->
                val trimmed = entry.trim()
                if (trimmed.isEmpty()) return@mapNotNull null
                val parts = trimmed.split(':')
                val code = LanguageCode.fromStorageKey(parts[0])
                val index = parts.getOrNull(1)?.toIntOrNull() ?: Int.MAX_VALUE
                index to code
            }
            .sortedBy { it.first }
            .map { it.second }
            .distinct()
        return parsed.ifEmpty { listOf(LanguageCode.UNSPECIFIED) }
    }

    private fun parseOverrideCsv(csv: String): Set<LanguageCode> {
        val parsed = csv.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { LanguageCode.fromStorageKey(it) }
            .toCollection(LinkedHashSet())
        return parsed.ifEmpty { setOf(LanguageCode.UNSPECIFIED) }
    }

    private fun normalizeLanguageList(languages: Set<LanguageCode>): List<LanguageCode> {
        val nonUnspecified = languages
            .filter { it != LanguageCode.UNSPECIFIED }
            .sortedWith(compareBy<LanguageCode>({ it.indianPriorityOrder }, { it.displayName }))
        return nonUnspecified.ifEmpty { listOf(LanguageCode.UNSPECIFIED) }
    }

    private fun EpgProgramEntity.toModel(): EpgProgram = EpgProgram(
        id = id,
        epgChannelId = epgChannelId,
        title = title,
        description = description,
        category = category,
        startTimeEpochMs = startTimeEpochMs,
        endTimeEpochMs = endTimeEpochMs,
        iconUrl = iconUrl
    )

    private companion object {
        const val SQL_INSERT_BATCH_SIZE = 500
        const val EPG_IN_CHUNK_SIZE = 500
        const val CURRENT_NEXT_LOOKAHEAD_MS = 12L * 3_600_000L
    }
}
