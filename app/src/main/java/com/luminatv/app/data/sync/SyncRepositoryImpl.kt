package com.luminatv.app.data.sync

import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.luminatv.app.core.model.ConnectionPreview
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.ProfileSecret
import com.luminatv.app.core.model.SyncInterval
import com.luminatv.app.data.adapter.IptvAdapterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Singleton
class SyncRepositoryImpl internal constructor(
    private val workManager: WorkManager,
    private val adapterFactory: IptvAdapterFactory,
    private val syncCoordinator: PlaylistSyncCoordinator,
    private val streamHealthChecker: StreamHealthChecker,
    @SyncScope private val scope: CoroutineScope,
    private val clock: () -> Long = { System.currentTimeMillis() }
) : SyncRepository {

    @Inject
    constructor(
        workManager: WorkManager,
        adapterFactory: IptvAdapterFactory,
        syncCoordinator: PlaylistSyncCoordinator,
        streamHealthChecker: StreamHealthChecker,
        @SyncScope scope: CoroutineScope
    ) : this(
        workManager = workManager,
        adapterFactory = adapterFactory,
        syncCoordinator = syncCoordinator,
        streamHealthChecker = streamHealthChecker,
        scope = scope,
        clock = { System.currentTimeMillis() }
    )

    private val syncMutex = Mutex()
    private val healthCheckMutex = Mutex()
    private val healthCheckLock = Any()
    private val _syncStatus = MutableStateFlow(SyncStatus())
    override val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    override val healthCheckProgress: StateFlow<HealthCheckProgress> =
        streamHealthChecker.progress

    private var healthCheckJob: Job? = null

    override suspend fun testConnection(
        profile: IptvProfile,
        secret: ProfileSecret
    ): Result<ConnectionPreview> {
        return adapterFactory.get(profile.sourceMode).testConnection(profile, secret)
    }

    override suspend fun syncNow(profileId: String?): SyncResult {
        return syncMutex.withLock {
            _syncStatus.value = _syncStatus.value.copy(
                status = SyncStateStatus.SYNCING,
                activeProfileId = profileId ?: _syncStatus.value.activeProfileId,
                errorMessage = null
            )

            try {
                when (val outcome = syncCoordinator.syncProfile(profileId)) {
                    is SyncResult.Success -> {
                        _syncStatus.value = SyncStatus(
                            status = SyncStateStatus.SUCCEEDED,
                            activeProfileId = outcome.profileId,
                            syncedChannels = outcome.channelCount,
                            syncedPrograms = outcome.epgProgramCount,
                            lastSyncedEpochMs = clock(),
                            errorMessage = null
                        )
                        outcome
                    }

                    is SyncResult.Failure -> {
                        _syncStatus.value = _syncStatus.value.copy(
                            status = SyncStateStatus.FAILED,
                            errorMessage = outcome.message
                        )
                        outcome
                    }
                }
            } catch (ce: CancellationException) {
                _syncStatus.value = _syncStatus.value.copy(
                    status = SyncStateStatus.IDLE
                )
                throw ce
            } catch (t: Throwable) {
                val redacted = PlaylistSyncCoordinator.redactErrorMessage(
                    t.message ?: "Unexpected sync failure"
                )
                _syncStatus.value = _syncStatus.value.copy(
                    status = SyncStateStatus.FAILED,
                    errorMessage = redacted
                )
                SyncResult.Failure(
                    message = redacted,
                    isTransient = false,
                    throwable = t
                )
            }
        }
    }

    override fun enqueueImmediateSync(profileId: String?) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val requestBuilder = OneTimeWorkRequestBuilder<PlaylistSyncWorker>()
            .setConstraints(constraints)
        if (!profileId.isNullOrBlank()) {
            requestBuilder.setInputData(
                workDataOf(PlaylistSyncWorker.KEY_PROFILE_ID to profileId.trim())
            )
        }

        workManager.enqueueUniqueWork(
            PlaylistSyncWorker.WORK_NAME_IMMEDIATE,
            ExistingWorkPolicy.REPLACE,
            requestBuilder.build()
        )
    }

    override fun schedulePeriodicSync(interval: SyncInterval, profileId: String?) {
        val hours = interval.intervalHours
        if (hours == null) {
            cancelPeriodicSync()
            return
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val requestBuilder = PeriodicWorkRequestBuilder<PlaylistSyncWorker>(
            hours,
            TimeUnit.HOURS
        ).setConstraints(constraints)

        if (!profileId.isNullOrBlank()) {
            requestBuilder.setInputData(
                workDataOf(PlaylistSyncWorker.KEY_PROFILE_ID to profileId.trim())
            )
        }

        workManager.enqueueUniquePeriodicWork(
            PlaylistSyncWorker.WORK_NAME_PERIODIC,
            ExistingPeriodicWorkPolicy.UPDATE,
            requestBuilder.build()
        )
    }

    override fun cancelPeriodicSync() {
        workManager.cancelUniqueWork(PlaylistSyncWorker.WORK_NAME_PERIODIC)
    }

    override fun startBulkHealthCheck(profileId: String) {
        synchronized(healthCheckLock) {
            healthCheckJob?.cancel()
            healthCheckJob = scope.launch {
                healthCheckMutex.withLock {
                    streamHealthChecker.checkProfileChannels(profileId)
                }
            }
        }
    }

    override fun cancelBulkHealthCheck() {
        synchronized(healthCheckLock) {
            healthCheckJob?.cancel()
            healthCheckJob = null
        }
    }
}
