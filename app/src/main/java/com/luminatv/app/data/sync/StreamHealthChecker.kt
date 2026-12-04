package com.luminatv.app.data.sync

import com.luminatv.app.core.model.StreamHealthStatus
import com.luminatv.app.core.network.NetworkRequestBuilder
import com.luminatv.app.core.network.RedirectAuthMetadata
import com.luminatv.app.core.network.executeCancellable
import com.luminatv.app.data.preferences.UserPreferencesRepository
import com.luminatv.app.data.repository.ChannelHealthTarget
import com.luminatv.app.data.repository.ChannelRepository
import com.luminatv.app.data.repository.StreamHealthUpdate
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

@Singleton
class StreamHealthChecker internal constructor(
    private val okHttpClient: OkHttpClient,
    private val channelRepository: ChannelRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    @Inject
    constructor(
        okHttpClient: OkHttpClient,
        channelRepository: ChannelRepository,
        userPreferencesRepository: UserPreferencesRepository
    ) : this(
        okHttpClient = okHttpClient,
        channelRepository = channelRepository,
        userPreferencesRepository = userPreferencesRepository,
        clock = { System.currentTimeMillis() }
    )

    private val _progress = MutableStateFlow(HealthCheckProgress())
    val progress: StateFlow<HealthCheckProgress> = _progress.asStateFlow()
    private val activeRunId = AtomicLong(0L)

    private val probeClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(PROBE_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    suspend fun checkProfileChannels(
        profileId: String,
        concurrency: Int = DEFAULT_CONCURRENCY
    ): HealthCheckProgress {
        val runId = activeRunId.incrementAndGet()
        val targets = channelRepository.getChannelsForHealthCheck(profileId)
        val prefs = userPreferencesRepository.preferences.first()
        val total = targets.size

        if (activeRunId.get() == runId) {
            _progress.value = HealthCheckProgress(
                isRunning = true,
                checkedCount = 0,
                totalCount = total,
                onlineCount = 0,
                offlineCount = 0,
                lastCompletedEpochMs = _progress.value.lastCompletedEpochMs
            )
        }

        if (targets.isEmpty()) {
            val done = HealthCheckProgress(
                isRunning = false,
                checkedCount = 0,
                totalCount = 0,
                onlineCount = 0,
                offlineCount = 0,
                lastCompletedEpochMs = clock()
            )
            if (activeRunId.get() == runId) {
                _progress.value = done
            }
            return done
        }

        val semaphore = Semaphore(concurrency.coerceIn(1, MAX_CONCURRENCY))
        val bufferMutex = Mutex()
        val pendingUpdates = LinkedHashMap<String, StreamHealthUpdate>(FLUSH_BATCH_SIZE)

        try {
            coroutineScope {
                targets.map { target ->
                    async {
                        semaphore.withPermit {
                            val result = probeTarget(
                                target = target,
                                globalUserAgent = prefs.customUserAgent,
                                globalHeaders = prefs.customHeaders
                            )
                            var batchToFlush: Map<String, StreamHealthUpdate>? = null
                            bufferMutex.withLock {
                                pendingUpdates[target.stableKey] = result
                                if (activeRunId.get() == runId) {
                                    _progress.update { current ->
                                        current.copy(
                                            checkedCount = current.checkedCount + 1,
                                            onlineCount = current.onlineCount +
                                                if (result.status == StreamHealthStatus.VERIFIED_ONLINE) 1 else 0,
                                            offlineCount = current.offlineCount +
                                                if (result.status == StreamHealthStatus.OFFLINE) 1 else 0
                                        )
                                    }
                                }
                                if (pendingUpdates.size >= FLUSH_BATCH_SIZE) {
                                    batchToFlush = LinkedHashMap(pendingUpdates)
                                    pendingUpdates.clear()
                                }
                            }
                            batchToFlush?.let { batch ->
                                channelRepository.updateStreamHealthBatch(profileId, batch, clock())
                            }
                        }
                    }
                }.awaitAll()
            }

            val remaining = bufferMutex.withLock {
                if (pendingUpdates.isEmpty()) null else LinkedHashMap(pendingUpdates).also {
                    pendingUpdates.clear()
                }
            }
            if (remaining != null) {
                channelRepository.updateStreamHealthBatch(profileId, remaining, clock())
            }

            val completed = _progress.value.copy(
                isRunning = false,
                lastCompletedEpochMs = clock()
            )
            if (activeRunId.get() == runId) {
                _progress.value = completed
            }
            return completed
        } finally {
            if (activeRunId.get() == runId) {
                _progress.update { current ->
                    if (current.isRunning) current.copy(isRunning = false) else current
                }
            }
        }
    }

    suspend fun probeUrl(
        streamUrl: String,
        channelHeaders: Map<String, String> = emptyMap(),
        globalUserAgent: String? = null,
        globalHeaders: Map<String, String> = emptyMap()
    ): StreamHealthStatus {
        return probeTarget(
            target = ChannelHealthTarget(
                stableKey = "",
                profileId = "",
                streamUrl = streamUrl,
                httpHeaders = channelHeaders
            ),
            globalUserAgent = globalUserAgent,
            globalHeaders = globalHeaders
        ).status
    }

    private suspend fun probeTarget(
        target: ChannelHealthTarget,
        globalUserAgent: String?,
        globalHeaders: Map<String, String>
    ): StreamHealthUpdate {
        val trimmedUrl = target.streamUrl.trim()
        if (trimmedUrl.isEmpty()) {
            return StreamHealthUpdate(
                status = StreamHealthStatus.OFFLINE,
                errorMessage = "Empty stream URL"
            )
        }

        val scheme = trimmedUrl.substringBefore("://", "").lowercase(Locale.ROOT)
        return when (scheme) {
            "http", "https" -> probeHttpStream(
                streamUrl = trimmedUrl,
                channelHeaders = target.httpHeaders,
                globalUserAgent = globalUserAgent,
                globalHeaders = globalHeaders
            )
            "rtsp", "rtsps", "rtmp", "rtmps" -> probeTcpSocket(trimmedUrl, scheme)
            "udp", "rtp" -> StreamHealthUpdate(status = StreamHealthStatus.UNKNOWN)
            else -> StreamHealthUpdate(
                status = StreamHealthStatus.OFFLINE,
                errorMessage = "Unsupported scheme: $scheme"
            )
        }
    }

    private suspend fun probeHttpStream(
        streamUrl: String,
        channelHeaders: Map<String, String>,
        globalUserAgent: String?,
        globalHeaders: Map<String, String>
    ): StreamHealthUpdate {
        val startMs = clock()
        return try {
            val httpUrl = NetworkRequestBuilder.validateHttpUrl(streamUrl)
            val mergedHeaders = mergeHeaders(
                globalHeaders = globalHeaders,
                globalUserAgent = globalUserAgent,
                channelHeaders = channelHeaders
            )
            val sensitiveHeaderNames = mergedHeaders.keys
                .map { it.lowercase(Locale.ROOT) }
                .toSet() + DEFAULT_SENSITIVE_HEADERS

            val redirectMetadata = RedirectAuthMetadata(
                originScheme = httpUrl.scheme,
                originHost = httpUrl.host,
                originPort = httpUrl.port,
                sensitiveHeaderNames = sensitiveHeaderNames
            )

            val headRequestBuilder = Request.Builder()
                .url(httpUrl)
                .head()
                .tag(RedirectAuthMetadata::class.java, redirectMetadata)
            mergedHeaders.forEach { (key, value) ->
                headRequestBuilder.header(key, value)
            }

            val headCode = probeClient.executeCancellable(headRequestBuilder.build()).use { resp ->
                resp.code
            }

            if (headCode in 200..299) {
                return StreamHealthUpdate(
                    status = StreamHealthStatus.VERIFIED_ONLINE,
                    httpStatusCode = headCode,
                    latencyMs = (clock() - startMs).coerceAtLeast(0L)
                )
            }

            if (headCode == 405 || headCode == 501) {
                val getRequestBuilder = Request.Builder()
                    .url(httpUrl)
                    .get()
                    .header("Range", "bytes=0-1023")
                    .tag(RedirectAuthMetadata::class.java, redirectMetadata)
                mergedHeaders.forEach { (key, value) ->
                    if (!key.equals("Range", ignoreCase = true)) {
                        getRequestBuilder.header(key, value)
                    }
                }

                val getCode = probeClient.executeCancellable(getRequestBuilder.build()).use { resp ->
                    resp.code
                }

                return if (getCode in 200..299) {
                    StreamHealthUpdate(
                        status = StreamHealthStatus.VERIFIED_ONLINE,
                        httpStatusCode = getCode,
                        latencyMs = (clock() - startMs).coerceAtLeast(0L)
                    )
                } else {
                    StreamHealthUpdate(
                        status = StreamHealthStatus.OFFLINE,
                        httpStatusCode = getCode,
                        latencyMs = (clock() - startMs).coerceAtLeast(0L),
                        errorMessage = "HTTP $getCode"
                    )
                }
            }

            StreamHealthUpdate(
                status = StreamHealthStatus.OFFLINE,
                httpStatusCode = headCode,
                latencyMs = (clock() - startMs).coerceAtLeast(0L),
                errorMessage = "HTTP $headCode"
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: IOException) {
            StreamHealthUpdate(
                status = StreamHealthStatus.OFFLINE,
                latencyMs = (clock() - startMs).coerceAtLeast(0L),
                errorMessage = PlaylistSyncCoordinator.redactErrorMessage(e.message ?: "Network error")
            )
        } catch (e: IllegalArgumentException) {
            StreamHealthUpdate(
                status = StreamHealthStatus.OFFLINE,
                latencyMs = (clock() - startMs).coerceAtLeast(0L),
                errorMessage = PlaylistSyncCoordinator.redactErrorMessage(e.message ?: "Invalid URL")
            )
        }
    }

    private suspend fun probeTcpSocket(
        streamUrl: String,
        scheme: String
    ): StreamHealthUpdate {
        val startMs = clock()
        return withContext(Dispatchers.IO) {
            try {
                val uri = URI(streamUrl)
                val host = uri.host?.takeIf { it.isNotBlank() }
                    ?: return@withContext StreamHealthUpdate(
                        status = StreamHealthStatus.OFFLINE,
                        errorMessage = "Missing host"
                    )
                val defaultPort = when (scheme) {
                    "rtsp", "rtsps" -> DEFAULT_RTSP_PORT
                    "rtmp", "rtmps" -> DEFAULT_RTMP_PORT
                    else -> DEFAULT_RTSP_PORT
                }
                val port = if (uri.port > 0) uri.port else defaultPort

                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), SOCKET_TIMEOUT_MS)
                }
                StreamHealthUpdate(
                    status = StreamHealthStatus.VERIFIED_ONLINE,
                    latencyMs = (clock() - startMs).coerceAtLeast(0L)
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                StreamHealthUpdate(
                    status = StreamHealthStatus.OFFLINE,
                    latencyMs = (clock() - startMs).coerceAtLeast(0L),
                    errorMessage = PlaylistSyncCoordinator.redactErrorMessage(
                        e.message ?: "Socket unreachable"
                    )
                )
            }
        }
    }

    private fun mergeHeaders(
        globalHeaders: Map<String, String>,
        globalUserAgent: String?,
        channelHeaders: Map<String, String>
    ): Map<String, String> {
        val merged = LinkedHashMap<String, String>()
        val keyByLower = HashMap<String, String>()

        fun putCaseInsensitive(name: String, value: String) {
            val cleanName = name.trim()
            if (cleanName.isEmpty()) return
            val lower = cleanName.lowercase(Locale.ROOT)
            keyByLower[lower]?.let { existingKey -> merged.remove(existingKey) }
            keyByLower[lower] = cleanName
            merged[cleanName] = value
        }

        globalHeaders.forEach { (k, v) -> putCaseInsensitive(k, v) }
        globalUserAgent?.trim()?.takeIf { it.isNotEmpty() }?.let { ua ->
            putCaseInsensitive("User-Agent", ua)
        }
        channelHeaders.forEach { (k, v) -> putCaseInsensitive(k, v) }
        return merged
    }

    companion object {
        const val DEFAULT_CONCURRENCY = 8
        const val MAX_CONCURRENCY = 16
        const val PROBE_TIMEOUT_SECONDS = 5L
        const val PROBE_CALL_TIMEOUT_SECONDS = 8L
        const val SOCKET_TIMEOUT_MS = 5_000
        const val FLUSH_BATCH_SIZE = 25
        private const val DEFAULT_RTSP_PORT = 554
        private const val DEFAULT_RTMP_PORT = 1935
        private val DEFAULT_SENSITIVE_HEADERS = setOf(
            "authorization",
            "x-api-key",
            "proxy-authorization",
            "cookie"
        )
    }
}
