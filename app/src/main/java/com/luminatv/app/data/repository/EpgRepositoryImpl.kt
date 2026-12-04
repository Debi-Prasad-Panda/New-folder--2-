package com.luminatv.app.data.repository

import androidx.room.withTransaction
import com.luminatv.app.core.database.LuminaDatabase
import com.luminatv.app.core.database.dao.EpgDao
import com.luminatv.app.core.database.dao.ProfileDao
import com.luminatv.app.core.database.entity.EpgProgramEntity
import com.luminatv.app.core.model.EpgProgram
import com.luminatv.app.core.model.RawEpgProgram
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class EpgRepositoryImpl @Inject constructor(
    private val database: LuminaDatabase,
    private val epgDao: EpgDao,
    private val profileDao: ProfileDao
) : EpgRepository {

    override fun observeHasEpgData(profileId: String?): Flow<Boolean> {
        return if (profileId != null) {
            epgDao.observeHasEpgData(profileId)
        } else {
            profileDao.observeActiveProfileId().flatMapLatest { activeId ->
                epgDao.observeHasEpgData(activeId)
            }
        }
    }

    override fun observeEpgWindow(
        profileId: String,
        epgChannelIds: List<String>,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long
    ): Flow<Map<String, List<EpgProgram>>> {
        val distinctIds = epgChannelIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (distinctIds.isEmpty()) {
            return flowOf(emptyMap())
        }
        val chunkFlows = distinctIds.chunked(SQL_IN_CHUNK_SIZE).map { chunk ->
            epgDao.observeProgramsInWindow(
                profileId = profileId,
                epgChannelIds = chunk,
                windowStartEpochMs = windowStartEpochMs,
                windowEndEpochMs = windowEndEpochMs
            )
        }
        return combine(chunkFlows) { arrays ->
            arrays.asList()
                .flatten()
                .map { it.toModel() }
                .groupBy { it.epgChannelId }
        }
    }

    override fun observeProgramsForChannel(
        profileId: String,
        epgChannelId: String,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long
    ): Flow<List<EpgProgram>> {
        if (epgChannelId.isBlank()) return flowOf(emptyList())
        return epgDao.observeProgramsForChannel(
            profileId = profileId,
            epgChannelId = epgChannelId,
            windowStartEpochMs = windowStartEpochMs,
            windowEndEpochMs = windowEndEpochMs
        ).map { list -> list.map { it.toModel() } }
    }

    override suspend fun getCurrentAndNextPrograms(
        profileId: String,
        epgChannelIds: List<String>,
        nowEpochMs: Long
    ): Map<String, Pair<EpgProgram?, EpgProgram?>> {
        val distinctIds = epgChannelIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (distinctIds.isEmpty()) return emptyMap()

        val lookaheadEnd = nowEpochMs + LOOKAHEAD_WINDOW_MS
        val entities = ArrayList<EpgProgramEntity>()
        distinctIds.chunked(SQL_IN_CHUNK_SIZE).forEach { chunk ->
            entities.addAll(
                epgDao.getCurrentAndUpcomingPrograms(
                    profileId = profileId,
                    epgChannelIds = chunk,
                    nowEpochMs = nowEpochMs,
                    lookaheadEndEpochMs = lookaheadEnd
                )
            )
        }

        return entities.groupBy { it.epgChannelId }.mapValues { (_, list) ->
            val current = list.firstOrNull {
                it.startTimeEpochMs <= nowEpochMs && it.endTimeEpochMs > nowEpochMs
            }?.toModel()
            val next = if (current != null) {
                list.firstOrNull { it.startTimeEpochMs >= current.endTimeEpochMs }?.toModel()
            } else {
                list.firstOrNull { it.startTimeEpochMs > nowEpochMs }?.toModel()
            }
            current to next
        }
    }

    override suspend fun replaceEpgPrograms(
        profileId: String,
        programs: List<RawEpgProgram>,
        retainFromEpochMs: Long
    ): Int {
        val filtered = programs.filter {
            it.epgChannelId.isNotBlank() &&
                it.title.isNotBlank() &&
                it.endTimeEpochMs > retainFromEpochMs &&
                it.endTimeEpochMs > it.startTimeEpochMs
        }
        val entities = filtered.map { raw ->
            EpgProgramEntity(
                profileId = profileId,
                epgChannelId = raw.epgChannelId.trim(),
                title = raw.title.trim(),
                description = raw.description?.trim()?.takeIf { it.isNotEmpty() },
                category = raw.category?.trim()?.takeIf { it.isNotEmpty() },
                startTimeEpochMs = raw.startTimeEpochMs,
                endTimeEpochMs = raw.endTimeEpochMs,
                iconUrl = raw.iconUrl?.trim()?.takeIf { it.isNotEmpty() }
            )
        }

        database.withTransaction {
            epgDao.deleteProgramsForProfile(profileId)
            entities.chunked(SQL_INSERT_BATCH_SIZE).forEach { batch ->
                epgDao.insertPrograms(batch)
            }
        }
        return entities.size
    }

    override suspend fun clearProfileEpg(profileId: String) {
        epgDao.deleteProgramsForProfile(profileId)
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
        const val SQL_IN_CHUNK_SIZE = 500
        const val SQL_INSERT_BATCH_SIZE = 500
        const val LOOKAHEAD_WINDOW_MS = 12L * 3_600_000L
    }
}
