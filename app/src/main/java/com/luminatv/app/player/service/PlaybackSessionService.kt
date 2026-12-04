package com.luminatv.app.player.service

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.luminatv.app.player.engine.Media3PlayerController
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Background [MediaSessionService] exposing the active [MediaSession] for Audio-Only
 * background playback, lock-screen controls, and system media notification with Play/Pause
 * and Next/Previous channel zapping.
 */
@AndroidEntryPoint
class PlaybackSessionService : MediaSessionService() {

    @Inject
    lateinit var playerController: Media3PlayerController

    private var mediaSession: MediaSession? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val exoPlayer = playerController.getOrCreateExoPlayer()
        val sessionPlayer = object : ForwardingPlayer(exoPlayer) {
            override fun getAvailableCommands(): Player.Commands {
                return super.getAvailableCommands().buildUpon()
                    .add(COMMAND_SEEK_TO_NEXT)
                    .add(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(COMMAND_SEEK_TO_PREVIOUS)
                    .add(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .build()
            }

            override fun isCommandAvailable(command: Int): Boolean {
                return when (command) {
                    COMMAND_SEEK_TO_NEXT,
                    COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    COMMAND_SEEK_TO_PREVIOUS,
                    COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> {
                        playerController.uiState.value.queue.size > 1
                    }
                    else -> super.isCommandAvailable(command)
                }
            }

            override fun seekToNext() {
                playerController.zapNext()
            }

            override fun seekToNextMediaItem() {
                playerController.zapNext()
            }

            override fun seekToPrevious() {
                playerController.zapPrev()
            }

            override fun seekToPreviousMediaItem() {
                playerController.zapPrev()
            }
        }

        val builder = MediaSession.Builder(this, sessionPlayer)
        packageManager.getLaunchIntentForPackage(packageName)?.let { launchIntent ->
            val pendingIntent = PendingIntent.getActivity(
                this,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.setSessionActivity(pendingIntent)
        }

        mediaSession = builder.build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val state = playerController.uiState.value
        if (!state.isAudioOnly || !state.isPlaying) {
            playerController.stop()
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        mediaSession?.run {
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
