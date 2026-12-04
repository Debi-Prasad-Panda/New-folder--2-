package com.luminatv.app.data.preferences

import com.luminatv.app.core.model.BufferProfile
import com.luminatv.app.core.model.ChannelViewMode
import com.luminatv.app.core.model.DataSaverCap
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.SyncInterval
import com.luminatv.app.core.model.ThemeMode
import kotlinx.coroutines.flow.Flow

interface UserPreferencesRepository {
    val preferences: Flow<UserPreferences>

    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setPreferredLanguages(languages: Set<LanguageCode>)
    suspend fun setIndiaFirstPriority(enabled: Boolean)
    suspend fun setSyncInterval(interval: SyncInterval)
    suspend fun setBufferProfile(profile: BufferProfile)
    suspend fun setDataSaverCap(cap: DataSaverCap)
    suspend fun setCustomUserAgent(userAgent: String?)
    suspend fun setCustomHeaders(headers: Map<String, String>)
    suspend fun setChannelViewMode(mode: ChannelViewMode)
    suspend fun setActiveProfileId(profileId: String?)
    suspend fun setHideAdultGroups(hide: Boolean)
    suspend fun setAudioSoftwareFallback(enabled: Boolean)
    suspend fun setOnboardingCompleted(completed: Boolean)
    suspend fun update(transform: (UserPreferences) -> UserPreferences)
}
