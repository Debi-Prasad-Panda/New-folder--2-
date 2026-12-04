package com.luminatv.app.player.engine

import androidx.media3.exoplayer.DefaultLoadControl
import com.luminatv.app.core.model.BufferProfile
import com.luminatv.app.core.model.DataSaverCap
import com.luminatv.app.core.model.SleepTimerOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Media3PlayerControllerTest {

    @Test
    fun `reconnect policy uses exponential backoff 1s 2s 4s and rotates backup urls`() {
        val primary = "https://cdn.example.in/primary.m3u8"
        val backups = listOf(
            "https://cdn.example.in/backup1.m3u8",
            "https://cdn.example.in/backup2.m3u8"
        )

        val step1 = PlayerReconnectPolicy.nextAction(
            primaryUrl = primary,
            backupUrls = backups,
            currentAttempt = 0,
            currentCandidateIndex = 0
        ) as PlayerReconnectPolicy.ReconnectAction.Retry
        assertEquals(1, step1.attempt)
        assertEquals(1_000L, step1.delayMs)
        assertEquals("https://cdn.example.in/backup1.m3u8", step1.url)
        assertTrue(step1.isBackupUrl)

        val step2 = PlayerReconnectPolicy.nextAction(
            primaryUrl = primary,
            backupUrls = backups,
            currentAttempt = step1.attempt,
            currentCandidateIndex = step1.candidateIndex
        ) as PlayerReconnectPolicy.ReconnectAction.Retry
        assertEquals(2, step2.attempt)
        assertEquals(2_000L, step2.delayMs)
        assertEquals("https://cdn.example.in/backup2.m3u8", step2.url)
        assertTrue(step2.isBackupUrl)

        val step3 = PlayerReconnectPolicy.nextAction(
            primaryUrl = primary,
            backupUrls = backups,
            currentAttempt = step2.attempt,
            currentCandidateIndex = step2.candidateIndex
        ) as PlayerReconnectPolicy.ReconnectAction.Retry
        assertEquals(3, step3.attempt)
        assertEquals(4_000L, step3.delayMs)
        assertEquals(primary, step3.url)

        val step4 = PlayerReconnectPolicy.nextAction(
            primaryUrl = primary,
            backupUrls = backups,
            currentAttempt = step3.attempt,
            currentCandidateIndex = step3.candidateIndex
        )
        assertTrue(step4 is PlayerReconnectPolicy.ReconnectAction.Exhausted)
    }

    @Test
    fun `reconnect policy deduplicates blank and repeated backup urls`() {
        val candidates = PlayerReconnectPolicy.candidateUrls(
            primaryUrl = "https://cdn.example.in/live.m3u8",
            backupUrls = listOf("", "https://cdn.example.in/live.m3u8", "https://cdn.example.in/b2.m3u8")
        )
        assertEquals(
            listOf("https://cdn.example.in/live.m3u8", "https://cdn.example.in/b2.m3u8"),
            candidates
        )
    }

    @Test
    fun `load control builds valid DefaultLoadControl for every BufferProfile`() {
        BufferProfile.entries.forEach { profile ->
            val loadControl = Media3PlayerController.buildLoadControl(profile)
            assertEquals(DefaultLoadControl::class.java, loadControl::class.java)
        }
    }

    @Test
    fun `data saver bounds apply only on metered connections`() {
        assertEquals(
            Int.MAX_VALUE to Int.MAX_VALUE,
            Media3PlayerController.resolveDataSaverBounds(DataSaverCap.CAP_480P, isMetered = false)
        )
        assertEquals(
            Int.MAX_VALUE to Int.MAX_VALUE,
            Media3PlayerController.resolveDataSaverBounds(DataSaverCap.OFF, isMetered = true)
        )
        assertEquals(
            480 to 1_500_000,
            Media3PlayerController.resolveDataSaverBounds(DataSaverCap.CAP_480P, isMetered = true)
        )
        assertEquals(
            720 to 3_000_000,
            Media3PlayerController.resolveDataSaverBounds(DataSaverCap.CAP_720P, isMetered = true)
        )
    }

    @Test
    fun `sleep timer computes fixed durations and end-of-program remaining time`() {
        assertNull(
            Media3PlayerController.computeSleepTimerRemainingMs(
                option = SleepTimerOption.OFF,
                currentProgramEndEpochMs = 5_000_000L,
                nowEpochMs = 1_000_000L
            )
        )
        assertEquals(
            15 * 60_000L,
            Media3PlayerController.computeSleepTimerRemainingMs(
                option = SleepTimerOption.MINUTES_15,
                currentProgramEndEpochMs = null
            )
        )
        assertEquals(
            120_000L,
            Media3PlayerController.computeSleepTimerRemainingMs(
                option = SleepTimerOption.END_OF_PROGRAM,
                currentProgramEndEpochMs = 1_120_000L,
                nowEpochMs = 1_000_000L
            )
        )
        assertNull(
            Media3PlayerController.computeSleepTimerRemainingMs(
                option = SleepTimerOption.END_OF_PROGRAM,
                currentProgramEndEpochMs = 900_000L,
                nowEpochMs = 1_000_000L
            )
        )
    }
}
