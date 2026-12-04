package com.luminatv.app

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.luminatv.app.core.model.ThemeMode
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

@Immutable
data class MainUiState(
    val isLoading: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.DEFAULT,
    val hasProfiles: Boolean = false,
    val hasEpgData: Boolean = false
)

@HiltViewModel
class MainViewModel @Inject constructor(
    userPreferencesRepository: UserPreferencesRepository,
    profileRepository: ProfileRepository,
    epgRepository: EpgRepository,
    val playerController: PlayerController
) : ViewModel() {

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
