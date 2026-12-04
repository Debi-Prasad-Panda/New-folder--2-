package com.luminatv.app.data.adapter

import com.luminatv.app.core.model.ConnectionPreview
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.PlaylistFetchResult
import com.luminatv.app.core.model.ProfileSecret
import com.luminatv.app.core.model.RawEpgProgram
import com.luminatv.app.core.network.IptvHttpException
import com.luminatv.app.core.network.M3uStreamingParser
import com.luminatv.app.core.network.NetworkRequestBuilder
import com.luminatv.app.core.network.PlaylistParseException
import com.luminatv.app.core.network.RestJsonParser
import com.luminatv.app.core.network.StreamContentFormat
import com.luminatv.app.core.network.XmltvParser
import com.luminatv.app.core.network.executeCancellable
import com.luminatv.app.core.network.redactUrlSecrets
import com.luminatv.app.core.network.sniffXmlOrJsonStream
import com.luminatv.app.core.network.unwrapGzipIfNeeded
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

@Singleton
class M3uAdapter @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val m3uStreamingParser: M3uStreamingParser,
    private val xmltvParser: XmltvParser,
    private val restJsonParser: RestJsonParser,
    private val previewDiagnosticsHelper: PreviewDiagnosticsHelper
) : IptvSourceAdapter {

    override suspend fun testConnection(
        profile: IptvProfile,
        secret: ProfileSecret
    ): Result<ConnectionPreview> {
        val startNs = System.nanoTime()
        return fetchPlaylist(profile, secret).map { playlist ->
            val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val hasEpg = !playlist.discoveredEpgUrl.isNullOrBlank() ||
                !profile.epgUrl.isNullOrBlank() ||
                playlist.channels.any { !it.epgChannelId.isNullOrBlank() }

            previewDiagnosticsHelper.buildPreview(
                channels = playlist.channels,
                latencyMs = latencyMs,
                hasEpg = hasEpg
            )
        }
    }

    override suspend fun fetchPlaylist(
        profile: IptvProfile,
        secret: ProfileSecret
    ): Result<PlaylistFetchResult> = withContext(Dispatchers.IO) {
        try {
            val trimmedInput = profile.baseUrl.trimStart()
            if (trimmedInput.startsWith("#EXTM3U", ignoreCase = true)) {
                val parsed = trimmedInput.byteInputStream(Charsets.UTF_8).use { stream ->
                    m3uStreamingParser.parse(stream)
                }
                return@withContext Result.success(
                    PlaylistFetchResult(
                        channels = parsed.channels,
                        discoveredEpgUrl = parsed.discoveredEpgUrl,
                        serverTimestampEpochMs = System.currentTimeMillis()
                    )
                )
            }

            val request = NetworkRequestBuilder.buildRequest(
                url = profile.baseUrl,
                profile = profile,
                secret = secret,
                includeAuth = true
            )
            okHttpClient.executeCancellable(request).use { response ->
                if (!response.isSuccessful) {
                    throw IptvHttpException(
                        statusCode = response.code,
                        message = "HTTP ${response.code} fetching M3U playlist from ${redactUrlSecrets(profile.baseUrl)}"
                    )
                }
                val bodyStream = response.body?.byteStream()
                    ?: throw PlaylistParseException("Empty HTTP response body from ${redactUrlSecrets(profile.baseUrl)}")

                val parsed = bodyStream.unwrapGzipIfNeeded().use { stream ->
                    m3uStreamingParser.parse(stream)
                }
                val resolvedEpgUrl = parsed.discoveredEpgUrl?.let { discovered ->
                    NetworkRequestBuilder.resolveRelativeUrl(profile.baseUrl, discovered) ?: discovered
                }
                Result.success(
                    PlaylistFetchResult(
                        channels = parsed.channels,
                        discoveredEpgUrl = resolvedEpgUrl,
                        serverTimestampEpochMs = System.currentTimeMillis()
                    )
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    override suspend fun fetchEpg(
        profile: IptvProfile,
        secret: ProfileSecret
    ): Result<List<RawEpgProgram>> = withContext(Dispatchers.IO) {
        val rawEpgUrl = profile.epgUrl?.trim()?.takeIf { it.isNotEmpty() }
            ?: return@withContext Result.success(emptyList())

        try {
            val isInlineSource = profile.baseUrl.trimStart().startsWith("#EXTM3U", ignoreCase = true)
            val resolvedUrl = if (isInlineSource) {
                NetworkRequestBuilder.validateHttpUrl(rawEpgUrl).toString()
            } else {
                NetworkRequestBuilder.resolveRelativeUrl(profile.baseUrl, rawEpgUrl)
                    ?: throw IllegalArgumentException("Invalid EPG URL: ${redactUrlSecrets(rawEpgUrl)}")
            }

            val includeAuth = !isInlineSource &&
                NetworkRequestBuilder.isSameOriginOrHost(profile.baseUrl, resolvedUrl)

            val request = NetworkRequestBuilder.buildRequest(
                url = resolvedUrl,
                profile = profile,
                secret = secret,
                includeAuth = includeAuth
            )
            okHttpClient.executeCancellable(request).use { response ->
                if (!response.isSuccessful) {
                    throw IptvHttpException(
                        statusCode = response.code,
                        message = "HTTP ${response.code} fetching XMLTV EPG from ${redactUrlSecrets(resolvedUrl)}"
                    )
                }
                val bodyStream = response.body?.byteStream()
                    ?: throw PlaylistParseException("Empty EPG response body from ${redactUrlSecrets(resolvedUrl)}")

                val contentType = response.header("Content-Type")
                val programs = bodyStream.unwrapGzipIfNeeded().use { unwrapped ->
                    val (format, sniffedStream) = sniffXmlOrJsonStream(contentType, unwrapped)
                    when (format) {
                        StreamContentFormat.JSON -> restJsonParser.parseEpgJson(sniffedStream)
                        StreamContentFormat.XML,
                        StreamContentFormat.UNKNOWN -> xmltvParser.parse(sniffedStream)
                    }
                }
                Result.success(programs)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }
}
