package com.luminatv.app.data.repository

import com.luminatv.app.core.model.EpgProgram
import com.luminatv.app.core.model.RawEpgProgram
import kotlinx.coroutines.flow.Flow

interface EpgRepository {
    fun observeHasEpgData(profileId: String? = null): Flow<Boolean>
    fun observeEpgWindow(
        profileId: String,
        epgChannelIds: List<String>,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long
    ): Flow<Map<String, List<EpgProgram>>>
    fun observeProgramsForChannel(
        profileId: String,
        epgChannelId: String,
        windowStartEpochMs: Long,
        windowEndEpochMs: Long
    ): Flow<List<EpgProgram>>
    suspend fun getCurrentAndNextPrograms(
        profileId: String,
        epgChannelIds: List<String>,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Map<String, Pair<EpgProgram?, EpgProgram?>>
    suspend fun replaceEpgPrograms(
        profileId: String,
        programs: List<RawEpgProgram>,
        retainFromEpochMs: Long = System.currentTimeMillis() - DEFAULT_RETENTION_WINDOW_MS
    ): Int
    suspend fun clearProfileEpg(profileId: String)

    companion object {
        const val DEFAULT_RETENTION_WINDOW_MS = 6L * 3_600_000L
    }
}
