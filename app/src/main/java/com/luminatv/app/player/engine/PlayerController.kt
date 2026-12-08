package com.luminatv.app.player.engine

import com.luminatv.app.core.model.AspectRatioMode
import com.luminatv.app.core.model.BufferProfile
import com.luminatv.app.core.model.ChannelPlaybackTarget
import com.luminatv.app.core.model.PlayerUiState
import com.luminatv.app.core.model.SleepTimerOption
import com.luminatv.app.core.model.StreamStats
import kotlinx.coroutines.flow.StateFlow

/**
 * Shared contract between feature UI/navigation layers (M4) and the Media3 player engine (M5).
 */
interface PlayerController {
    val uiState: StateFlow<PlayerUiState>
    val streamStats: StateFlow<StreamStats>

    fun play(channel: ChannelPlaybackTarget, queue: List<ChannelPlaybackTarget> = emptyList())
    fun togglePlayPause()
    fun zapNext()
    fun zapPrev()
    fun setBufferProfile(profile: BufferProfile)
    fun setAspectRatio(mode: AspectRatioMode)
    fun setAudioOnly(enabled: Boolean)
    fun setScreenLocked(locked: Boolean)
    fun selectVideoTrack(trackId: String?)
    fun selectAudioTrack(trackId: String?)
    fun selectSubtitleTrack(trackId: String?)
    fun scheduleSleepTimer(option: SleepTimerOption)
    fun seekTo(positionMs: Long)
    fun seekBy(deltaMs: Long)
    fun setPlaybackSpeed(speed: Float)
    fun jumpToLive()
    fun minimizeToMiniPlayer()
    fun expandFullscreen()
    fun stop()
}
