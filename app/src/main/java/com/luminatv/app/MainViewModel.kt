package com.luminatv.app

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.luminatv.app.core.model.ThemeMode
import com.luminatv.app.core.updater.AppUpdateManager
import com.luminatv.app.data.preferences.UserPreferencesRepository
import com.luminatv.app.data.repository.EpgRepository
import com.luminatv.app.data.repository.ProfileRepository
import com.luminatv.app.player.engine.PlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class MainUiState(
    val isLoading: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.DEFAULT,
    val hasProfiles: Boolean = false,
    val hasEpgData: Boolean = false
)

@HiltViewModel
class MainViewModel private constructor(
    userPreferencesRepository: UserPreferencesRepository,
    profileRepository: ProfileRepository,
    epgRepository: EpgRepository,
    val playerController: PlayerController,
    val appUpdateManager: AppUpdateManager?,
    @Suppress("UNUSED_PARAMETER") marker: Boolean
) : ViewModel() {

    @Inject
    constructor(
        userPreferencesRepository: UserPreferencesRepository,
        profileRepository: ProfileRepository,
        epgRepository: EpgRepository,
        playerController: PlayerController,
        appUpdateManager: AppUpdateManager
    ) : this(
        userPreferencesRepository = userPreferencesRepository,
        profileRepository = profileRepository,
        epgRepository = epgRepository,
        playerController = playerController,
        appUpdateManager = appUpdateManager,
        marker = false
    )

    internal constructor(
        userPreferencesRepository: UserPreferencesRepository,
        profileRepository: ProfileRepository,
        epgRepository: EpgRepository,
        playerController: PlayerController
    ) : this(
        userPreferencesRepository = userPreferencesRepository,
        profileRepository = profileRepository,
        epgRepository = epgRepository,
        playerController = playerController,
        appUpdateManager = null,
        marker = true
    )

    init {
        if (appUpdateManager != null) {
            viewModelScope.launch {
                appUpdateManager.checkForUpdate()
            }
        }
    }

    val uiState: StateFlow<MainUiState> = combine(
        userPreferencesRepository.preferences,
        profileRepository.observeProfiles(),
        epgRepository.observeHasEpgData()
    ) { prefs, profiles, hasEpg ->
        MainUiState(
            isLoading = false,
            themeMode = prefs.themeMode,
            hasProfiles = profiles.isNotEmpty(),
            hasEpgData = hasEpg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MainUiState(isLoading = true)
    )
}
