package com.luminatv.app.data.sync

import androidx.compose.runtime.Immutable
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageResolutionSource
import com.luminatv.app.core.model.QualityTier

enum class SyncStateStatus {
    IDLE,
    SYNCING,
    SUCCEEDED,
    FAILED
}

@Immutable
data class SyncStatus(
    val status: SyncStateStatus = SyncStateStatus.IDLE,
    val activeProfileId: String? = null,
    val syncedChannels: Int = 0,
    val syncedPrograms: Int = 0,
    val lastSyncedEpochMs: Long? = null,
    val errorMessage: String? = null
)

@Immutable
data class HealthCheckProgress(
    val isRunning: Boolean = false,
    val checkedCount: Int = 0,
    val totalCount: Int = 0,
    val onlineCount: Int = 0,
    val offlineCount: Int = 0,
    val lastCompletedEpochMs: Long? = null
)

sealed interface SyncResult {
    data class Success(
        val profileId: String,
        val channelCount: Int,
        val epgProgramCount: Int,
        val durationMs: Long
    ) : SyncResult

    data class Failure(
        val message: String,
        val isTransient: Boolean = false,
        val throwable: Throwable? = null
    ) : SyncResult
}

data class ClassifiedChannelRecord(
    val stableKey: String,
    val profileId: String,
    val externalId: String?,
    val name: String,
    val channelNumber: Int?,
    val streamUrl: String,
    val backupUrls: List<String>,
    val logoUrl: String?,
    val category: String,
    val groupTitle: String = category,
    val callSign: String? = null,
    val countryCode: String,
    val languages: Set<LanguageCode>,
    val languageSource: LanguageResolutionSource,
    val hasManualLanguageOverride: Boolean,
    val qualityTier: QualityTier,
    val isHevc: Boolean,
    val is60Fps: Boolean,
    val epgChannelId: String?,
    val httpHeaders: Map<String, String>,
    val isAdultOrLocked: Boolean
)
