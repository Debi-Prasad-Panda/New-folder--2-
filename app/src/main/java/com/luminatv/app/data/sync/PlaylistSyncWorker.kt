package com.luminatv.app.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
class PlaylistSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val syncCoordinator: PlaylistSyncCoordinator
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val profileId = inputData.getString(KEY_PROFILE_ID)?.takeIf { it.isNotBlank() }
        return when (val outcome = syncCoordinator.syncProfile(profileId)) {
            is SyncResult.Success -> Result.success(
                workDataOf(
                    KEY_PROFILE_ID to outcome.profileId,
                    KEY_CHANNEL_COUNT to outcome.channelCount,
                    KEY_EPG_COUNT to outcome.epgProgramCount
                )
            )

            is SyncResult.Failure -> {
                if (outcome.isTransient && runAttemptCount < MAX_RETRY_ATTEMPTS) {
                    Result.retry()
                } else {
                    Result.failure(workDataOf(KEY_ERROR_MESSAGE to outcome.message))
                }
            }
        }
    }

    companion object {
        const val WORK_NAME_PERIODIC = "luminatv_periodic_playlist_sync"
        const val WORK_NAME_IMMEDIATE = "luminatv_immediate_playlist_sync"
        const val KEY_PROFILE_ID = "profile_id"
        const val KEY_CHANNEL_COUNT = "channel_count"
        const val KEY_EPG_COUNT = "epg_count"
        const val KEY_ERROR_MESSAGE = "error_message"
        const val MAX_RETRY_ATTEMPTS = 3
    }
}
