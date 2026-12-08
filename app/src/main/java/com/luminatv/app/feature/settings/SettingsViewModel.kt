package com.luminatv.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.luminatv.app.core.model.BufferProfile
import com.luminatv.app.core.model.DataSaverCap
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.SyncInterval
import com.luminatv.app.core.model.ThemeMode
import com.luminatv.app.core.security.ParentalPinManager
import com.luminatv.app.core.updater.AppUpdateManager
import com.luminatv.app.core.updater.UpdateStatus
import com.luminatv.app.data.preferences.UserPreferences
import com.luminatv.app.data.preferences.UserPreferencesRepository
import com.luminatv.app.data.repository.ProfileRepository
import com.luminatv.app.data.sync.HealthCheckProgress
import com.luminatv.app.data.sync.StreamHealthChecker
import com.luminatv.app.data.sync.SyncRepository
import com.luminatv.app.data.sync.SyncResult
import com.luminatv.app.data.sync.SyncStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel internal constructor(
    private val profileRepository: ProfileRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val syncRepository: SyncRepository,
    private val parentalPinManager: ParentalPinManager,
    private val streamHealthChecker: StreamHealthChecker,
    computationDispatcher: CoroutineDispatcher,
    private val appUpdateManager: AppUpdateManager? = null
) : ViewModel() {

    @Inject
    constructor(
        profileRepository: ProfileRepository,
        userPreferencesRepository: UserPreferencesRepository,
        syncRepository: SyncRepository,
        parentalPinManager: ParentalPinManager,
        streamHealthChecker: StreamHealthChecker,
        appUpdateManager: AppUpdateManager
    ) : this(
        profileRepository = profileRepository,
        userPreferencesRepository = userPreferencesRepository,
        syncRepository = syncRepository,
        parentalPinManager = parentalPinManager,
        streamHealthChecker = streamHealthChecker,
        computationDispatcher = Dispatchers.Default,
        appUpdateManager = appUpdateManager
    )

    private data class PinUiState(
        val isPinSet: Boolean = false,
        val feedbackMessage: String? = null,
        val errorMessage: String? = null
    )

    private val pinStateFlow = MutableStateFlow(PinUiState())
    private val actionMessageFlow = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            val isSet = parentalPinManager.isPinSet()
            pinStateFlow.update { it.copy(isPinSet = isSet) }
        }
    }

    private val baseDataFlow = combine(
        userPreferencesRepository.preferences,
        profileRepository.observeProfiles(),
        syncRepository.syncStatus,
        streamHealthChecker.progress
    ) { prefs, profiles, syncStatus, healthProgress ->
        BaseSettingsData(
            prefs = prefs,
            profiles = profiles,
            syncStatus = syncStatus,
            healthProgress = healthProgress
        )
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        baseDataFlow,
        pinStateFlow,
        actionMessageFlow,
        appUpdateManager?.status ?: MutableStateFlow(UpdateStatus.Idle)
    ) { base, pinState, actionMessage, updateStatus ->
        val activeId = base.profiles.firstOrNull { it.isActive }?.id ?: base.prefs.activeProfileId
        SettingsUiState(
            isLoading = false,
            themeMode = base.prefs.themeMode,
            profiles = base.profiles,
            activeProfileId = activeId,
            syncStatus = base.syncStatus,
            syncInterval = base.prefs.syncInterval,
            indiaFirstPriority = base.prefs.indiaFirstPriority,
            preferredLanguages = base.prefs.preferredLanguages,
            bufferProfile = base.prefs.bufferProfile,
            dataSaverCap = base.prefs.dataSaverCap,
            audioSoftwareFallback = base.prefs.audioSoftwareFallback,
            customUserAgent = base.prefs.customUserAgent.orEmpty(),
            customHeaders = base.prefs.customHeaders,
            hideAdultGroups = base.prefs.hideAdultGroups,
            isPinSet = pinState.isPinSet,
            pinFeedbackMessage = pinState.feedbackMessage,
            pinErrorMessage = pinState.errorMessage,
            healthCheckProgress = base.healthProgress,
            actionMessage = actionMessage,
            isCheckingUpdates = updateStatus is UpdateStatus.Checking,
            updateStatusMessage = updateStatus.toStatusMessage()
        )
    }
        .flowOn(computationDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = SettingsUiState(isLoading = true)
        )

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            userPreferencesRepository.setThemeMode(mode)
        }
    }

    fun switchProfile(profileId: String) {
        viewModelScope.launch {
            profileRepository.setActiveProfile(profileId)
            userPreferencesRepository.setActiveProfileId(profileId)
        }
    }

    fun deleteProfile(profileId: String) {
        viewModelScope.launch {
            profileRepository.deleteProfile(profileId)
        }
    }

    fun syncNow() {
        val profileId = uiState.value.activeProfileId ?: return
        viewModelScope.launch {
            actionMessageFlow.value = null
            when (val result = syncRepository.syncNow(profileId)) {
                is SyncResult.Success -> {
                    actionMessageFlow.value =
                        "Synced ${result.channelCount} channels (${result.epgProgramCount} EPG programs)"
                }
                is SyncResult.Failure -> {
                    actionMessageFlow.value = "Sync failed: ${result.message}"
                }
            }
        }
    }

    fun setSyncInterval(interval: SyncInterval) {
        val profileId = uiState.value.activeProfileId
        viewModelScope.launch {
            userPreferencesRepository.setSyncInterval(interval)
            if (interval == SyncInterval.MANUAL) {
                syncRepository.cancelPeriodicSync()
            } else {
                syncRepository.schedulePeriodicSync(interval, profileId)
            }
        }
    }

    fun setIndiaFirstPriority(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setIndiaFirstPriority(enabled)
        }
    }

    fun togglePreferredLanguage(language: LanguageCode) {
        val current = uiState.value.preferredLanguages
        val updated = if (language in current) current - language else current + language
        viewModelScope.launch {
            userPreferencesRepository.setPreferredLanguages(updated)
        }
    }

    fun setBufferProfile(profile: BufferProfile) {
        viewModelScope.launch {
            userPreferencesRepository.setBufferProfile(profile)
        }
    }

    fun setDataSaverCap(cap: DataSaverCap) {
        viewModelScope.launch {
            userPreferencesRepository.setDataSaverCap(cap)
        }
    }

    fun setAudioSoftwareFallback(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setAudioSoftwareFallback(enabled)
        }
    }

    fun saveCustomUserAgent(userAgent: String) {
        viewModelScope.launch {
            userPreferencesRepository.setCustomUserAgent(userAgent.trim().ifEmpty { null })
        }
    }

    fun upsertCustomHeader(key: String, value: String) {
        val cleanKey = key.trim()
        if (cleanKey.isEmpty()) return
        val updated = uiState.value.customHeaders.toMutableMap().apply {
            put(cleanKey, value.trim())
        }
        viewModelScope.launch {
            userPreferencesRepository.setCustomHeaders(updated)
        }
    }

    fun removeCustomHeader(key: String) {
        val updated = uiState.value.customHeaders.toMutableMap().apply {
            remove(key)
        }
        viewModelScope.launch {
            userPreferencesRepository.setCustomHeaders(updated)
        }
    }

    fun setHideAdultGroups(hide: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setHideAdultGroups(hide)
        }
    }

    fun setOrChangePin(currentPin: String?, newPin: String) {
        val cleanNewPin = newPin.trim()
        if (!isValidFourDigitPin(cleanNewPin)) {
            pinStateFlow.update {
                it.copy(
                    feedbackMessage = null,
                    errorMessage = "PIN must be exactly 4 digits"
                )
            }
            return
        }

        viewModelScope.launch {
            val pinAlreadySet = parentalPinManager.isPinSet()
            if (pinAlreadySet) {
                val cleanCurrent = currentPin?.trim().orEmpty()
                if (!parentalPinManager.verifyPin(cleanCurrent)) {
                    pinStateFlow.update {
                        it.copy(
                            isPinSet = true,
                            feedbackMessage = null,
                            errorMessage = "Current PIN is incorrect"
                        )
                    }
                    return@launch
                }
            }

            parentalPinManager.setPin(cleanNewPin)
            pinStateFlow.value = PinUiState(
                isPinSet = true,
                feedbackMessage = if (pinAlreadySet) "PIN updated" else "PIN enabled",
                errorMessage = null
            )
        }
    }

    fun clearPin(currentPin: String) {
        viewModelScope.launch {
            if (!parentalPinManager.isPinSet()) {
                pinStateFlow.value = PinUiState(isPinSet = false)
                return@launch
            }
            if (!parentalPinManager.verifyPin(currentPin.trim())) {
                pinStateFlow.update {
                    it.copy(
                        isPinSet = true,
                        feedbackMessage = null,
                        errorMessage = "Current PIN is incorrect"
                    )
                }
                return@launch
            }
            parentalPinManager.clearPin()
            pinStateFlow.value = PinUiState(
                isPinSet = false,
                feedbackMessage = "PIN cleared",
                errorMessage = null
            )
        }
    }

    fun dismissPinMessages() {
        pinStateFlow.update { it.copy(feedbackMessage = null, errorMessage = null) }
    }

    fun runBulkHealthCheck() {
        val profileId = uiState.value.activeProfileId ?: return
        viewModelScope.launch {
            streamHealthChecker.checkProfileChannels(profileId)
        }
    }

    fun checkForUpdates(manifestUrl: String) {
        val manager = appUpdateManager ?: return
        viewModelScope.launch {
            val target = manifestUrl.trim().ifBlank { AppUpdateManager.DEFAULT_UPDATE_MANIFEST_URL }
            manager.checkForUpdate(target)
        }
    }

    private fun UpdateStatus.toStatusMessage(): String? = when (this) {
        UpdateStatus.Idle -> null
        UpdateStatus.Checking -> "Checking for updates..."
        is UpdateStatus.Available -> "Update available: v${info.versionName} (use top-right pill to install)"
        is UpdateStatus.Downloading -> "Downloading update: $progressPercent%"
        is UpdateStatus.ReadyToInstall -> "Update ready to install${info?.let { " (v${it.versionName})" }.orEmpty()}"
        UpdateStatus.UpToDate -> "You're on the latest version"
        is UpdateStatus.Error -> message
    }

    private fun isValidFourDigitPin(pin: String): Boolean =
        pin.length == 4 && pin.all { it.isDigit() }

    private data class BaseSettingsData(
        val prefs: UserPreferences,
        val profiles: List<IptvProfile>,
        val syncStatus: SyncStatus,
        val healthProgress: HealthCheckProgress
    )
}
