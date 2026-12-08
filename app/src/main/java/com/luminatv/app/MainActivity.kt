package com.luminatv.app

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.RequiresApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.AspectRatioMode
import com.luminatv.app.core.model.ThemeMode
import com.luminatv.app.feature.navigation.LuminaAppHost
import com.luminatv.app.player.engine.Media3PlayerController
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val mainViewModel: MainViewModel by viewModels()

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_PIP_TOGGLE_PLAY_PAUSE -> mainViewModel.playerController.togglePlayPause()
                ACTION_PIP_ZAP_NEXT -> mainViewModel.playerController.zapNext()
                ACTION_PIP_ZAP_PREV -> mainViewModel.playerController.zapPrev()
            }
        }
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ContextCompat.registerReceiver(
            this,
            pipActionReceiver,
            IntentFilter().apply {
                addAction(ACTION_PIP_TOGGLE_PLAY_PAUSE)
                addAction(ACTION_PIP_ZAP_NEXT)
                addAction(ACTION_PIP_ZAP_PREV)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        setContent {
            val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
            val playerState by mainViewModel.playerController.uiState.collectAsStateWithLifecycle()
            val windowSizeClass = calculateWindowSizeClass(this)
            val systemInDark = isSystemInDarkTheme()
            val isDark = when (uiState.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> systemInDark
            }

            DisposableEffect(isDark) {
                val barStyle = if (isDark) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle
                )
                onDispose {}
            }

            LaunchedEffect(
                playerState.isPlaying,
                playerState.isFullscreen,
                playerState.isAudioOnly,
                playerState.aspectRatioMode
            ) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isPipSupported()) {
                    val autoEnter = playerState.isFullscreen &&
                        playerState.isPlaying &&
                        !playerState.isAudioOnly
                    setPictureInPictureParams(
                        buildPipParams(
                            isPlaying = playerState.isPlaying,
                            aspectRatioMode = playerState.aspectRatioMode,
                            autoEnter = autoEnter
                        )
                    )
                }
            }

            ObsidianTheme(themeMode = uiState.themeMode) {
                if (uiState.isLoading) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = ObsidianTheme.colors.canvas
                    ) {}
                } else {
                    LuminaAppHost(
                        hasProfiles = uiState.hasProfiles,
                        hasEpgData = uiState.hasEpgData,
                        widthSizeClass = windowSizeClass.widthSizeClass,
                        playerController = mainViewModel.playerController,
                        appUpdateManager = mainViewModel.appUpdateManager,
                        onRequestPip = { enterPipIfPossible() }
                    )
                }
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S) {
            val playerState = mainViewModel.playerController.uiState.value
            if (playerState.isFullscreen && playerState.isPlaying && !playerState.isAudioOnly) {
                enterPipIfPossible()
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        (mainViewModel.playerController as? Media3PlayerController)?.setInPipMode(
            isInPictureInPictureMode
        )
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(pipActionReceiver) }
        super.onDestroy()
    }

    private fun isPipSupported(): Boolean =
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun enterPipIfPossible() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isPipSupported()) return
        val playerState = mainViewModel.playerController.uiState.value
        if (playerState.currentChannel == null || playerState.isAudioOnly) return
        val params = buildPipParams(
            isPlaying = playerState.isPlaying,
            aspectRatioMode = playerState.aspectRatioMode,
            autoEnter = playerState.isFullscreen && playerState.isPlaying
        )
        runCatching { enterPictureInPictureMode(params) }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildPipParams(
        isPlaying: Boolean,
        aspectRatioMode: AspectRatioMode,
        autoEnter: Boolean
    ): PictureInPictureParams {
        val ratio = when (aspectRatioMode) {
            AspectRatioMode.RATIO_4_3 -> Rational(4, 3)
            else -> Rational(16, 9)
        }
        val prevAction = RemoteAction(
            Icon.createWithResource(this, android.R.drawable.ic_media_previous),
            "Previous",
            "Previous channel",
            PendingIntent.getBroadcast(
                this,
                101,
                Intent(ACTION_PIP_ZAP_PREV).setPackage(packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
        val playPauseAction = RemoteAction(
            Icon.createWithResource(
                this,
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            ),
            if (isPlaying) "Pause" else "Play",
            if (isPlaying) "Pause playback" else "Resume playback",
            PendingIntent.getBroadcast(
                this,
                102,
                Intent(ACTION_PIP_TOGGLE_PLAY_PAUSE).setPackage(packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
        val nextAction = RemoteAction(
            Icon.createWithResource(this, android.R.drawable.ic_media_next),
            "Next",
            "Next channel",
            PendingIntent.getBroadcast(
                this,
                103,
                Intent(ACTION_PIP_ZAP_NEXT).setPackage(packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )

        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(ratio)
            .setActions(listOf(prevAction, playPauseAction, nextAction))

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
        }
        return builder.build()
    }

    private companion object {
        const val ACTION_PIP_TOGGLE_PLAY_PAUSE = "com.luminatv.app.action.PIP_TOGGLE_PLAY_PAUSE"
        const val ACTION_PIP_ZAP_NEXT = "com.luminatv.app.action.PIP_ZAP_NEXT"
        const val ACTION_PIP_ZAP_PREV = "com.luminatv.app.action.PIP_ZAP_PREV"
    }
}
