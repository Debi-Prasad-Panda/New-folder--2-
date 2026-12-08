package com.luminatv.app.feature.settings

import androidx.compose.runtime.Immutable
import com.luminatv.app.core.model.BufferProfile
import com.luminatv.app.core.model.DataSaverCap
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.SyncInterval
import com.luminatv.app.core.model.ThemeMode
import com.luminatv.app.data.preferences.UserPreferences
import com.luminatv.app.data.sync.HealthCheckProgress
import com.luminatv.app.data.sync.SyncStatus

@Immutable
data class SettingsUiState(
    val isLoading: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.DEFAULT,
    val profiles: List<IptvProfile> = emptyList(),
    val activeProfileId: String? = null,
    val syncStatus: SyncStatus = SyncStatus(),
    val syncInterval: SyncInterval = SyncInterval.HOURS_12,
    val indiaFirstPriority: Boolean = true,
    val preferredLanguages: Set<LanguageCode> = UserPreferences.DEFAULT_PREFERRED_LANGUAGES,
    val bufferProfile: BufferProfile = BufferProfile.BALANCED,
    val dataSaverCap: DataSaverCap = DataSaverCap.CAP_720P,
    val audioSoftwareFallback: Boolean = false,
    val customUserAgent: String = "",
    val customHeaders: Map<String, String> = emptyMap(),
    val hideAdultGroups: Boolean = true,
    val isPinSet: Boolean = false,
    val pinFeedbackMessage: String? = null,
    val pinErrorMessage: String? = null,
    val healthCheckProgress: HealthCheckProgress = HealthCheckProgress(),
    val actionMessage: String? = null,
    val isCheckingUpdates: Boolean = false,
    val updateStatusMessage: String? = null
)
