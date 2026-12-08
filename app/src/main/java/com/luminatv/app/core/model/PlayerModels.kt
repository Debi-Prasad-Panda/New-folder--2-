package com.luminatv.app.core.model

import androidx.compose.runtime.Immutable

@Immutable
data class StreamStats(
    val resolutionWidth: Int = 0,
    val resolutionHeight: Int = 0,
    val frameRate: Float = 0f,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val videoBitrateBps: Long = 0L,
    val audioBitrateBps: Long = 0L,
    val bufferedDurationMs: Long = 0L,
    val totalBandwidthBps: Long = 0L,
    val droppedFrameCount: Int = 0,
    val isCellularConnection: Boolean = false,
    val activeUrl: String = ""
)

@Immutable
data class MediaTrackOption(
    val id: String,
    val label: String,
    val language: String? = null,
    val bitrateBps: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    val isSelected: Boolean = false
)

@Immutable
data class PlayerUiState(
    val currentChannel: ChannelPlaybackTarget? = null,
    val queue: List<ChannelPlaybackTarget> = emptyList(),
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isFullscreen: Boolean = false,
    val isMiniPlayerVisible: Boolean = false,
    val isAudioOnly: Boolean = false,
    val isScreenLocked: Boolean = false,
    val isInPipMode: Boolean = false,
    val aspectRatioMode: AspectRatioMode = AspectRatioMode.FIT,
    val bufferProfile: BufferProfile = BufferProfile.BALANCED,
    val sleepTimerOption: SleepTimerOption = SleepTimerOption.OFF,
    val sleepTimerRemainingMs: Long? = null,
    val reconnectAttempt: Int = 0,
    val maxReconnectAttempts: Int = 3,
    val errorMessage: String? = null,
    val videoTracks: List<MediaTrackOption> = emptyList(),
    val audioTracks: List<MediaTrackOption> = emptyList(),
    val subtitleTracks: List<MediaTrackOption> = emptyList(),
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val isSeekable: Boolean = false,
    val isLiveStream: Boolean = true,
    val playbackSpeed: Float = 1.0f
)
