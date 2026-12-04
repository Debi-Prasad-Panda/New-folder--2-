package com.luminatv.app.data.preferences

import androidx.compose.runtime.Immutable
import com.luminatv.app.core.model.BufferProfile
import com.luminatv.app.core.model.ChannelViewMode
import com.luminatv.app.core.model.DataSaverCap
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.SyncInterval
import com.luminatv.app.core.model.ThemeMode

@Immutable
data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.DEFAULT,
    val preferredLanguages: Set<LanguageCode> = DEFAULT_PREFERRED_LANGUAGES,
    val indiaFirstPriority: Boolean = true,
    val syncInterval: SyncInterval = SyncInterval.HOURS_12,
    val bufferProfile: BufferProfile = BufferProfile.BALANCED,
    val dataSaverCap: DataSaverCap = DataSaverCap.CAP_720P,
    val customUserAgent: String? = null,
    val customHeaders: Map<String, String> = emptyMap(),
    val channelViewMode: ChannelViewMode = ChannelViewMode.LIST,
    val activeProfileId: String? = null,
    val hideAdultGroups: Boolean = true,
    val audioSoftwareFallback: Boolean = false,
    val onboardingCompleted: Boolean = false
) {
    companion object {
        val DEFAULT_PREFERRED_LANGUAGES: Set<LanguageCode> = setOf(
            LanguageCode.HINDI,
            LanguageCode.ENGLISH
        )
    }
}
