package com.luminatv.app.player.engine

/**
 * Pure, testable reconnection and backup-URL fallback policy for live stream playback.
 *
 * Uses exponential backoff (`1s`, `2s`, `4s`) up to [DEFAULT_MAX_RECONNECT_ATTEMPTS]
 * and rotates through [backupUrls] whenever a stream fails.
 */
object PlayerReconnectPolicy {

    const val DEFAULT_MAX_RECONNECT_ATTEMPTS: Int = 3
    const val BASE_RECONNECT_DELAY_MS: Long = 1_000L

    sealed interface ReconnectAction {
        data class Retry(
            val url: String,
            val attempt: Int,
            val delayMs: Long,
            val isBackupUrl: Boolean,
            val candidateIndex: Int
        ) : ReconnectAction

        data class Exhausted(
            val attemptsMade: Int
        ) : ReconnectAction
    }

    /**
     * Computes exponential backoff delay for 1-based [attempt]:
     * attempt 1 -> 1_000ms, attempt 2 -> 2_000ms, attempt 3 -> 4_000ms.
     */
    fun delayForAttemptMs(
        attempt: Int,
        baseDelayMs: Long = BASE_RECONNECT_DELAY_MS
    ): Long {
        val exponent = (attempt - 1).coerceAtLeast(0).coerceAtMost(10)
        return baseDelayMs * (1L shl exponent)
    }

    /**
     * Builds the ordered list of distinct, non-blank candidate URLs starting with [primaryUrl].
     */
    fun candidateUrls(primaryUrl: String, backupUrls: List<String>): List<String> =
        buildList {
            if (primaryUrl.isNotBlank()) add(primaryUrl)
            backupUrls.forEach { backup ->
                if (backup.isNotBlank() && !contains(backup)) {
                    add(backup)
                }
            }
        }

    /**
     * Determines the next reconnect action after a playback error.
     *
     * @param primaryUrl The channel's primary stream URL.
     * @param backupUrls Ordered backup URLs for the channel.
     * @param currentAttempt Number of reconnect attempts already performed (0 on initial failure).
     * @param currentCandidateIndex Index of the URL that just failed within [candidateUrls].
     * @param maxAttempts Maximum allowed reconnect attempts (default 3).
     */
    fun nextAction(
        primaryUrl: String,
        backupUrls: List<String>,
        currentAttempt: Int,
        currentCandidateIndex: Int = 0,
        maxAttempts: Int = DEFAULT_MAX_RECONNECT_ATTEMPTS
    ): ReconnectAction {
        val nextAttempt = currentAttempt + 1
        if (nextAttempt > maxAttempts) {
            return ReconnectAction.Exhausted(attemptsMade = currentAttempt)
        }

        val candidates = candidateUrls(primaryUrl, backupUrls)
        if (candidates.isEmpty()) {
            return ReconnectAction.Exhausted(attemptsMade = currentAttempt)
        }

        val nextIndex = (currentCandidateIndex + 1) % candidates.size
        val nextUrl = candidates[nextIndex]
        val isBackup = nextIndex != 0

        return ReconnectAction.Retry(
            url = nextUrl,
            attempt = nextAttempt,
            delayMs = delayForAttemptMs(nextAttempt),
            isBackupUrl = isBackup,
            candidateIndex = nextIndex
        )
    }
}
