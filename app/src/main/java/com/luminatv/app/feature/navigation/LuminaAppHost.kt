package com.luminatv.app.feature.navigation

import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.luminatv.app.core.designsystem.component.UpdatePillState
import com.luminatv.app.core.updater.AppUpdateManager
import com.luminatv.app.core.updater.UpdateStatus
import com.luminatv.app.feature.setup.SetupScreen
import com.luminatv.app.player.engine.Media3PlayerController
import com.luminatv.app.player.engine.PlayerController
import com.luminatv.app.player.ui.FullscreenPlayerOverlay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

@Composable
fun LuminaAppHost(
    hasProfiles: Boolean,
    hasEpgData: Boolean,
    widthSizeClass: WindowWidthSizeClass,
    playerController: PlayerController,
    appUpdateManager: AppUpdateManager? = null,
    onRequestPip: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val navController = rememberNavController()
    val playerState by playerController.uiState.collectAsStateWithLifecycle()
    val updateStatus by remember(appUpdateManager) {
        appUpdateManager?.status ?: MutableStateFlow(UpdateStatus.Idle)
    }.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()

    val startDestination: LuminaRoute = remember {
        if (hasProfiles) LuminaRoute.MainShell else LuminaRoute.Setup(isAddProfileMode = false)
    }

    // If all profiles are removed while inside MainShell, return cleanly to Setup onboarding
    LaunchedEffect(hasProfiles) {
        if (!hasProfiles) {
            val currentRoute = navController.currentBackStackEntry?.destination?.route
            if (currentRoute != null && !currentRoute.contains("Setup")) {
                navController.navigate(LuminaRoute.Setup(isAddProfileMode = false)) {
                    popUpTo(0) { inclusive = true }
                }
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = startDestination,
        modifier = modifier
    ) {
        composable<LuminaRoute.Setup> { backStackEntry ->
            val route = backStackEntry.toRoute<LuminaRoute.Setup>()
            SetupScreen(
                isAddProfileMode = route.isAddProfileMode,
                editingProfileId = route.editingProfileId,
                onNavigateBack = {
                    navController.popBackStack()
                },
                onSetupComplete = {
                    if (route.isAddProfileMode) {
                        navController.popBackStack()
                    } else {
                        navController.navigate(LuminaRoute.MainShell) {
                            popUpTo<LuminaRoute.Setup> { inclusive = true }
                        }
                    }
                }
            )
        }

        composable<LuminaRoute.MainShell> {
            LuminaNavShell(
                widthSizeClass = widthSizeClass,
                hasEpgData = hasEpgData,
                playerState = playerState,
                onPlayChannel = { channel, queue ->
                    playerController.play(channel, queue)
                    playerController.expandFullscreen()
                },
                onTogglePlayPause = playerController::togglePlayPause,
                onZapNext = playerController::zapNext,
                onZapPrev = playerController::zapPrev,
                onStopPlayback = playerController::stop,
                onExpandMiniPlayer = playerController::expandFullscreen,
                onMinimizePlayer = playerController::minimizeToMiniPlayer,
                onSetBufferProfile = playerController::setBufferProfile,
                onSetAspectRatio = playerController::setAspectRatio,
                onSetAudioOnly = playerController::setAudioOnly,
                onNavigateToAddProfile = {
                    navController.navigate(LuminaRoute.Setup(isAddProfileMode = true))
                },
                updatePillState = updateStatus.toPillState(),
                onStartUpdate = {
                    val available = updateStatus as? UpdateStatus.Available
                    if (available != null && appUpdateManager != null) {
                        coroutineScope.launch {
                            appUpdateManager.downloadUpdate(available.info)
                        }
                    }
                },
                onInstallUpdate = {
                    val ready = updateStatus as? UpdateStatus.ReadyToInstall
                    if (ready != null) {
                        appUpdateManager?.installUpdate(ready.apkFile)
                    }
                },
                onRequestPip = onRequestPip,
                fullscreenPlayerContent = if (playerController is Media3PlayerController) {
                    { requestPip ->
                        FullscreenPlayerOverlay(
                            playerController = playerController,
                            onRequestPip = requestPip
                        )
                    }
                } else {
                    null
                }
            )
        }
    }
}

private fun UpdateStatus.toPillState(): UpdatePillState = when (this) {
    is UpdateStatus.Available -> UpdatePillState.Available(
        versionName = info.versionName,
        changelog = info.changelog,
        sizeLabel = formatUpdateSize(info.fileSizeBytes)
    )
    is UpdateStatus.Downloading -> UpdatePillState.Downloading(
        progressPercent = progressPercent,
        versionName = info?.versionName.orEmpty()
    )
    is UpdateStatus.ReadyToInstall -> UpdatePillState.ReadyToInstall(
        versionName = info?.versionName.orEmpty()
    )
    UpdateStatus.Idle,
    UpdateStatus.Checking,
    UpdateStatus.UpToDate,
    is UpdateStatus.Error -> UpdatePillState.Hidden
}

private fun formatUpdateSize(bytes: Long?): String? {
    if (bytes == null || bytes <= 0L) return null
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(java.util.Locale.US, "%.1f MB", mb)
}
