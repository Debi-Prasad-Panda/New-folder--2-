package com.luminatv.app.player.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.media.AudioManager
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SlowMotionVideo
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.luminatv.app.core.designsystem.component.ChannelLogo
import com.luminatv.app.core.designsystem.component.GlassCard
import com.luminatv.app.core.designsystem.component.LanguagePill
import com.luminatv.app.core.designsystem.component.LiveDot
import com.luminatv.app.core.designsystem.component.QualityBadge
import com.luminatv.app.core.designsystem.theme.ObsidianTextStyles
import com.luminatv.app.core.designsystem.theme.ObsidianTheme
import com.luminatv.app.core.model.AspectRatioMode
import com.luminatv.app.core.model.BufferProfile
import com.luminatv.app.core.model.ChannelPlaybackTarget
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.MediaTrackOption
import com.luminatv.app.core.model.PlayerUiState
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.SleepTimerOption
import com.luminatv.app.core.model.StreamStats
import com.luminatv.app.core.model.ThemeMode
import com.luminatv.app.player.engine.Media3PlayerController
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private enum class GestureHudType {
    BRIGHTNESS,
    VOLUME
}

private enum class PlayerSheetType {
    TRACKS,
    SPEED,
    BUFFER_PROFILE,
    SLEEP_TIMER
}

/**
 * Fullscreen live TV player overlay hosting Media3 [PlayerView], touch gestures for
 * brightness/volume/zapping, zap OSD banner, glass HUD controls, [ChannelSwitcherDrawer],
 * [StreamStatsOverlay], and track/buffer/sleep-timer sheets.
 */
@OptIn(UnstableApi::class)
@Composable
fun FullscreenPlayerOverlay(
    playerController: Media3PlayerController,
    onRequestPip: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by playerController.uiState.collectAsStateWithLifecycle()
    val streamStats by playerController.streamStats.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    var brightnessFraction by remember {
        val current = activity?.window?.attributes?.screenBrightness ?: -1f
        mutableFloatStateOf(if (current in 0f..1f) current else 0.5f)
    }
    var volumeFraction by remember {
        val max = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
        val cur = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: (max / 2)
        mutableFloatStateOf((cur.toFloat() / max.toFloat()).coerceIn(0f, 1f))
    }

    val playerViewHolder = remember { mutableStateOf<PlayerView?>(null) }
    var isLandscapeForced by remember { mutableStateOf(false) }

    LaunchedEffect(isLandscapeForced) {
        activity?.requestedOrientation = if (isLandscapeForced) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            playerViewHolder.value?.let { playerController.detachPlayerView(it) }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (!uiState.isAudioOnly) {
            val videoContainerModifier = when (uiState.aspectRatioMode) {
                AspectRatioMode.RATIO_16_9 -> Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)

                AspectRatioMode.RATIO_4_3 -> Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)

                else -> Modifier.fillMaxSize()
            }

            AndroidView(
                modifier = videoContainerModifier,
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        keepScreenOn = true
                        resizeMode = mapResizeMode(uiState.aspectRatioMode)
                        playerController.attachPlayerView(this)
                        playerViewHolder.value = this
                    }
                },
                update = { view ->
                    view.resizeMode = mapResizeMode(uiState.aspectRatioMode)
                    val targetPlayer = if (uiState.isAudioOnly) null else playerController.getExoPlayer()
                    if (view.player !== targetPlayer) {
                        view.player = targetPlayer
                    }
                }
            )
        } else {
            AudioOnlyBackdrop(
                channel = uiState.currentChannel,
                isPlaying = uiState.isPlaying,
                modifier = Modifier.fillMaxSize()
            )
        }

        FullscreenPlayerHudContent(
            uiState = uiState,
            streamStats = streamStats,
            brightnessFraction = brightnessFraction,
            volumeFraction = volumeFraction,
            onAdjustBrightness = { delta ->
                val updated = (brightnessFraction + delta).coerceIn(0.05f, 1f)
                brightnessFraction = updated
                activity?.window?.let { window ->
                    val lp = window.attributes
                    lp.screenBrightness = updated
                    window.attributes = lp
                }
            },
            onAdjustVolume = { delta ->
                val updated = (volumeFraction + delta).coerceIn(0f, 1f)
                volumeFraction = updated
                audioManager?.let { am ->
                    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    val targetVol = (updated * max).roundToInt().coerceIn(0, max)
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                }
            },
            onMinimize = playerController::minimizeToMiniPlayer,
            onTogglePlayPause = playerController::togglePlayPause,
            onZapNext = playerController::zapNext,
            onZapPrev = playerController::zapPrev,
            onSelectChannel = { channel ->
                playerController.play(channel, uiState.queue)
            },
            onRetryChannel = {
                uiState.currentChannel?.let { channel ->
                    playerController.play(channel, uiState.queue)
                }
            },
            onCycleAspectRatio = {
                val entries = AspectRatioMode.entries
                val nextIndex = (entries.indexOf(uiState.aspectRatioMode) + 1) % entries.size
                playerController.setAspectRatio(entries[nextIndex])
            },
            onSetBufferProfile = playerController::setBufferProfile,
            onSetAudioOnly = playerController::setAudioOnly,
            onSetScreenLocked = playerController::setScreenLocked,
            onSelectVideoTrack = playerController::selectVideoTrack,
            onSelectAudioTrack = playerController::selectAudioTrack,
            onSelectSubtitleTrack = playerController::selectSubtitleTrack,
            onScheduleSleepTimer = playerController::scheduleSleepTimer,
            onRequestPip = onRequestPip,
            onSeekTo = playerController::seekTo,
            onSeekBy = playerController::seekBy,
            onSetPlaybackSpeed = playerController::setPlaybackSpeed,
            onJumpToLive = playerController::jumpToLive,
            isLandscapeForced = isLandscapeForced,
            onToggleOrientation = { isLandscapeForced = !isLandscapeForced }
        )
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FullscreenPlayerHudContent(
    uiState: PlayerUiState,
    streamStats: StreamStats,
    brightnessFraction: Float,
    volumeFraction: Float,
    onAdjustBrightness: (Float) -> Unit,
    onAdjustVolume: (Float) -> Unit,
    onMinimize: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onZapNext: () -> Unit,
    onZapPrev: () -> Unit,
    onSelectChannel: (ChannelPlaybackTarget) -> Unit,
    onRetryChannel: () -> Unit,
    onCycleAspectRatio: () -> Unit,
    onSetBufferProfile: (BufferProfile) -> Unit,
    onSetAudioOnly: (Boolean) -> Unit,
    onSetScreenLocked: (Boolean) -> Unit,
    onSelectVideoTrack: (String?) -> Unit,
    onSelectAudioTrack: (String?) -> Unit,
    onSelectSubtitleTrack: (String?) -> Unit,
    onScheduleSleepTimer: (SleepTimerOption) -> Unit,
    onRequestPip: () -> Unit,
    modifier: Modifier = Modifier,
    onSeekTo: (Long) -> Unit = {},
    onSeekBy: (Long) -> Unit = {},
    onSetPlaybackSpeed: (Float) -> Unit = {},
    onJumpToLive: () -> Unit = {},
    isLandscapeForced: Boolean = false,
    onToggleOrientation: () -> Unit = {},
    initialHudVisible: Boolean = true,
    initialShowStats: Boolean = false
) {
    val colors = ObsidianTheme.colors
    var isHudVisible by remember { mutableStateOf(initialHudVisible) }
    var isDrawerOpen by remember { mutableStateOf(false) }
    var showStatsOverlay by remember { mutableStateOf(initialShowStats) }
    var activeSheet by remember { mutableStateOf<PlayerSheetType?>(null) }
    var activeGestureHud by remember { mutableStateOf<GestureHudType?>(null) }
    var showZapOsd by remember { mutableStateOf(false) }

    val channelKey = uiState.currentChannel?.stableKey
    LaunchedEffect(channelKey) {
        if (channelKey != null && !uiState.isInPipMode) {
            showZapOsd = true
            delay(3_500L)
            showZapOsd = false
        }
    }

    LaunchedEffect(isHudVisible, uiState.isPlaying, isDrawerOpen, activeSheet, uiState.isScreenLocked) {
        if (isHudVisible && uiState.isPlaying && !isDrawerOpen && activeSheet == null && !uiState.isScreenLocked) {
            delay(4_500L)
            isHudVisible = false
        }
    }

    if (uiState.isInPipMode) {
        return
    }

    val density = LocalDensity.current
    val swipeThresholdPx = with(density) { 72.dp.toPx() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(uiState.isScreenLocked, isDrawerOpen) {
                if (isDrawerOpen) return@pointerInput
                detectTapGestures(
                    onTap = {
                        if (uiState.isScreenLocked) {
                            isHudVisible = !isHudVisible
                        } else {
                            isHudVisible = !isHudVisible
                        }
                    }
                )
            }
            .pointerInput(uiState.isScreenLocked, isDrawerOpen) {
                if (uiState.isScreenLocked || isDrawerOpen) return@pointerInput
                var totalHorizontalDrag = 0f
                var totalVerticalDrag = 0f
                var isHorizontalGesture: Boolean? = null

                detectDragGestures(
                    onDragStart = {
                        totalHorizontalDrag = 0f
                        totalVerticalDrag = 0f
                        isHorizontalGesture = null
                    },
                    onDragEnd = {
                        if (isHorizontalGesture == true && abs(totalHorizontalDrag) > swipeThresholdPx) {
                            if (totalHorizontalDrag < 0f) onZapNext() else onZapPrev()
                        }
                        activeGestureHud = null
                    },
                    onDragCancel = {
                        activeGestureHud = null
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        totalHorizontalDrag += dragAmount.x
                        totalVerticalDrag += dragAmount.y

                        if (isHorizontalGesture == null &&
                            (abs(totalHorizontalDrag) > 16f || abs(totalVerticalDrag) > 16f)
                        ) {
                            isHorizontalGesture = abs(totalHorizontalDrag) > abs(totalVerticalDrag)
                        }

                        if (isHorizontalGesture == false && size.height > 0) {
                            val deltaFraction = -dragAmount.y / (size.height * 0.7f)
                            if (change.position.x < size.width / 2f) {
                                activeGestureHud = GestureHudType.BRIGHTNESS
                                onAdjustBrightness(deltaFraction)
                            } else {
                                activeGestureHud = GestureHudType.VOLUME
                                onAdjustVolume(deltaFraction)
                            }
                        }
                    }
                )
            }
    ) {
        // Buffering / Reconnect / Error Center Feedback
        if (uiState.isBuffering && uiState.errorMessage == null) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = colors.accent
            )
        }

        if (uiState.errorMessage != null) {
            GlassCard(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                contentPadding = PaddingValues(16.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (uiState.isBuffering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            color = colors.accent,
                            strokeWidth = 2.5.dp
                        )
                    }
                    Text(
                        text = uiState.errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textPrimary
                    )
                    if (!uiState.isBuffering) {
                        Button(onClick = onRetryChannel) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Retry Stream")
                        }
                    }
                }
            }
        }

        // Gesture Brightness / Volume HUD
        AnimatedVisibility(
            visible = activeGestureHud != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            val type = activeGestureHud ?: GestureHudType.BRIGHTNESS
            val fraction = if (type == GestureHudType.BRIGHTNESS) brightnessFraction else volumeFraction
            GestureMeterPill(
                icon = if (type == GestureHudType.BRIGHTNESS) {
                    Icons.Rounded.Brightness6
                } else {
                    Icons.AutoMirrored.Rounded.VolumeUp
                },
                label = if (type == GestureHudType.BRIGHTNESS) "Brightness" else "Volume",
                fraction = fraction
            )
        }

        // Zap OSD Banner
        AnimatedVisibility(
            visible = showZapOsd && !isHudVisible && !uiState.isScreenLocked && uiState.currentChannel != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .safeDrawingPadding()
                .padding(horizontal = 20.dp, vertical = 20.dp)
        ) {
            uiState.currentChannel?.let { channel ->
                ZapOsdBanner(channel = channel)
            }
        }

        // Stats for Nerds Overlay
        AnimatedVisibility(
            visible = showStatsOverlay && !uiState.isScreenLocked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopStart)
                .safeDrawingPadding()
                .padding(start = 16.dp, top = 72.dp)
        ) {
            StreamStatsOverlay(
                stats = streamStats,
                onDismiss = { showStatsOverlay = false }
            )
        }

        // Screen Lock Unlock Pill
        if (uiState.isScreenLocked) {
            AnimatedVisibility(
                visible = isHudVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .safeDrawingPadding()
                    .padding(bottom = 24.dp)
            ) {
                GlassCard(
                    onClick = { onSetScreenLocked(false) },
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LockOpen,
                            contentDescription = "Unlock screen",
                            tint = colors.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Screen Locked • Tap to Unlock",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.textPrimary
                        )
                    }
                }
            }
        }

        // Main Top & Bottom Glass HUD
        AnimatedVisibility(
            visible = isHudVisible && !uiState.isScreenLocked && !isDrawerOpen,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.72f),
                                Color.Transparent,
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.80f)
                            )
                        )
                    )
                    .safeDrawingPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HudCircleButton(
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Minimize player",
                            onClick = onMinimize
                        )

                        uiState.currentChannel?.let { channel ->
                            Column(modifier = Modifier.weight(1f, fill = false)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = channel.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    LiveDot(showLabel = true)
                                }
                                channel.currentProgramTitle?.let { title ->
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.78f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        uiState.sleepTimerRemainingMs?.let { remainingMs ->
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = colors.accent.copy(alpha = 0.22f),
                                border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.6f))
                            ) {
                                Text(
                                    text = formatCountdown(remainingMs),
                                    style = ObsidianTextStyles.clock,
                                    color = colors.accent,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        HudCircleButton(
                            icon = Icons.Rounded.ScreenRotation,
                            contentDescription = "Rotate screen",
                            isActive = isLandscapeForced,
                            onClick = onToggleOrientation
                        )
                        HudCircleButton(
                            icon = Icons.Rounded.List,
                            contentDescription = "Channel switcher",
                            onClick = { isDrawerOpen = true }
                        )
                        HudCircleButton(
                            icon = Icons.Rounded.QueryStats,
                            contentDescription = "Stats for Nerds",
                            isActive = showStatsOverlay,
                            onClick = { showStatsOverlay = !showStatsOverlay }
                        )
                        HudCircleButton(
                            icon = Icons.Rounded.PictureInPictureAlt,
                            contentDescription = "Picture in Picture",
                            onClick = onRequestPip
                        )
                        HudCircleButton(
                            icon = Icons.Rounded.Lock,
                            contentDescription = "Lock screen",
                            onClick = { onSetScreenLocked(true) }
                        )
                    }
                }

                // Bottom Controls
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Transport Row: Prev / -10s / Play-Pause / +10s / Next
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HudCircleButton(
                            icon = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous channel",
                            onClick = onZapPrev
                        )
                        if (uiState.isSeekable) {
                            Spacer(modifier = Modifier.width(12.dp))
                            HudCircleButton(
                                icon = Icons.Rounded.Replay10,
                                contentDescription = "Rewind 10 seconds",
                                onClick = { onSeekBy(-10_000L) }
                            )
                        }
                        Spacer(modifier = Modifier.width(20.dp))
                        Surface(
                            onClick = onTogglePlayPause,
                            shape = CircleShape,
                            color = colors.accent,
                            modifier = Modifier.size(56.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (uiState.isBuffering) {
                                    CircularProgressIndicator(
                                        color = Color(0xFF042130),
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(26.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (uiState.isPlaying) {
                                            Icons.Rounded.Pause
                                        } else {
                                            Icons.Rounded.PlayArrow
                                        },
                                        contentDescription = if (uiState.isPlaying) "Pause" else "Play",
                                        tint = Color(0xFF042130),
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.width(20.dp))
                        if (uiState.isSeekable) {
                            HudCircleButton(
                                icon = Icons.Rounded.Forward10,
                                contentDescription = "Forward 10 seconds",
                                onClick = { onSeekBy(10_000L) }
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                        }
                        HudCircleButton(
                            icon = Icons.Rounded.SkipNext,
                            contentDescription = "Next channel",
                            onClick = onZapNext
                        )
                    }

                    // Timeline / Live Edge Bar
                    if (uiState.isSeekable && uiState.durationMs > 0L) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = formatDuration(uiState.currentPositionMs),
                                style = ObsidianTextStyles.clock,
                                color = Color.White
                            )
                            Slider(
                                value = uiState.currentPositionMs.toFloat()
                                    .coerceIn(0f, uiState.durationMs.toFloat()),
                                onValueChange = { pos -> onSeekTo(pos.toLong()) },
                                valueRange = 0f..uiState.durationMs.toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = colors.accent,
                                    activeTrackColor = colors.accent,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = formatDuration(uiState.durationMs),
                                style = ObsidianTextStyles.clock,
                                color = Color.White.copy(alpha = 0.8f)
                            )
                        }
                    } else if (uiState.isLiveStream) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LiveDot(showLabel = true)
                            Surface(
                                onClick = onJumpToLive,
                                shape = RoundedCornerShape(999.dp),
                                color = Color.White.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = "Go Live",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.accent,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    // Quick Action Glass Bar
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            HudActionChip(
                                icon = Icons.Rounded.Tune,
                                label = "Tracks",
                                onClick = { activeSheet = PlayerSheetType.TRACKS }
                            )
                            HudActionChip(
                                icon = Icons.Rounded.SlowMotionVideo,
                                label = "${uiState.playbackSpeed}x",
                                isActive = uiState.playbackSpeed != 1.0f,
                                onClick = { activeSheet = PlayerSheetType.SPEED }
                            )
                            HudActionChip(
                                icon = Icons.Rounded.AspectRatio,
                                label = aspectRatioLabel(uiState.aspectRatioMode),
                                onClick = onCycleAspectRatio
                            )
                            HudActionChip(
                                icon = Icons.Rounded.Speed,
                                label = bufferProfileLabel(uiState.bufferProfile),
                                onClick = { activeSheet = PlayerSheetType.BUFFER_PROFILE }
                            )
                            HudActionChip(
                                icon = Icons.Rounded.Bedtime,
                                label = if (uiState.sleepTimerOption == SleepTimerOption.OFF) "Sleep" else "Timer",
                                isActive = uiState.sleepTimerOption != SleepTimerOption.OFF,
                                onClick = { activeSheet = PlayerSheetType.SLEEP_TIMER }
                            )
                            HudActionChip(
                                icon = Icons.Rounded.Headphones,
                                label = "Audio",
                                isActive = uiState.isAudioOnly,
                                onClick = { onSetAudioOnly(!uiState.isAudioOnly) }
                            )
                        }
                    }
                }
            }
        }

        // Slide-in Channel Switcher Drawer
        AnimatedVisibility(
            visible = isDrawerOpen,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable { isDrawerOpen = false }
            )
        }

        AnimatedVisibility(
            visible = isDrawerOpen,
            enter = slideInHorizontally(initialOffsetX = { it }),
            exit = slideOutHorizontally(targetOffsetX = { it }),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            ChannelSwitcherDrawer(
                channels = uiState.queue,
                currentChannelKey = uiState.currentChannel?.stableKey,
                onSelectChannel = { channel ->
                    onSelectChannel(channel)
                    isDrawerOpen = false
                },
                onDismiss = { isDrawerOpen = false }
            )
        }
    }

    // Bottom Sheets for Tracks, Buffer Profile, and Sleep Timer
    activeSheet?.let { sheet ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { activeSheet = null },
            sheetState = sheetState,
            containerColor = colors.surface
        ) {
            when (sheet) {
                PlayerSheetType.TRACKS -> TrackPickerSheetContent(
                    videoTracks = uiState.videoTracks,
                    audioTracks = uiState.audioTracks,
                    subtitleTracks = uiState.subtitleTracks,
                    onSelectVideo = onSelectVideoTrack,
                    onSelectAudio = onSelectAudioTrack,
                    onSelectSubtitle = onSelectSubtitleTrack
                )

                PlayerSheetType.SPEED -> PlaybackSpeedSheetContent(
                    selectedSpeed = uiState.playbackSpeed,
                    onSelect = { speed ->
                        onSetPlaybackSpeed(speed)
                        activeSheet = null
                    }
                )

                PlayerSheetType.BUFFER_PROFILE -> BufferProfileSheetContent(
                    selected = uiState.bufferProfile,
                    onSelect = { profile ->
                        onSetBufferProfile(profile)
                        activeSheet = null
                    }
                )

                PlayerSheetType.SLEEP_TIMER -> SleepTimerSheetContent(
                    selected = uiState.sleepTimerOption,
                    hasCurrentProgramEnd = uiState.currentChannel?.currentProgramEndEpochMs != null,
                    onSelect = { option ->
                        onScheduleSleepTimer(option)
                        activeSheet = null
                    }
                )
            }
        }
    }
}

@Composable
private fun AudioOnlyBackdrop(
    channel: ChannelPlaybackTarget?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    Box(
        modifier = modifier.background(
            Brush.radialGradient(
                colors = listOf(
                    colors.surfaceVariant,
                    colors.canvas
                )
            )
        ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(24.dp)
        ) {
            ChannelLogo(
                name = channel?.name ?: "Lumina TV",
                logoUrl = channel?.logoUrl,
                size = 96.dp,
                shape = RoundedCornerShape(24.dp)
            )
            Text(
                text = channel?.name ?: "Audio-Only Mode",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.textPrimary
            )
            channel?.currentProgramTitle?.let { program ->
                Text(
                    text = program,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isPlaying) {
                    LiveDot(showLabel = true, label = "AUDIO LIVE")
                } else {
                    Text(
                        text = "Audio Paused",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun ZapOsdBanner(
    channel: ChannelPlaybackTarget,
    modifier: Modifier = Modifier
) {
    val colors = ObsidianTheme.colors
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ChannelLogo(
                name = channel.name,
                logoUrl = channel.logoUrl,
                size = 52.dp,
                shape = RoundedCornerShape(12.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    channel.channelNumber?.let { num ->
                        Text(
                            text = num.toString().padStart(3, '0'),
                            style = ObsidianTextStyles.channelNumber,
                            color = colors.accent
                        )
                    }
                    Text(
                        text = channel.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    LiveDot(showLabel = false)
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (channel.primaryLanguage != LanguageCode.UNSPECIFIED) {
                        LanguagePill(language = channel.primaryLanguage)
                    }
                    QualityBadge(qualityTier = channel.qualityTier)
                }

                channel.currentProgramTitle?.let { nowTitle ->
                    Text(
                        text = "Now: $nowTitle",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                channel.nextProgramTitle?.let { nextTitle ->
                    Text(
                        text = "Next: $nextTitle",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun GestureMeterPill(
    icon: ImageVector,
    label: String,
    fraction: Float
) {
    val colors = ObsidianTheme.colors
    GlassCard(
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.width(140.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "$label ${(fraction * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textPrimary
                )
            }
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp),
                color = colors.accent,
                trackColor = colors.surfaceVariant
            )
        }
    }
}

@Composable
private fun HudCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    isActive: Boolean = false
) {
    val colors = ObsidianTheme.colors
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (isActive) colors.accent.copy(alpha = 0.25f) else colors.glassSurface,
        border = BorderStroke(
            width = 1.dp,
            color = if (isActive) colors.accent else colors.glassBorder
        ),
        modifier = Modifier.size(40.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (isActive) colors.accent else colors.textPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun HudActionChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    isActive: Boolean = false
) {
    val colors = ObsidianTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (isActive) colors.accent else colors.textPrimary,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (isActive) colors.accent else colors.textSecondary,
            maxLines = 1
        )
    }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackPickerSheetContent(
    videoTracks: List<MediaTrackOption>,
    audioTracks: List<MediaTrackOption>,
    subtitleTracks: List<MediaTrackOption>,
    onSelectVideo: (String?) -> Unit,
    onSelectAudio: (String?) -> Unit,
    onSelectSubtitle: (String?) -> Unit
) {
    val colors = ObsidianTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Stream Tracks",
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary
        )

        Text("Video Quality", style = MaterialTheme.typography.labelLarge, color = colors.textSecondary)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = videoTracks.none { it.isSelected },
                onClick = { onSelectVideo(null) },
                label = { Text("Auto") }
            )
            videoTracks.forEach { track ->
                FilterChip(
                    selected = track.isSelected,
                    onClick = { onSelectVideo(track.id) },
                    label = { Text(track.label) }
                )
            }
        }

        HorizontalDivider(color = colors.glassBorder)

        Text("Audio Track", style = MaterialTheme.typography.labelLarge, color = colors.textSecondary)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = audioTracks.none { it.isSelected },
                onClick = { onSelectAudio(null) },
                label = { Text("Auto") }
            )
            audioTracks.forEach { track ->
                FilterChip(
                    selected = track.isSelected,
                    onClick = { onSelectAudio(track.id) },
                    label = { Text(track.label) }
                )
            }
        }

        HorizontalDivider(color = colors.glassBorder)

        Text("Subtitles / CC", style = MaterialTheme.typography.labelLarge, color = colors.textSecondary)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = subtitleTracks.none { it.isSelected },
                onClick = { onSelectSubtitle(null) },
                label = { Text("Off") }
            )
            subtitleTracks.forEach { track ->
                FilterChip(
                    selected = track.isSelected,
                    onClick = { onSelectSubtitle(track.id) },
                    label = { Text(track.label) }
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun BufferProfileSheetContent(
    selected: BufferProfile,
    onSelect: (BufferProfile) -> Unit
) {
    val colors = ObsidianTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Buffer Profile",
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary
        )
        BufferProfile.entries.forEach { profile ->
            val isSelected = profile == selected
            val subtitle = when (profile) {
                BufferProfile.FAST_ZAP -> "Minimal latency (0.5s start) for rapid channel zapping"
                BufferProfile.BALANCED -> "Balanced startup (1.5s) and smooth playback"
                BufferProfile.ANTI_FREEZE -> "Large buffer (up to 50s) for unstable networks"
            }
            Surface(
                onClick = { onSelect(profile) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = if (isSelected) colors.accent.copy(alpha = 0.16f) else colors.surfaceVariant,
                border = BorderStroke(1.dp, if (isSelected) colors.accent else colors.glassBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = bufferProfileLabel(profile),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (isSelected) colors.accent else colors.textPrimary
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun SleepTimerSheetContent(
    selected: SleepTimerOption,
    hasCurrentProgramEnd: Boolean,
    onSelect: (SleepTimerOption) -> Unit
) {
    val colors = ObsidianTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Sleep Timer",
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary
        )
        SleepTimerOption.entries.forEach { option ->
            val enabled = option != SleepTimerOption.END_OF_PROGRAM || hasCurrentProgramEnd
            val isSelected = option == selected
            val label = when (option) {
                SleepTimerOption.OFF -> "Off"
                SleepTimerOption.MINUTES_15 -> "15 minutes"
                SleepTimerOption.MINUTES_30 -> "30 minutes"
                SleepTimerOption.MINUTES_60 -> "60 minutes"
                SleepTimerOption.END_OF_PROGRAM -> "End of current program"
            }
            Surface(
                onClick = { if (enabled) onSelect(option) },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = if (isSelected) colors.accent.copy(alpha = 0.16f) else colors.surfaceVariant,
                border = BorderStroke(1.dp, if (isSelected) colors.accent else colors.glassBorder)
            ) {
                Text(
                    text = if (enabled) label else "$label (No EPG end time)",
                    style = MaterialTheme.typography.titleSmall,
                    color = when {
                        !enabled -> colors.textMuted
                        isSelected -> colors.accent
                        else -> colors.textPrimary
                    },
                    modifier = Modifier.padding(14.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@OptIn(UnstableApi::class)
internal fun mapResizeMode(mode: AspectRatioMode): Int = when (mode) {
    AspectRatioMode.FIT,
    AspectRatioMode.RATIO_16_9,
    AspectRatioMode.RATIO_4_3 -> AspectRatioFrameLayout.RESIZE_MODE_FIT

    AspectRatioMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    AspectRatioMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
}

private fun aspectRatioLabel(mode: AspectRatioMode): String = when (mode) {
    AspectRatioMode.FIT -> "Fit"
    AspectRatioMode.FILL -> "Fill"
    AspectRatioMode.RATIO_16_9 -> "16:9"
    AspectRatioMode.RATIO_4_3 -> "4:3"
    AspectRatioMode.STRETCH -> "Stretch"
}

private fun bufferProfileLabel(profile: BufferProfile): String = when (profile) {
    BufferProfile.FAST_ZAP -> "Fast Zap"
    BufferProfile.BALANCED -> "Balanced"
    BufferProfile.ANTI_FREEZE -> "Anti-Freeze"
}

private fun formatCountdown(remainingMs: Long): String {
    val totalSeconds = (remainingMs / 1_000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

private fun formatDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1_000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

@Composable
private fun PlaybackSpeedSheetContent(
    selectedSpeed: Float,
    onSelect: (Float) -> Unit
) {
    val colors = ObsidianTheme.colors
    val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Playback Speed",
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary
        )
        speeds.forEach { speed ->
            val isSelected = speed == selectedSpeed
            GlassCard(
                onClick = { onSelect(speed) },
                borderColor = if (isSelected) colors.accent else colors.glassBorder,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (speed == 1.0f) "1.0x (Normal)" else "${speed}x",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isSelected) colors.accent else colors.textPrimary,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private val previewPlayerState = PlayerUiState(
    currentChannel = ChannelPlaybackTarget(
        stableKey = "ch_101",
        name = "DD National HD",
        channelNumber = 101,
        streamUrl = "https://cdn.example.com/101.m3u8",
        category = "Entertainment",
        primaryLanguage = LanguageCode.HINDI,
        qualityTier = QualityTier.FHD_1080P,
        currentProgramTitle = "Evening National News",
        nextProgramTitle = "Prime Time Drama"
    ),
    isPlaying = true,
    isFullscreen = true,
    sleepTimerOption = SleepTimerOption.MINUTES_30,
    sleepTimerRemainingMs = 24 * 60_000L + 15_000L
)

private val previewStats = StreamStats(
    resolutionWidth = 1920,
    resolutionHeight = 1080,
    frameRate = 50f,
    videoCodec = "avc1.64002a",
    audioCodec = "mp4a.40.2",
    videoBitrateBps = 5_800_000L,
    audioBitrateBps = 192_000L,
    bufferedDurationMs = 4_200L,
    totalBandwidthBps = 14_200_000L,
    droppedFrameCount = 0,
    activeUrl = "https://cdn.example.com/101.m3u8"
)

@Preview(name = "FullscreenHUD - Dark", showBackground = true, widthDp = 800, heightDp = 380)
@Composable
private fun FullscreenPlayerHudDarkPreview() {
    ObsidianTheme(themeMode = ThemeMode.DARK) {
        Box(modifier = Modifier.fillMaxSize().background(Color(0xFF070A10))) {
            FullscreenPlayerHudContent(
                uiState = previewPlayerState,
                streamStats = previewStats,
                brightnessFraction = 0.7f,
                volumeFraction = 0.6f,
                onAdjustBrightness = {},
                onAdjustVolume = {},
                onMinimize = {},
                onTogglePlayPause = {},
                onZapNext = {},
                onZapPrev = {},
                onSelectChannel = {},
                onRetryChannel = {},
                onCycleAspectRatio = {},
                onSetBufferProfile = {},
                onSetAudioOnly = {},
                onSetScreenLocked = {},
                onSelectVideoTrack = {},
                onSelectAudioTrack = {},
                onSelectSubtitleTrack = {},
                onScheduleSleepTimer = {},
                onRequestPip = {},
                initialHudVisible = true,
                initialShowStats = true
            )
        }
    }
}

@Preview(name = "FullscreenHUD - Light", showBackground = true, widthDp = 800, heightDp = 380)
@Composable
private fun FullscreenPlayerHudLightPreview() {
    ObsidianTheme(themeMode = ThemeMode.LIGHT) {
        Box(modifier = Modifier.fillMaxSize().background(Color(0xFF1E293B))) {
            FullscreenPlayerHudContent(
                uiState = previewPlayerState,
                streamStats = previewStats,
                brightnessFraction = 0.7f,
                volumeFraction = 0.6f,
                onAdjustBrightness = {},
                onAdjustVolume = {},
                onMinimize = {},
                onTogglePlayPause = {},
                onZapNext = {},
                onZapPrev = {},
                onSelectChannel = {},
                onRetryChannel = {},
                onCycleAspectRatio = {},
                onSetBufferProfile = {},
                onSetAudioOnly = {},
                onSetScreenLocked = {},
                onSelectVideoTrack = {},
                onSelectAudioTrack = {},
                onSelectSubtitleTrack = {},
                onScheduleSleepTimer = {},
                onRequestPip = {},
                initialHudVisible = true,
                initialShowStats = false
            )
        }
    }
}
