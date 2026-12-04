package com.luminatv.app.data.sync

import com.luminatv.app.core.model.ConnectionPreview
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.ProfileSecret
import com.luminatv.app.core.model.SyncInterval
import kotlinx.coroutines.flow.StateFlow

interface SyncRepository {
    val syncStatus: StateFlow<SyncStatus>
    val healthCheckProgress: StateFlow<HealthCheckProgress>

    suspend fun testConnection(
        profile: IptvProfile,
        secret: ProfileSecret
    ): Result<ConnectionPreview>

    suspend fun syncNow(profileId: String? = null): SyncResult
    fun enqueueImmediateSync(profileId: String? = null)
    fun schedulePeriodicSync(interval: SyncInterval, profileId: String? = null)
    fun cancelPeriodicSync()
    fun startBulkHealthCheck(profileId: String)
    fun cancelBulkHealthCheck()
}
