package com.luminatv.app.feature.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.luminatv.app.core.model.AuthPlacement
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.JsonFieldMapping
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.ProfileSecret
import com.luminatv.app.core.model.SourceMode
import com.luminatv.app.data.preferences.UserPreferences
import com.luminatv.app.data.preferences.UserPreferencesRepository
import com.luminatv.app.data.repository.ProfileRepository
import com.luminatv.app.data.sync.PlaylistSyncCoordinator
import com.luminatv.app.data.sync.SyncRepository
import com.luminatv.app.data.sync.SyncResult
import dagger.hilt.android.lifecycle.HiltViewModel
import java.net.URI
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class SetupViewModel @Inject constructor(
    private val profileRepository: ProfileRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val syncRepository: SyncRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(SetupUiState())
    val uiState: StateFlow<SetupUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<SetupEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<SetupEvent> = _events.asSharedFlow()

    private var configuredKey: String? = null

    fun configure(isAddProfileMode: Boolean, editingProfileId: String? = null) {
        val key = "$isAddProfileMode:${editingProfileId.orEmpty()}"
        if (configuredKey == key) return
        configuredKey = key

        _uiState.update {
            it.copy(
                isAddProfileMode = isAddProfileMode,
                editingProfileId = editingProfileId
            )
        }

        if (!editingProfileId.isNullOrBlank()) {
            viewModelScope.launch {
                val loaded = profileRepository.getProfileWithSecret(editingProfileId) ?: return@launch
                val (profile, secret) = loaded
                _uiState.update {
                    it.copy(
                        isAddProfileMode = true,
                        editingProfileId = profile.id,
                        profileName = profile.name,
                        sourceMode = profile.sourceMode,
                        baseUrl = profile.baseUrl,
                        epgUrl = profile.epgUrl.orEmpty(),
                        apiKey = secret.apiKey,
                        authPlacement = profile.authPlacement,
                        customHeaderName = profile.customHeaderName,
                        queryParamName = profile.queryParamName,
                        username = secret.username,
                        password = secret.password,
                        jsonFieldMapping = profile.jsonFieldMapping,
                        customHeaders = secret.customHeaders.entries.map { (k, v) ->
                            CustomHeaderDraft(key = k, value = v)
                        }
                    )
                }
            }
        }
    }

    fun updateProfileName(name: String) {
        _uiState.update { it.copy(profileName = name, saveErrorMessage = null) }
    }

    fun updateSourceMode(mode: SourceMode) {
        _uiState.update {
            it.copy(
                sourceMode = mode,
                connectionPreview = null,
                testErrorMessage = null,
                saveErrorMessage = null
            )
        }
    }

    fun updateBaseUrl(url: String) {
        _uiState.update {
            it.copy(
                baseUrl = url,
                connectionPreview = null,
                testErrorMessage = null,
                saveErrorMessage = null
            )
        }
    }

    fun pasteUrlFromClipboard(clipboardText: String) {
        val trimmed = clipboardText.trim()
        if (trimmed.isEmpty()) return
        _uiState.update {
            it.copy(
                baseUrl = trimmed,
                connectionPreview = null,
                testErrorMessage = null,
                saveErrorMessage = null
            )
        }
    }

    fun updateEpgUrl(url: String) {
        _uiState.update {
            it.copy(
                epgUrl = url,
                connectionPreview = null,
                testErrorMessage = null,
                saveErrorMessage = null
            )
        }
    }

    fun updateApiKey(apiKey: String) {
        _uiState.update {
            it.copy(
                apiKey = apiKey,
                connectionPreview = null,
                testErrorMessage = null,
                saveErrorMessage = null
            )
        }
    }

    fun pasteApiKeyFromClipboard(clipboardText: String) {
        val trimmed = clipboardText.trim()
        if (trimmed.isEmpty()) return
        updateApiKey(trimmed)
    }

    fun updateAuthPlacement(placement: AuthPlacement) {
        _uiState.update {
            it.copy(
                authPlacement = placement,
                connectionPreview = null,
                testErrorMessage = null,
                saveErrorMessage = null
            )
        }
    }

    fun updateCustomHeaderName(name: String) {
        _uiState.update {
            it.copy(
                customHeaderName = name,
                connectionPreview = null,
                testErrorMessage = null
            )
        }
    }

    fun updateQueryParamName(name: String) {
        _uiState.update {
            it.copy(
                queryParamName = name,
                connectionPreview = null,
                testErrorMessage = null
            )
        }
    }

    fun updateUsername(username: String) {
        _uiState.update {
            it.copy(
                username = username,
                connectionPreview = null,
                testErrorMessage = null,
                saveErrorMessage = null
            )
        }
    }

    fun updatePassword(password: String) {
        _uiState.update {
            it.copy(
                password = password,
                connectionPreview = null,
                testErrorMessage = null,
                saveErrorMessage = null
            )
        }
    }

    fun toggleAdvancedExpanded() {
        _uiState.update { it.copy(isAdvancedExpanded = !it.isAdvancedExpanded) }
    }

    fun updateJsonFieldMapping(transform: (JsonFieldMapping) -> JsonFieldMapping) {
        _uiState.update {
            it.copy(
                jsonFieldMapping = transform(it.jsonFieldMapping),
                connectionPreview = null,
                testErrorMessage = null
            )
        }
    }

    fun addCustomHeader() {
        _uiState.update {
            it.copy(
                customHeaders = it.customHeaders + CustomHeaderDraft(),
                connectionPreview = null,
                testErrorMessage = null
            )
        }
    }

    fun updateCustomHeader(id: String, key: String, value: String) {
        _uiState.update { current ->
            current.copy(
                customHeaders = current.customHeaders.map { header ->
                    if (header.id == id) header.copy(key = key, value = value) else header
                },
                connectionPreview = null,
                testErrorMessage = null
            )
        }
    }

    fun removeCustomHeader(id: String) {
        _uiState.update { current ->
            current.copy(
                customHeaders = current.customHeaders.filterNot { it.id == id },
                connectionPreview = null,
                testErrorMessage = null
            )
        }
    }

    fun toggleLanguage(language: LanguageCode) {
        _uiState.update { current ->
            val updated = current.selectedLanguages.toMutableSet()
            if (!updated.add(language)) {
                updated.remove(language)
            }
            current.copy(selectedLanguages = updated)
        }
    }

    fun toggleShowAllGlobalLanguages() {
        _uiState.update { it.copy(showAllGlobalLanguages = !it.showAllGlobalLanguages) }
    }

    fun testConnection() {
        val current = _uiState.value
        if (!current.canTestOrSave || current.isTesting || current.isSaving) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isTesting = true,
                    connectionPreview = null,
                    testErrorMessage = null
                )
            }
            val (profile, secret) = buildDraft(current)
            val result = try {
                syncRepository.testConnection(profile, secret)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Result.failure(t)
            }

            result.fold(
                onSuccess = { preview ->
                    if (preview.isSuccess) {
                        _uiState.update {
                            it.copy(
                                isTesting = false,
                                connectionPreview = preview,
                                testErrorMessage = null
                            )
                        }
                    } else {
                        val msg = sanitizeError(
                            preview.serverMessage ?: "Connection check returned no channels",
                            secret
                        )
                        _uiState.update {
                            it.copy(
                                isTesting = false,
                                connectionPreview = null,
                                testErrorMessage = msg
                            )
                        }
                    }
                },
                onFailure = { err ->
                    val msg = sanitizeError(
                        err.message ?: "Unable to connect to IPTV source",
                        secret
                    )
                    _uiState.update {
                        it.copy(
                            isTesting = false,
                            connectionPreview = null,
                            testErrorMessage = msg
                        )
                    }
                }
            )
        }
    }

    fun saveProfile() {
        val current = _uiState.value
        if (!current.canTestOrSave || current.isSaving) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, saveErrorMessage = null) }
            val (profile, secret) = buildDraft(current)
            try {
                val saved = profileRepository.saveProfile(
                    profile = profile,
                    secret = secret,
                    setActive = true
                )

                if (!current.isAddProfileMode) {
                    val effectiveLanguages = current.selectedLanguages
                        .ifEmpty { UserPreferences.DEFAULT_PREFERRED_LANGUAGES }
                    userPreferencesRepository.setPreferredLanguages(effectiveLanguages)
                    userPreferencesRepository.setOnboardingCompleted(true)
                }

                val syncInterval = userPreferencesRepository.preferences.first().syncInterval
                syncRepository.schedulePeriodicSync(syncInterval, saved.id)

                val syncResult = syncRepository.syncNow(saved.id)
                if (syncResult is SyncResult.Failure && syncResult.isTransient) {
                    syncRepository.enqueueImmediateSync(saved.id)
                }

                _uiState.update { it.copy(isSaving = false) }
                _events.emit(SetupEvent.Completed(profileId = saved.id, syncResult = syncResult))
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isSaving = false) }
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        saveErrorMessage = sanitizeError(
                            t.message ?: "Failed to save profile",
                            secret
                        )
                    )
                }
            }
        }
    }

    private fun buildDraft(state: SetupUiState): Pair<IptvProfile, ProfileSecret> {
        val resolvedName = state.profileName.trim().ifEmpty {
            deriveDefaultProfileName(state.sourceMode, state.baseUrl)
        }
        val headersMap = state.customHeaders
            .mapNotNull { draft ->
                val k = draft.key.trim()
                val v = draft.value.trim()
                if (k.isNotEmpty() && v.isNotEmpty()) k to v else null
            }
            .toMap()

        val profile = IptvProfile(
            id = state.editingProfileId.orEmpty(),
            name = resolvedName,
            sourceMode = state.sourceMode,
            baseUrl = state.baseUrl.trim(),
            epgUrl = state.epgUrl.trim().ifBlank { null },
            authPlacement = state.authPlacement,
            queryParamName = state.queryParamName.trim().ifEmpty { "api_key" },
            customHeaderName = state.customHeaderName.trim().ifEmpty { "X-API-Key" },
            jsonFieldMapping = state.jsonFieldMapping
        )
        val secret = ProfileSecret(
            apiKey = state.apiKey.trim(),
            username = state.username.trim(),
            password = state.password,
            customHeaders = headersMap
        )
        return profile to secret
    }

    private fun sanitizeError(message: String, secret: ProfileSecret): String {
        var sanitized = PlaylistSyncCoordinator.redactErrorMessage(message)
        if (secret.apiKey.isNotBlank()) {
            sanitized = sanitized.replace(secret.apiKey, "***")
        }
        if (secret.password.isNotBlank()) {
            sanitized = sanitized.replace(secret.password, "***")
        }
        return sanitized
    }

    companion object {
        fun deriveDefaultProfileName(sourceMode: SourceMode, baseUrl: String): String {
            val host = runCatching {
                URI(baseUrl.trim()).host?.takeIf { it.isNotBlank() }
            }.getOrNull()

            return when (sourceMode) {
                SourceMode.REST_JSON -> host?.let { "REST ($it)" } ?: "REST JSON Feed"
                SourceMode.M3U_XMLTV -> host?.let { "M3U ($it)" } ?: "M3U Playlist"
                SourceMode.XTREAM_CODES -> host?.let { "Xtream ($it)" } ?: "Xtream Profile"
            }
        }
    }
}
