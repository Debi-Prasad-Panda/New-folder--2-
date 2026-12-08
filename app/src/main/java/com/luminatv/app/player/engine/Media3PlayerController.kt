package com.luminatv.app.player.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.ui.PlayerView
import com.luminatv.app.core.model.AspectRatioMode
import com.luminatv.app.core.model.BufferProfile
import com.luminatv.app.core.model.ChannelPlaybackTarget
import com.luminatv.app.core.model.DataSaverCap
import com.luminatv.app.core.model.MediaTrackOption
import com.luminatv.app.core.model.PlayerUiState
import com.luminatv.app.core.model.SleepTimerOption
import com.luminatv.app.core.model.StreamStats
import com.luminatv.app.data.preferences.UserPreferences
import com.luminatv.app.data.preferences.UserPreferencesRepository
import com.luminatv.app.data.repository.ChannelRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Production Media3 [ExoPlayer]-backed implementation of [PlayerController].
 *
 * Manages adaptive live stream playback, per-channel HTTP headers, buffer profiles,
 * metered Data Saver track caps, exponential-backoff reconnects with backup URL fallback,
 * track selection, sleep timers, Audio-Only mode, and live [StreamStats] telemetry.
 */
@OptIn(UnstableApi::class)
@Singleton
class Media3PlayerController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val channelRepository: ChannelRepository
) : PlayerController {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(PlayerUiState())
    override val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val _streamStats = MutableStateFlow(StreamStats())
    override val streamStats: StateFlow<StreamStats> = _streamStats.asStateFlow()

    @Volatile
    private var latestPrefs: UserPreferences = UserPreferences()

    @Volatile
    private var activeStreamUrl: String = ""

    private var exoPlayer: ExoPlayer? = null
    private var trackSelector: DefaultTrackSelector? = null
    private var bandwidthMeter: DefaultBandwidthMeter? = null
    private var attachedPlayerView: PlayerView? = null

    private var reconnectJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var telemetryJob: Job? = null
    private var currentCandidateIndex: Int = 0

    private var activeWatchChannelKey: String? = null
    private var activeWatchStartEpochMs: Long = 0L

    private val connectivityManager: ConnectivityManager? by lazy {
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    }

    private val dynamicDataSourceFactory = DataSource.Factory {
        val prefs = latestPrefs
        val channelHeaders = _uiState.value.currentChannel?.httpHeaders.orEmpty()
        val mergedHeaders = buildMap {
            putAll(prefs.customHeaders)
            putAll(channelHeaders)
        }
        val userAgent = prefs.customUserAgent?.takeIf { it.isNotBlank() }
            ?: channelHeaders.entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value
            ?: DEFAULT_STREAM_USER_AGENT

        OkHttpDataSource.Factory(okHttpClient).apply {
            setUserAgent(userAgent)
            val filteredHeaders = mergedHeaders.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
            if (filteredHeaders.isNotEmpty()) {
                setDefaultRequestProperties(filteredHeaders)
            }
        }.createDataSource()
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    _uiState.update { it.copy(isBuffering = true) }
                }

                Player.STATE_READY -> {
                    _uiState.update {
                        it.copy(
                            isBuffering = false,
                            reconnectAttempt = 0,
                            errorMessage = null
                        )
                    }
                    refreshStreamStats()
                    recordInitialWatchIfNeeded()
                }

                Player.STATE_ENDED -> {
                    _uiState.update { it.copy(isPlaying = false, isBuffering = false) }
                }

                Player.STATE_IDLE -> {
                    _uiState.update { it.copy(isBuffering = false) }
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _uiState.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                recordInitialWatchIfNeeded()
                startTelemetryLoop()
            } else {
                telemetryJob?.cancel()
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            extractTracks(tracks)
            refreshStreamStats()
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                _streamStats.update {
                    it.copy(
                        resolutionWidth = videoSize.width,
                        resolutionHeight = videoSize.height
                    )
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            handlePlaybackError(error)
        }
    }

    init {
        observePreferences()
        registerNetworkCallback()
    }

    private fun observePreferences() {
        scope.launch {
            userPreferencesRepository.preferences.collectLatest { prefs ->
                val previousPrefs = latestPrefs
                latestPrefs = prefs

                if (exoPlayer == null && _uiState.value.bufferProfile != prefs.bufferProfile) {
                    _uiState.update { it.copy(bufferProfile = prefs.bufferProfile) }
                }

                if (previousPrefs.dataSaverCap != prefs.dataSaverCap) {
                    applyTrackSelectionConstraints()
                }

                if (previousPrefs.audioSoftwareFallback != prefs.audioSoftwareFallback && exoPlayer != null) {
                    rebuildPlayerPreservingPlayback()
                }
            }
        }
    }

    private fun registerNetworkCallback() {
        val cm = connectivityManager ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: android.net.NetworkCapabilities
                ) {
                    scope.launch {
                        applyTrackSelectionConstraints()
                        _streamStats.update { it.copy(isCellularConnection = isMeteredConnection()) }
                    }
                }

                override fun onLost(network: Network) {
                    scope.launch {
                        applyTrackSelectionConstraints()
                        _streamStats.update { it.copy(isCellularConnection = isMeteredConnection()) }
                    }
                }
            })
        }
    }

    fun getExoPlayer(): ExoPlayer? = exoPlayer

    fun getOrCreateExoPlayer(): ExoPlayer {
        exoPlayer?.let { return it }
        return buildExoPlayer(_uiState.value.bufferProfile)
    }

    fun attachPlayerView(playerView: PlayerView) {
        runOnMain {
            attachedPlayerView = playerView
            val player = getOrCreateExoPlayer()
            playerView.player = if (_uiState.value.isAudioOnly) null else player
        }
    }

    fun detachPlayerView(playerView: PlayerView) {
        runOnMain {
            if (attachedPlayerView === playerView) {
                playerView.player = null
                attachedPlayerView = null
            }
        }
    }

    fun setInPipMode(inPip: Boolean) {
        _uiState.update { it.copy(isInPipMode = inPip) }
    }

    override fun play(channel: ChannelPlaybackTarget, queue: List<ChannelPlaybackTarget>) {
        val resolvedQueue = when {
            queue.isEmpty() -> listOf(channel)
            queue.any { it.stableKey == channel.stableKey } -> queue
            else -> listOf(channel) + queue
        }
        runOnMain {
            flushWatchDuration()
            reconnectJob?.cancel()
            currentCandidateIndex = 0
            activeStreamUrl = channel.streamUrl

            _uiState.update { current ->
                current.copy(
                    currentChannel = channel,
                    queue = resolvedQueue,
                    isPlaying = true,
                    isBuffering = true,
                    isMiniPlayerVisible = if (current.isFullscreen) false else true,
                    reconnectAttempt = 0,
                    errorMessage = null,
                    videoTracks = emptyList(),
                    audioTracks = emptyList(),
                    subtitleTracks = emptyList()
                )
            }
            _streamStats.value = StreamStats(
                activeUrl = channel.streamUrl,
                isCellularConnection = isMeteredConnection()
            )

            prepareAndPlayUrl(channel, channel.streamUrl)
        }
    }

    override fun togglePlayPause() {
        runOnMain {
            val player = exoPlayer ?: return@runOnMain
            val channel = _uiState.value.currentChannel ?: return@runOnMain
            if (player.isPlaying) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
                    prepareAndPlayUrl(channel, activeStreamUrl.ifBlank { channel.streamUrl })
                } else {
                    player.play()
                }
            }
        }
    }

    override fun zapNext() {
        zapByDelta(1)
    }

    override fun zapPrev() {
        zapByDelta(-1)
    }

    private fun zapByDelta(delta: Int) {
        val current = _uiState.value
        val active = current.currentChannel ?: return
        val queue = current.queue
        if (queue.isEmpty()) return
        val currentIndex = queue.indexOfFirst { it.stableKey == active.stableKey }
        val nextIndex = if (currentIndex < 0) {
            0
        } else {
            ((currentIndex + delta) % queue.size + queue.size) % queue.size
        }
        play(queue[nextIndex], queue)
    }

    override fun setBufferProfile(profile: BufferProfile) {
        runOnMain {
            val changed = _uiState.value.bufferProfile != profile
            _uiState.update { it.copy(bufferProfile = profile) }
            scope.launch { userPreferencesRepository.setBufferProfile(profile) }
            if (changed && exoPlayer != null) {
                rebuildPlayerPreservingPlayback()
            }
        }
    }

    override fun setAspectRatio(mode: AspectRatioMode) {
        _uiState.update { it.copy(aspectRatioMode = mode) }
    }

    override fun setAudioOnly(enabled: Boolean) {
        runOnMain {
            _uiState.update { it.copy(isAudioOnly = enabled) }
            val player = exoPlayer
            val selector = trackSelector
            if (selector != null) {
                selector.parameters = selector.buildUponParameters()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, enabled)
                    .build()
            }
            if (enabled) {
                attachedPlayerView?.player = null
                player?.clearVideoSurface()
            } else {
                attachedPlayerView?.player = player
            }
        }
    }

    override fun setScreenLocked(locked: Boolean) {
        _uiState.update { it.copy(isScreenLocked = locked) }
    }

    override fun selectVideoTrack(trackId: String?) {
        runOnMain {
            applyTrackOverride(trackType = C.TRACK_TYPE_VIDEO, trackId = trackId, disableWhenNull = false)
            _uiState.update { current ->
                current.copy(
                    videoTracks = current.videoTracks.map { it.copy(isSelected = it.id == trackId) }
                )
            }
        }
    }

    override fun selectAudioTrack(trackId: String?) {
        runOnMain {
            applyTrackOverride(trackType = C.TRACK_TYPE_AUDIO, trackId = trackId, disableWhenNull = false)
            _uiState.update { current ->
                current.copy(
                    audioTracks = current.audioTracks.map { it.copy(isSelected = it.id == trackId) }
                )
            }
        }
    }

    override fun selectSubtitleTrack(trackId: String?) {
        runOnMain {
            applyTrackOverride(trackType = C.TRACK_TYPE_TEXT, trackId = trackId, disableWhenNull = true)
            _uiState.update { current ->
                current.copy(
                    subtitleTracks = current.subtitleTracks.map { it.copy(isSelected = it.id == trackId) }
                )
            }
        }
    }

    override fun scheduleSleepTimer(option: SleepTimerOption) {
        sleepTimerJob?.cancel()
        val initialRemainingMs = computeSleepTimerRemainingMs(
            option = option,
            currentProgramEndEpochMs = _uiState.value.currentChannel?.currentProgramEndEpochMs
        )
        if (option == SleepTimerOption.OFF || initialRemainingMs == null || initialRemainingMs <= 0L) {
            _uiState.update {
                it.copy(
                    sleepTimerOption = SleepTimerOption.OFF,
                    sleepTimerRemainingMs = null
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                sleepTimerOption = option,
                sleepTimerRemainingMs = initialRemainingMs
            )
        }

        sleepTimerJob = scope.launch {
            var remaining: Long = initialRemainingMs
            while (isActive && remaining > 0L) {
                delay(1_000L)
                remaining = (remaining - 1_000L).coerceAtLeast(0L)
                _uiState.update { it.copy(sleepTimerRemainingMs = remaining) }
            }
            if (isActive) {
                stop()
            }
        }
    }

    override fun seekTo(positionMs: Long) {
        runOnMain {
            val player = exoPlayer ?: return@runOnMain
            if (!player.isCurrentMediaItemSeekable) return@runOnMain
            val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
            val clamped = if (duration != null) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L)
            player.seekTo(clamped)
            _uiState.update { it.copy(currentPositionMs = clamped) }
        }
    }

    override fun seekBy(deltaMs: Long) {
        runOnMain {
            val player = exoPlayer ?: return@runOnMain
            if (!player.isCurrentMediaItemSeekable) return@runOnMain
            val target = (player.currentPosition + deltaMs).coerceAtLeast(0L)
            val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
            val clamped = if (duration != null) target.coerceAtMost(duration) else target
            player.seekTo(clamped)
            _uiState.update { it.copy(currentPositionMs = clamped) }
        }
    }

    override fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        runOnMain {
            exoPlayer?.setPlaybackSpeed(clamped)
            _uiState.update { it.copy(playbackSpeed = clamped) }
        }
    }

    override fun jumpToLive() {
        runOnMain {
            val player = exoPlayer ?: return@runOnMain
            player.seekToDefaultPosition()
            if (!player.isPlaying) {
                player.play()
            }
        }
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
        runOnMain {
            flushWatchDuration()
            reconnectJob?.cancel()
            sleepTimerJob?.cancel()
            telemetryJob?.cancel()
            activeStreamUrl = ""
            currentCandidateIndex = 0

            exoPlayer?.let { player ->
                player.removeListener(playerListener)
                player.stop()
                player.release()
            }
            exoPlayer = null
            trackSelector = null
            bandwidthMeter = null
            attachedPlayerView?.player = null

            _uiState.update { current ->
                PlayerUiState(
                    bufferProfile = current.bufferProfile,
                    aspectRatioMode = current.aspectRatioMode
                )
            }
            _streamStats.value = StreamStats()
        }
    }

    private fun buildExoPlayer(bufferProfile: BufferProfile): ExoPlayer {
        val prefs = latestPrefs
        val renderersFactory = DefaultRenderersFactory(context).apply {
            setExtensionRendererMode(
                if (prefs.audioSoftwareFallback) {
                    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                } else {
                    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                }
            )
            setEnableDecoderFallback(true)
        }

        val selector = DefaultTrackSelector(context).also {
            trackSelector = it
        }
        applyTrackSelectionConstraints(selector)

        val meter = DefaultBandwidthMeter.Builder(context).build().also {
            bandwidthMeter = it
        }

        val loadControl = buildLoadControl(bufferProfile)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val player = ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(selector)
            .setLoadControl(loadControl)
            .setBandwidthMeter(meter)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dynamicDataSourceFactory))
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        player.addListener(playerListener)
        exoPlayer = player

        if (!_uiState.value.isAudioOnly) {
            attachedPlayerView?.player = player
        }
        return player
    }

    private fun rebuildPlayerPreservingPlayback() {
        val currentChannel = _uiState.value.currentChannel
        val wasPlaying = _uiState.value.isPlaying
        val urlToResume = activeStreamUrl.ifBlank { currentChannel?.streamUrl.orEmpty() }

        exoPlayer?.let { oldPlayer ->
            oldPlayer.removeListener(playerListener)
            oldPlayer.stop()
            oldPlayer.release()
        }
        exoPlayer = null
        trackSelector = null
        bandwidthMeter = null

        if (currentChannel != null && urlToResume.isNotBlank()) {
            val newPlayer = buildExoPlayer(_uiState.value.bufferProfile)
            newPlayer.setMediaItem(buildMediaItem(currentChannel, urlToResume))
            newPlayer.playWhenReady = wasPlaying
            newPlayer.prepare()
        }
    }

    private fun prepareAndPlayUrl(channel: ChannelPlaybackTarget, url: String) {
        activeStreamUrl = url
        val player = getOrCreateExoPlayer()
        player.setMediaItem(buildMediaItem(channel, url))
        player.playWhenReady = true
        player.prepare()
        _streamStats.update {
            it.copy(
                activeUrl = url,
                isCellularConnection = isMeteredConnection()
            )
        }
    }

    private fun buildMediaItem(channel: ChannelPlaybackTarget, url: String): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(channel.name)
            .setSubtitle(channel.currentProgramTitle)
            .build()
        return MediaItem.Builder()
            .setMediaId(channel.stableKey)
            .setUri(url)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun handlePlaybackError(error: PlaybackException) {
        val state = _uiState.value
        val channel = state.currentChannel ?: return
        reconnectJob?.cancel()

        val action = PlayerReconnectPolicy.nextAction(
            primaryUrl = channel.streamUrl,
            backupUrls = channel.backupUrls,
            currentAttempt = state.reconnectAttempt,
            currentCandidateIndex = currentCandidateIndex,
            maxAttempts = state.maxReconnectAttempts
        )

        when (action) {
            is PlayerReconnectPolicy.ReconnectAction.Retry -> {
                currentCandidateIndex = action.candidateIndex
                val sourceHint = if (action.isBackupUrl) " (backup stream)" else ""
                _uiState.update {
                    it.copy(
                        reconnectAttempt = action.attempt,
                        isBuffering = true,
                        errorMessage = "Reconnecting ${action.attempt}/${it.maxReconnectAttempts}$sourceHint..."
                    )
                }
                reconnectJob = scope.launch {
                    delay(action.delayMs)
                    if (isActive && _uiState.value.currentChannel?.stableKey == channel.stableKey) {
                        prepareAndPlayUrl(channel, action.url)
                    }
                }
            }

            is PlayerReconnectPolicy.ReconnectAction.Exhausted -> {
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        errorMessage = error.localizedMessage ?: "Unable to play stream"
                    )
                }
            }
        }
    }

    private fun applyTrackSelectionConstraints(selector: DefaultTrackSelector? = trackSelector) {
        val activeSelector = selector ?: return
        val isMetered = isMeteredConnection()
        val cap = latestPrefs.dataSaverCap
        val (maxHeight, maxBitrate) = resolveDataSaverBounds(cap = cap, isMetered = isMetered)

        val builder = activeSelector.buildUponParameters()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, _uiState.value.isAudioOnly)

        if (maxHeight == Int.MAX_VALUE && maxBitrate == Int.MAX_VALUE) {
            builder.clearVideoSizeConstraints()
            builder.setMaxVideoBitrate(Int.MAX_VALUE)
        } else {
            builder.setMaxVideoSize(Int.MAX_VALUE, maxHeight)
            builder.setMaxVideoBitrate(maxBitrate)
        }

        activeSelector.parameters = builder.build()
    }

    private fun applyTrackOverride(
        trackType: @C.TrackType Int,
        trackId: String?,
        disableWhenNull: Boolean
    ) {
        val player = exoPlayer ?: return
        val selector = trackSelector ?: return
        val builder = selector.buildUponParameters()

        if (trackId == null) {
            builder.clearOverridesOfType(trackType)
            builder.setTrackTypeDisabled(trackType, disableWhenNull)
            selector.parameters = builder.build()
            return
        }

        val parts = trackId.split(":")
        val groupIndex = parts.getOrNull(0)?.toIntOrNull() ?: return
        val trackIndex = parts.getOrNull(1)?.toIntOrNull() ?: return
        val group = player.currentTracks.groups.getOrNull(groupIndex) ?: return
        if (group.type != trackType || trackIndex !in 0 until group.length) return

        builder.setTrackTypeDisabled(trackType, false)
        builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
        selector.parameters = builder.build()
    }

    private fun extractTracks(tracks: Tracks) {
        val videoList = mutableListOf<MediaTrackOption>()
        val audioList = mutableListOf<MediaTrackOption>()
        val subtitleList = mutableListOf<MediaTrackOption>()

        tracks.groups.forEachIndexed { groupIndex, group ->
            for (trackIndex in 0 until group.length) {
                if (!group.isTrackSupported(trackIndex)) continue
                val format = group.getTrackFormat(trackIndex)
                val id = "$groupIndex:$trackIndex"
                val isSelected = group.isTrackSelected(trackIndex)

                when (group.type) {
                    C.TRACK_TYPE_VIDEO -> {
                        videoList += MediaTrackOption(
                            id = id,
                            label = buildVideoTrackLabel(format),
                            language = format.language,
                            bitrateBps = format.bitrate.coerceAtLeast(0),
                            width = format.width.coerceAtLeast(0),
                            height = format.height.coerceAtLeast(0),
                            isSelected = isSelected
                        )
                    }

                    C.TRACK_TYPE_AUDIO -> {
                        audioList += MediaTrackOption(
                            id = id,
                            label = buildAudioTrackLabel(format, audioList.size + 1),
                            language = format.language,
                            bitrateBps = format.bitrate.coerceAtLeast(0),
                            isSelected = isSelected
                        )
                    }

                    C.TRACK_TYPE_TEXT -> {
                        subtitleList += MediaTrackOption(
                            id = id,
                            label = buildSubtitleTrackLabel(format, subtitleList.size + 1),
                            language = format.language,
                            isSelected = isSelected
                        )
                    }
                }
            }
        }

        _uiState.update {
            it.copy(
                videoTracks = videoList,
                audioTracks = audioList,
                subtitleTracks = subtitleList
            )
        }
    }

    private fun startTelemetryLoop() {
        telemetryJob?.cancel()
        telemetryJob = scope.launch {
            while (isActive) {
                refreshStreamStats()
                delay(1_000L)
            }
        }
    }

    private fun refreshStreamStats() {
        val player = exoPlayer ?: return
        val videoFormat = player.videoFormat
        val audioFormat = player.audioFormat
        val bufferedMs = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0L)
        val bandwidth = bandwidthMeter?.bitrateEstimate ?: 0L
        val dropped = player.videoDecoderCounters?.droppedBufferCount ?: 0

        _streamStats.update { current ->
            current.copy(
                resolutionWidth = videoFormat?.width?.takeIf { it > 0 } ?: current.resolutionWidth,
                resolutionHeight = videoFormat?.height?.takeIf { it > 0 } ?: current.resolutionHeight,
                frameRate = videoFormat?.frameRate?.takeIf { it > 0f } ?: current.frameRate,
                videoCodec = videoFormat?.codecs ?: videoFormat?.sampleMimeType ?: current.videoCodec,
                audioCodec = audioFormat?.codecs ?: audioFormat?.sampleMimeType ?: current.audioCodec,
                videoBitrateBps = videoFormat?.bitrate?.takeIf { it > 0 }?.toLong() ?: current.videoBitrateBps,
                audioBitrateBps = audioFormat?.bitrate?.takeIf { it > 0 }?.toLong() ?: current.audioBitrateBps,
                bufferedDurationMs = bufferedMs,
                totalBandwidthBps = bandwidth,
                droppedFrameCount = dropped,
                isCellularConnection = isMeteredConnection(),
                activeUrl = activeStreamUrl
            )
        }

        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        val position = player.currentPosition.coerceAtLeast(0L)
        val bufferedPos = player.bufferedPosition.coerceAtLeast(0L)
        _uiState.update { current ->
            current.copy(
                currentPositionMs = position,
                durationMs = duration,
                bufferedPositionMs = bufferedPos,
                isSeekable = player.isCurrentMediaItemSeekable,
                isLiveStream = player.isCurrentMediaItemLive
            )
        }
    }

    private fun recordInitialWatchIfNeeded() {
        val channel = _uiState.value.currentChannel ?: return
        if (activeWatchChannelKey == channel.stableKey) return
        activeWatchChannelKey = channel.stableKey
        activeWatchStartEpochMs = System.currentTimeMillis()
        scope.launch(Dispatchers.IO) {
            channelRepository.recordWatch(
                channelStableKey = channel.stableKey,
                durationDeltaMs = 0L,
                watchedAtEpochMs = activeWatchStartEpochMs
            )
        }
    }

    private fun flushWatchDuration() {
        val key = activeWatchChannelKey ?: return
        val start = activeWatchStartEpochMs
        activeWatchChannelKey = null
        activeWatchStartEpochMs = 0L
        if (start <= 0L) return
        val delta = (System.currentTimeMillis() - start).coerceAtLeast(0L)
        if (delta < 1_000L) return
        scope.launch(Dispatchers.IO) {
            channelRepository.recordWatch(
                channelStableKey = key,
                durationDeltaMs = delta
            )
        }
    }

    private fun isMeteredConnection(): Boolean =
        runCatching { connectivityManager?.isActiveNetworkMetered == true }.getOrDefault(false)

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun buildVideoTrackLabel(format: Format): String {
        val res = if (format.height > 0) "${format.height}p" else "Video"
        val fps = if (format.frameRate > 0f) " ${format.frameRate.toInt()}fps" else ""
        val bitrate = if (format.bitrate > 0) " • ${format.bitrate / 1_000} kbps" else ""
        return "$res$fps$bitrate"
    }

    private fun buildAudioTrackLabel(format: Format, index: Int): String {
        val lang = format.language?.uppercase() ?: format.label ?: "Audio $index"
        val channels = if (format.channelCount > 0) " (${format.channelCount}ch)" else ""
        return "$lang$channels"
    }

    private fun buildSubtitleTrackLabel(format: Format, index: Int): String =
        format.label ?: format.language?.uppercase() ?: "Subtitles $index"

    companion object {
        private const val DEFAULT_STREAM_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

        @OptIn(UnstableApi::class)
        fun buildLoadControl(profile: BufferProfile): DefaultLoadControl =
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    profile.minBufferMs,
                    profile.maxBufferMs,
                    profile.bufferForPlaybackMs,
                    profile.bufferForPlaybackAfterRebufferMs
                )
                .build()

        fun resolveDataSaverBounds(cap: DataSaverCap, isMetered: Boolean): Pair<Int, Int> {
            if (!isMetered || cap == DataSaverCap.OFF) {
                return Int.MAX_VALUE to Int.MAX_VALUE
            }
            return cap.maxHeightPx to cap.maxBitrateBps
        }

        fun computeSleepTimerRemainingMs(
            option: SleepTimerOption,
            currentProgramEndEpochMs: Long?,
            nowEpochMs: Long = System.currentTimeMillis()
        ): Long? = when (option) {
            SleepTimerOption.OFF -> null
            SleepTimerOption.MINUTES_15,
            SleepTimerOption.MINUTES_30,
            SleepTimerOption.MINUTES_60 -> option.durationMinutes?.let { it * 60_000L }
            SleepTimerOption.END_OF_PROGRAM -> {
                val endMs = currentProgramEndEpochMs ?: return null
                val remaining = endMs - nowEpochMs
                if (remaining > 0L) remaining else null
            }
        }
    }
}
