package com.luminatv.app.player.engine

import com.luminatv.app.core.model.AspectRatioMode
import com.luminatv.app.core.model.BufferProfile
import com.luminatv.app.core.model.ChannelPlaybackTarget
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.MediaTrackOption
import com.luminatv.app.core.model.QualityTier
import com.luminatv.app.core.model.SleepTimerOption
import com.luminatv.app.core.model.StreamStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class M4FallbackPlayerControllerTest {

    private val ch1 = ChannelPlaybackTarget(
        stableKey = "k1",
        name = "Star Sports 1",
        channelNumber = 101,
        streamUrl = "https://cdn.example.in/ss1.m3u8",
        primaryLanguage = LanguageCode.HINDI,
        qualityTier = QualityTier.UHD_4K
    )

    private val ch2 = ChannelPlaybackTarget(
        stableKey = "k2",
        name = "Aaj Tak",
        channelNumber = 201,
        streamUrl = "https://cdn.example.in/aajtak.m3u8",
        primaryLanguage = LanguageCode.HINDI,
        qualityTier = QualityTier.FHD_1080P
    )

    private val ch3 = ChannelPlaybackTarget(
        stableKey = "k3",
        name = "Sun TV",
        channelNumber = 301,
        streamUrl = "https://cdn.example.in/suntv.m3u8",
        primaryLanguage = LanguageCode.TAMIL,
        qualityTier = QualityTier.HD_720P
    )

    @Test
    fun play_populatesStateAndHonestStreamStatsWithoutFakeTelemetry() {
        val controller = M4FallbackPlayerController()
        controller.play(ch1, listOf(ch1, ch2, ch3))

        val state = controller.uiState.value
        assertEquals(ch1, state.currentChannel)
        assertEquals(listOf(ch1, ch2, ch3), state.queue)
        assertTrue(state.isPlaying)
        assertTrue(state.isMiniPlayerVisible)
        assertFalse(state.isFullscreen)

        val stats = controller.streamStats.value
        assertEquals(ch1.streamUrl, stats.activeUrl)
        assertEquals(0, stats.resolutionWidth)
        assertEquals(0, stats.resolutionHeight)
        assertEquals(0f, stats.frameRate)
        assertNull(stats.videoCodec)
        assertNull(stats.audioCodec)
        assertEquals(0L, stats.videoBitrateBps)
    }

    @Test
    fun play_whenChannelMissingFromQueuePrependsChannel() {
        val controller = M4FallbackPlayerController()
        controller.play(ch1, listOf(ch2, ch3))

        assertEquals(listOf(ch1, ch2, ch3), controller.uiState.value.queue)
    }

    @Test
    fun zapNextAndPrev_wrapAroundQueueCleanly() {
        val controller = M4FallbackPlayerController()
        controller.play(ch1, listOf(ch1, ch2, ch3))

        controller.zapPrev()
        assertEquals(ch3, controller.uiState.value.currentChannel)
        assertEquals(ch3.streamUrl, controller.streamStats.value.activeUrl)

        controller.zapNext()
        assertEquals(ch1, controller.uiState.value.currentChannel)

        controller.zapNext()
        assertEquals(ch2, controller.uiState.value.currentChannel)
    }

    @Test
    fun togglePlayPause_expandMinimize_andStop_updateStateCorrectly() {
        val controller = M4FallbackPlayerController()

        // No-op when nothing playing
        controller.togglePlayPause()
        assertFalse(controller.uiState.value.isPlaying)

        controller.play(ch1, listOf(ch1, ch2))
        controller.togglePlayPause()
        assertFalse(controller.uiState.value.isPlaying)
        controller.togglePlayPause()
        assertTrue(controller.uiState.value.isPlaying)

        controller.expandFullscreen()
        assertTrue(controller.uiState.value.isFullscreen)
        assertFalse(controller.uiState.value.isMiniPlayerVisible)

        controller.minimizeToMiniPlayer()
        assertFalse(controller.uiState.value.isFullscreen)
        assertTrue(controller.uiState.value.isMiniPlayerVisible)

        controller.stop()
        val stopped = controller.uiState.value
        assertNull(stopped.currentChannel)
        assertTrue(stopped.queue.isEmpty())
        assertFalse(stopped.isPlaying)
        assertFalse(stopped.isMiniPlayerVisible)
        assertFalse(stopped.isFullscreen)
        assertEquals(StreamStats(), controller.streamStats.value)
    }

    @Test
    fun playerControls_updateBufferAspectAudioLockSleepAndTracks() {
        val controller = M4FallbackPlayerController()
        controller.setBufferProfile(BufferProfile.FAST_ZAP)
        controller.setAspectRatio(AspectRatioMode.FILL)
        controller.setAudioOnly(true)
        controller.setScreenLocked(true)
        controller.scheduleSleepTimer(SleepTimerOption.MINUTES_30)
        // Safe no-op on empty track lists
        controller.selectVideoTrack("v1")
        controller.selectAudioTrack("a1")
        controller.selectSubtitleTrack("s1")

        val state = controller.uiState.value
        assertEquals(BufferProfile.FAST_ZAP, state.bufferProfile)
        assertEquals(AspectRatioMode.FILL, state.aspectRatioMode)
        assertTrue(state.isAudioOnly)
        assertTrue(state.isScreenLocked)
        assertEquals(SleepTimerOption.MINUTES_30, state.sleepTimerOption)
        assertEquals(30 * 60_000L, state.sleepTimerRemainingMs)
    }
}
