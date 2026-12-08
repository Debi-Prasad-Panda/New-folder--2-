package com.luminatv.app.player.engine

import com.luminatv.app.core.model.AspectRatioMode
import com.luminatv.app.core.model.BufferProfile
import com.luminatv.app.core.model.ChannelPlaybackTarget
import com.luminatv.app.core.model.PlayerUiState
import com.luminatv.app.core.model.SleepTimerOption
import com.luminatv.app.core.model.StreamStats
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * M4 state-holder binding for [PlayerController].
 *
 * Manages playback UI state, active queue zapping, mini-player/fullscreen visibility, and
 * player preferences honestly without fabricating video decoding, FPS, or codec telemetry.
 * Milestone M5 replaces this Hilt binding with the Media3 ExoPlayer engine.
 */
@Singleton
class M4FallbackPlayerController @Inject constructor() : PlayerController {

    private val _uiState = MutableStateFlow(PlayerUiState())
    override val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val _streamStats = MutableStateFlow(StreamStats())
    override val streamStats: StateFlow<StreamStats> = _streamStats.asStateFlow()

    override fun play(channel: ChannelPlaybackTarget, queue: List<ChannelPlaybackTarget>) {
        val resolvedQueue = when {
            queue.isEmpty() -> listOf(channel)
            queue.any { it.stableKey == channel.stableKey } -> queue
            else -> listOf(channel) + queue
        }
        _uiState.update { current ->
            current.copy(
                currentChannel = channel,
                queue = resolvedQueue,
                isPlaying = true,
                isBuffering = false,
                isFullscreen = false,
                isMiniPlayerVisible = true,
                reconnectAttempt = 0,
                errorMessage = null
            )
        }
        _streamStats.value = StreamStats(activeUrl = channel.streamUrl)
    }

    override fun togglePlayPause() {
        _uiState.update { current ->
            if (current.currentChannel == null) current
            else current.copy(isPlaying = !current.isPlaying)
        }
    }

    override fun zapNext() {
        zapByDelta(1)
    }

    override fun zapPrev() {
        zapByDelta(-1)
    }

    private fun zapByDelta(delta: Int) {
        _uiState.update { current ->
            val active = current.currentChannel ?: return@update current
            val queue = current.queue
            if (queue.isEmpty()) return@update current
            val currentIndex = queue.indexOfFirst { it.stableKey == active.stableKey }
            val nextIndex = if (currentIndex < 0) {
                0
            } else {
                ((currentIndex + delta) % queue.size + queue.size) % queue.size
            }
            val nextChannel = queue[nextIndex]
            _streamStats.value = StreamStats(activeUrl = nextChannel.streamUrl)
            current.copy(
                currentChannel = nextChannel,
                isPlaying = true,
                isBuffering = false,
                reconnectAttempt = 0,
                errorMessage = null
            )
        }
    }

    override fun setBufferProfile(profile: BufferProfile) {
        _uiState.update { it.copy(bufferProfile = profile) }
    }

    override fun setAspectRatio(mode: AspectRatioMode) {
        _uiState.update { it.copy(aspectRatioMode = mode) }
    }

    override fun setAudioOnly(enabled: Boolean) {
        _uiState.update { it.copy(isAudioOnly = enabled) }
    }

    override fun setScreenLocked(locked: Boolean) {
        _uiState.update { it.copy(isScreenLocked = locked) }
    }

    override fun selectVideoTrack(trackId: String?) {
        _uiState.update { current ->
            current.copy(
                videoTracks = current.videoTracks.map { it.copy(isSelected = it.id == trackId) }
            )
        }
    }

    override fun selectAudioTrack(trackId: String?) {
        _uiState.update { current ->
            current.copy(
                audioTracks = current.audioTracks.map { it.copy(isSelected = it.id == trackId) }
            )
        }
    }

    override fun selectSubtitleTrack(trackId: String?) {
        _uiState.update { current ->
            current.copy(
                subtitleTracks = current.subtitleTracks.map { it.copy(isSelected = it.id == trackId) }
            )
        }
    }

    override fun scheduleSleepTimer(option: SleepTimerOption) {
        val remainingMs = option.durationMinutes?.let { it * 60_000L }
        _uiState.update { current ->
            current.copy(
                sleepTimerOption = option,
                sleepTimerRemainingMs = remainingMs
            )
        }
    }

    override fun seekTo(positionMs: Long) {
        _uiState.update { current ->
            val clamped = positionMs.coerceIn(0L, current.durationMs.coerceAtLeast(positionMs))
            current.copy(currentPositionMs = clamped)
        }
    }

    override fun seekBy(deltaMs: Long) {
        _uiState.update { current ->
            val target = (current.currentPositionMs + deltaMs).coerceAtLeast(0L)
            current.copy(currentPositionMs = target)
        }
    }

    override fun setPlaybackSpeed(speed: Float) {
        _uiState.update { it.copy(playbackSpeed = speed.coerceIn(0.5f, 2.0f)) }
    }

    override fun jumpToLive() {
        _uiState.update { it.copy(isLiveStream = true) }
    }

    override fun minimizeToMiniPlayer() {
        _uiState.update { current ->
            if (current.currentChannel == null) current
            else current.copy(isFullscreen = false, isMiniPlayerVisible = true)
        }
    }

    override fun expandFullscreen() {
        _uiState.update { current ->
            if (current.currentChannel == null) current
            else current.copy(isFullscreen = true, isMiniPlayerVisible = false)
        }
    }

    override fun stop() {
        _uiState.update { current ->
            PlayerUiState(
                bufferProfile = current.bufferProfile,
                aspectRatioMode = current.aspectRatioMode
            )
        }
        _streamStats.value = StreamStats()
    }
}
