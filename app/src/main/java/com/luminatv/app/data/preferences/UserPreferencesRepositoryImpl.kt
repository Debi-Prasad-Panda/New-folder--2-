package com.luminatv.app.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.luminatv.app.core.model.BufferProfile
import com.luminatv.app.core.model.ChannelViewMode
import com.luminatv.app.core.model.DataSaverCap
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.SyncInterval
import com.luminatv.app.core.model.ThemeMode
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Singleton
class UserPreferencesRepositoryImpl @Inject constructor(
    @UserPreferencesDataStore private val dataStore: DataStore<Preferences>,
    private val json: Json
) : UserPreferencesRepository {

    override val preferences: Flow<UserPreferences> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs -> mapPreferences(prefs) }

    override suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { prefs -> prefs[KEY_THEME_MODE] = mode.name }
    }

    override suspend fun setPreferredLanguages(languages: Set<LanguageCode>) {
        val cleaned = languages.filter { it != LanguageCode.UNSPECIFIED }.map { it.name }.toSet()
        dataStore.edit { prefs ->
            prefs[KEY_PREFERRED_LANGUAGES_CONFIGURED] = true
            prefs[KEY_PREFERRED_LANGUAGES] = cleaned
        }
    }

    override suspend fun setIndiaFirstPriority(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[KEY_INDIA_FIRST_PRIORITY] = enabled }
    }

    override suspend fun setSyncInterval(interval: SyncInterval) {
        dataStore.edit { prefs -> prefs[KEY_SYNC_INTERVAL] = interval.name }
    }

    override suspend fun setBufferProfile(profile: BufferProfile) {
        dataStore.edit { prefs -> prefs[KEY_BUFFER_PROFILE] = profile.name }
    }

    override suspend fun setDataSaverCap(cap: DataSaverCap) {
        dataStore.edit { prefs -> prefs[KEY_DATA_SAVER_CAP] = cap.name }
    }

    override suspend fun setCustomUserAgent(userAgent: String?) {
        dataStore.edit { prefs ->
            val trimmed = userAgent?.trim()
            if (trimmed.isNullOrEmpty()) {
                prefs.remove(KEY_CUSTOM_USER_AGENT)
            } else {
                prefs[KEY_CUSTOM_USER_AGENT] = trimmed
            }
        }
    }

    override suspend fun setCustomHeaders(headers: Map<String, String>) {
        val cleaned = headers.entries
            .mapNotNull { (k, v) ->
                val cleanKey = k.trim()
                if (cleanKey.isEmpty()) null else cleanKey to v.trim()
            }
            .toMap()
        dataStore.edit { prefs ->
            if (cleaned.isEmpty()) {
                prefs.remove(KEY_CUSTOM_HEADERS_JSON)
            } else {
                prefs[KEY_CUSTOM_HEADERS_JSON] = json.encodeToString(cleaned)
            }
        }
    }

    override suspend fun setChannelViewMode(mode: ChannelViewMode) {
        dataStore.edit { prefs -> prefs[KEY_CHANNEL_VIEW_MODE] = mode.name }
    }

    override suspend fun setActiveProfileId(profileId: String?) {
        dataStore.edit { prefs ->
            val trimmed = profileId?.trim()
            if (trimmed.isNullOrEmpty()) {
                prefs.remove(KEY_ACTIVE_PROFILE_ID)
            } else {
                prefs[KEY_ACTIVE_PROFILE_ID] = trimmed
            }
        }
    }

    override suspend fun setHideAdultGroups(hide: Boolean) {
        dataStore.edit { prefs -> prefs[KEY_HIDE_ADULT_GROUPS] = hide }
    }

    override suspend fun setAudioSoftwareFallback(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[KEY_AUDIO_SOFTWARE_FALLBACK] = enabled }
    }

    override suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { prefs -> prefs[KEY_ONBOARDING_COMPLETED] = completed }
    }

    override suspend fun update(transform: (UserPreferences) -> UserPreferences) {
        dataStore.edit { prefs ->
            val current = mapPreferences(prefs)
            val updated = transform(current)
            writePreferences(prefs, updated)
        }
    }

    private fun mapPreferences(prefs: Preferences): UserPreferences {
        val configuredLanguages = prefs[KEY_PREFERRED_LANGUAGES_CONFIGURED] == true
        val preferredLanguages = if (configuredLanguages) {
            prefs[KEY_PREFERRED_LANGUAGES]
                .orEmpty()
                .map { LanguageCode.fromStorageKey(it) }
                .filter { it != LanguageCode.UNSPECIFIED }
                .toSet()
        } else {
            val rawStored = prefs[KEY_PREFERRED_LANGUAGES]
            if (rawStored != null) {
                rawStored
                    .map { LanguageCode.fromStorageKey(it) }
                    .filter { it != LanguageCode.UNSPECIFIED }
                    .toSet()
            } else {
                UserPreferences.DEFAULT_PREFERRED_LANGUAGES
            }
        }

        val headersJson = prefs[KEY_CUSTOM_HEADERS_JSON]
        val customHeaders = if (headersJson.isNullOrBlank()) {
            emptyMap()
        } else {
            runCatching { json.decodeFromString<Map<String, String>>(headersJson) }
                .getOrDefault(emptyMap())
        }

        return UserPreferences(
            themeMode = readEnum(prefs[KEY_THEME_MODE], ThemeMode.DEFAULT),
            preferredLanguages = preferredLanguages,
            indiaFirstPriority = prefs[KEY_INDIA_FIRST_PRIORITY] ?: true,
            syncInterval = readEnum(prefs[KEY_SYNC_INTERVAL], SyncInterval.HOURS_12),
            bufferProfile = readEnum(prefs[KEY_BUFFER_PROFILE], BufferProfile.BALANCED),
            dataSaverCap = readEnum(prefs[KEY_DATA_SAVER_CAP], DataSaverCap.CAP_720P),
            customUserAgent = prefs[KEY_CUSTOM_USER_AGENT]?.trim()?.takeIf { it.isNotEmpty() },
            customHeaders = customHeaders,
            channelViewMode = readEnum(prefs[KEY_CHANNEL_VIEW_MODE], ChannelViewMode.LIST),
            activeProfileId = prefs[KEY_ACTIVE_PROFILE_ID]?.trim()?.takeIf { it.isNotEmpty() },
            hideAdultGroups = prefs[KEY_HIDE_ADULT_GROUPS] ?: true,
            audioSoftwareFallback = prefs[KEY_AUDIO_SOFTWARE_FALLBACK] ?: false,
            onboardingCompleted = prefs[KEY_ONBOARDING_COMPLETED] ?: false
        )
    }

    private fun writePreferences(prefs: MutablePreferences, updated: UserPreferences) {
        prefs[KEY_THEME_MODE] = updated.themeMode.name
        prefs[KEY_PREFERRED_LANGUAGES_CONFIGURED] = true
        prefs[KEY_PREFERRED_LANGUAGES] = updated.preferredLanguages
            .filter { it != LanguageCode.UNSPECIFIED }
            .map { it.name }
            .toSet()
        prefs[KEY_INDIA_FIRST_PRIORITY] = updated.indiaFirstPriority
        prefs[KEY_SYNC_INTERVAL] = updated.syncInterval.name
        prefs[KEY_BUFFER_PROFILE] = updated.bufferProfile.name
        prefs[KEY_DATA_SAVER_CAP] = updated.dataSaverCap.name

        val ua = updated.customUserAgent?.trim()
        if (ua.isNullOrEmpty()) {
            prefs.remove(KEY_CUSTOM_USER_AGENT)
        } else {
            prefs[KEY_CUSTOM_USER_AGENT] = ua
        }

        val cleanedHeaders = updated.customHeaders.entries
            .mapNotNull { (k, v) ->
                val cleanKey = k.trim()
                if (cleanKey.isEmpty()) null else cleanKey to v.trim()
            }
            .toMap()
        if (cleanedHeaders.isEmpty()) {
            prefs.remove(KEY_CUSTOM_HEADERS_JSON)
        } else {
            prefs[KEY_CUSTOM_HEADERS_JSON] = json.encodeToString(cleanedHeaders)
        }

        prefs[KEY_CHANNEL_VIEW_MODE] = updated.channelViewMode.name

        val profileId = updated.activeProfileId?.trim()
        if (profileId.isNullOrEmpty()) {
            prefs.remove(KEY_ACTIVE_PROFILE_ID)
        } else {
            prefs[KEY_ACTIVE_PROFILE_ID] = profileId
        }

        prefs[KEY_HIDE_ADULT_GROUPS] = updated.hideAdultGroups
        prefs[KEY_AUDIO_SOFTWARE_FALLBACK] = updated.audioSoftwareFallback
        prefs[KEY_ONBOARDING_COMPLETED] = updated.onboardingCompleted
    }

    private inline fun <reified T : Enum<T>> readEnum(raw: String?, default: T): T {
        if (raw.isNullOrBlank()) return default
        return runCatching { enumValueOf<T>(raw.trim()) }.getOrNull() ?: default
    }

    companion object {
        internal val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        internal val KEY_PREFERRED_LANGUAGES = stringSetPreferencesKey("preferred_languages")
        internal val KEY_PREFERRED_LANGUAGES_CONFIGURED =
            booleanPreferencesKey("preferred_languages_configured")
        internal val KEY_INDIA_FIRST_PRIORITY = booleanPreferencesKey("india_first_priority")
        internal val KEY_SYNC_INTERVAL = stringPreferencesKey("sync_interval")
        internal val KEY_BUFFER_PROFILE = stringPreferencesKey("buffer_profile")
        internal val KEY_DATA_SAVER_CAP = stringPreferencesKey("data_saver_cap")
        internal val KEY_CUSTOM_USER_AGENT = stringPreferencesKey("custom_user_agent")
        internal val KEY_CUSTOM_HEADERS_JSON = stringPreferencesKey("custom_headers_json")
        internal val KEY_CHANNEL_VIEW_MODE = stringPreferencesKey("channel_view_mode")
        internal val KEY_ACTIVE_PROFILE_ID = stringPreferencesKey("active_profile_id")
        internal val KEY_HIDE_ADULT_GROUPS = booleanPreferencesKey("hide_adult_groups")
        internal val KEY_AUDIO_SOFTWARE_FALLBACK = booleanPreferencesKey("audio_software_fallback")
        internal val KEY_ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
    }
}
