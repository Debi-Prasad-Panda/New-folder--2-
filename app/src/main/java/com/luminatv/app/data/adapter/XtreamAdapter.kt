package com.luminatv.app.data.adapter

import com.luminatv.app.core.model.ConnectionPreview
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.PlaylistFetchResult
import com.luminatv.app.core.model.ProfileSecret
import com.luminatv.app.core.model.RawChannel
import com.luminatv.app.core.model.RawEpgProgram
import com.luminatv.app.core.model.SeriesEpisode
import com.luminatv.app.core.model.SeriesItem
import com.luminatv.app.core.model.VodItem
import com.luminatv.app.core.network.IptvHttpException
import com.luminatv.app.core.network.NetworkRequestBuilder
import com.luminatv.app.core.network.PlaylistParseException
import com.luminatv.app.core.network.RedirectAuthMetadata
import com.luminatv.app.core.network.RestJsonParser
import com.luminatv.app.core.network.StreamContentFormat
import com.luminatv.app.core.network.XmltvParser
import com.luminatv.app.core.network.XtreamAuthException
import com.luminatv.app.core.network.executeCancellable
import com.luminatv.app.core.network.redactUrlSecrets
import com.luminatv.app.core.network.sniffXmlOrJsonStream
import com.luminatv.app.core.network.unwrapGzipIfNeeded
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

@Singleton
class XtreamAdapter @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val xmltvParser: XmltvParser,
    private val restJsonParser: RestJsonParser,
    private val previewDiagnosticsHelper: PreviewDiagnosticsHelper
) : IptvSourceAdapter {

    private data class XtreamAuthContext(
        val preferredExtension: String,
        val serverTimestampEpochMs: Long?
    )

    override suspend fun testConnection(
        profile: IptvProfile,
        secret: ProfileSecret
    ): Result<ConnectionPreview> {
        val startNs = System.nanoTime()
        return fetchPlaylist(profile, secret).map { playlist ->
            val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val hasEpg = !profile.epgUrl.isNullOrBlank() ||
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
            val baseRootUrl = normalizeBaseRoot(profile.baseUrl)
            val baseRootString = baseRootUrl.toString().trimEnd('/')
            val username = secret.username.trim()
            val password = secret.password

            if (username.isEmpty() || password.isEmpty()) {
                throw XtreamAuthException("Xtream username and password are required")
            }

            val authContext = authenticateAccount(baseRootUrl, username, password, secret.customHeaders)
            val categoriesMap = fetchCategories(baseRootUrl, username, password, secret.customHeaders)
            val channels = fetchLiveStreams(
                baseRootUrl = baseRootUrl,
                baseRootString = baseRootString,
                username = username,
                password = password,
                preferredExtension = authContext.preferredExtension,
                categoriesMap = categoriesMap,
                customHeaders = secret.customHeaders
            )

            Result.success(
                PlaylistFetchResult(
                    channels = channels,
                    discoveredEpgUrl = "$baseRootString/xmltv.php",
                    serverTimestampEpochMs = authContext.serverTimestampEpochMs ?: System.currentTimeMillis()
                )
            )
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
        try {
            val baseRootUrl = normalizeBaseRoot(profile.baseUrl)
            val baseRootString = baseRootUrl.toString().trimEnd('/')
            val username = secret.username.trim()
            val password = secret.password

            val customEpgRaw = profile.epgUrl?.trim()?.takeIf { it.isNotEmpty() }
            val request = if (customEpgRaw != null) {
                val resolved = NetworkRequestBuilder.resolveRelativeUrl("$baseRootString/", customEpgRaw)
                    ?: throw IllegalArgumentException("Invalid Xtream EPG URL: ${redactUrlSecrets(customEpgRaw)}")
                val sameOrigin = NetworkRequestBuilder.isSameOriginOrHost(baseRootString, resolved)
                val parsedTarget = NetworkRequestBuilder.validateHttpUrl(resolved)
                val urlBuilder = parsedTarget.newBuilder()
                val pathLower = parsedTarget.encodedPath.lowercase()
                if (sameOrigin && (pathLower.endsWith("xmltv.php") || pathLower.endsWith("player_api.php"))) {
                    if (username.isNotEmpty()) urlBuilder.setQueryParameter("username", username)
                    if (password.isNotEmpty()) urlBuilder.setQueryParameter("password", password)
                }
                buildGetRequest(
                    httpUrl = urlBuilder.build(),
                    customHeaders = if (sameOrigin) secret.customHeaders else emptyMap()
                )
            } else {
                if (username.isEmpty() || password.isEmpty()) {
                    throw XtreamAuthException("Xtream username and password are required")
                }
                val xmltvUrl = baseRootUrl.newBuilder()
                    .addPathSegment("xmltv.php")
                    .setQueryParameter("username", username)
                    .setQueryParameter("password", password)
                    .build()
                buildGetRequest(xmltvUrl, secret.customHeaders)
            }

            val isShortEpg = request.url.queryParameter("action")
                ?.equals("get_short_epg", ignoreCase = true) == true ||
                request.url.toString().contains("get_short_epg", ignoreCase = true)

            okHttpClient.executeCancellable(request).use { response ->
                if (!response.isSuccessful) {
                    throw IptvHttpException(
                        statusCode = response.code,
                        message = "HTTP ${response.code} fetching Xtream EPG from ${redactUrlSecrets(request.url.toString())}"
                    )
                }
                val bodyStream = response.body?.byteStream()
                    ?: throw PlaylistParseException("Empty Xtream EPG response body")

                val programs = if (isShortEpg) {
                    val text = bodyStream.unwrapGzipIfNeeded().bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val fallbackChannelId = request.url.queryParameter("stream_id")
                    restJsonParser.parseShortEpgJson(text, fallbackChannelId)
                } else {
                    val contentType = response.header("Content-Type")
                    bodyStream.unwrapGzipIfNeeded().use { unwrapped ->
                        val (format, sniffed) = sniffXmlOrJsonStream(contentType, unwrapped)
                        when (format) {
                            StreamContentFormat.JSON -> {
                                val text = sniffed.bufferedReader(Charsets.UTF_8).use { it.readText() }
                                restJsonParser.parseShortEpgJson(text)
                            }
                            StreamContentFormat.XML,
                            StreamContentFormat.UNKNOWN -> xmltvParser.parse(sniffed)
                        }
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

    private suspend fun authenticateAccount(
        baseRootUrl: HttpUrl,
        username: String,
        password: String,
        customHeaders: Map<String, String>
    ): XtreamAuthContext {
        val url = baseRootUrl.newBuilder()
            .addPathSegment("player_api.php")
            .setQueryParameter("username", username)
            .setQueryParameter("password", password)
            .build()

        val bodyText = executeTextRequest(
            request = buildGetRequest(url, customHeaders),
            contextLabel = "authenticating Xtream account"
        )
        val root = parseJsonObject(bodyText, "Xtream authentication response")
        val userInfo = root["user_info"] as? JsonObject
            ?: throw XtreamAuthException("Xtream response missing user_info")

        val authValue = asNonBlankString(userInfo["auth"])
        if (authValue != "1") {
            throw XtreamAuthException("Xtream authentication rejected (auth=${authValue ?: "missing"})")
        }

        val status = asNonBlankString(userInfo["status"])
        if (status != null && !status.equals("Active", ignoreCase = true)) {
            throw XtreamAuthException("Xtream account is not active (status=$status)")
        }

        val expDateSec = asLong(userInfo["exp_date"])
        val nowSec = System.currentTimeMillis() / 1000L
        if (expDateSec != null && expDateSec > 0L && expDateSec < nowSec) {
            throw XtreamAuthException("Xtream account subscription has expired")
        }

        val allowedFormats = (userInfo["allowed_output_formats"] as? JsonArray)
            ?.mapNotNull { asNonBlankString(it)?.lowercase() }
            .orEmpty()
        val preferredExt = when {
            "m3u8" in allowedFormats -> "m3u8"
            "ts" in allowedFormats -> "ts"
            else -> "m3u8"
        }

        val serverInfo = root["server_info"] as? JsonObject
        val timestampSec = serverInfo?.let { asLong(it["timestamp_now"]) }
        val timestampMs = timestampSec?.takeIf { it > 0L }?.let { it * 1000L }

        return XtreamAuthContext(
            preferredExtension = preferredExt,
            serverTimestampEpochMs = timestampMs
        )
    }

    private suspend fun fetchCategories(
        baseRootUrl: HttpUrl,
        username: String,
        password: String,
        customHeaders: Map<String, String>
    ): Map<String, String> {
        val url = baseRootUrl.newBuilder()
            .addPathSegment("player_api.php")
            .setQueryParameter("username", username)
            .setQueryParameter("password", password)
            .setQueryParameter("action", "get_live_categories")
            .build()

        return try {
            val bodyText = executeTextRequest(
                request = buildGetRequest(url, customHeaders),
                contextLabel = "fetching Xtream live categories"
            )
            val cleanBody = bodyText.trimStart('\uFEFF').trim()
            val array = json.parseToJsonElement(cleanBody) as? JsonArray ?: return emptyMap()
            val map = LinkedHashMap<String, String>(array.size)
            for (el in array) {
                val obj = el as? JsonObject ?: continue
                val id = asNonBlankString(obj["category_id"]) ?: continue
                val name = asNonBlankString(obj["category_name"]) ?: continue
                map[id] = name
            }
            map
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    private suspend fun fetchLiveStreams(
        baseRootUrl: HttpUrl,
        baseRootString: String,
        username: String,
        password: String,
        preferredExtension: String,
        categoriesMap: Map<String, String>,
        customHeaders: Map<String, String>
    ): List<RawChannel> {
        val url = baseRootUrl.newBuilder()
            .addPathSegment("player_api.php")
            .setQueryParameter("username", username)
            .setQueryParameter("password", password)
            .setQueryParameter("action", "get_live_streams")
            .build()

        val bodyText = executeTextRequest(
            request = buildGetRequest(url, customHeaders),
            contextLabel = "fetching Xtream live streams"
        )

        val cleanBody = bodyText.trimStart('\uFEFF').trim()
        val root = try {
            json.parseToJsonElement(cleanBody)
        } catch (e: SerializationException) {
            throw PlaylistParseException("Malformed Xtream live streams JSON", e)
        } catch (e: IllegalArgumentException) {
            throw PlaylistParseException("Invalid Xtream live streams JSON", e)
        }

        val streamsArray = root as? JsonArray
            ?: throw PlaylistParseException("Expected JSON array from Xtream get_live_streams")

        val encodedUser = encodePathSegment(username)
        val encodedPass = encodePathSegment(password)
        val channels = ArrayList<RawChannel>(streamsArray.size)

        for (element in streamsArray) {
            val obj = element as? JsonObject ?: continue
            val streamId = asNonBlankString(obj["stream_id"]) ?: continue
            val name = asNonBlankString(obj["name"]) ?: continue

            val categoryId = asNonBlankString(obj["category_id"])
                ?: (obj["category_ids"] as? JsonArray)?.firstNotNullOfOrNull { asNonBlankString(it) }
            val categoryName = categoryId?.let { categoriesMap[it] } ?: asNonBlankString(obj["category_name"])

            val directSource = asNonBlankString(obj["direct_source"])
                ?.takeIf { src ->
                    val lower = src.lowercase()
                    lower.startsWith("http://") ||
                        lower.startsWith("https://") ||
                        lower.startsWith("rtsp://") ||
                        lower.startsWith("rtmp://")
                }

            val streamUrl = directSource
                ?: "$baseRootString/live/$encodedUser/$encodedPass/$streamId.$preferredExtension"

            val channelNumber = asNonBlankString(obj["num"])?.toIntOrNull()
            val logoUrl = asNonBlankString(obj["stream_icon"])
            val epgId = asNonBlankString(obj["epg_channel_id"])
            val isAdult = ADULT_KEYS.any { key -> asBooleanFlag(obj[key]) }

            channels.add(
                RawChannel(
                    externalId = streamId,
                    name = name,
                    streamUrl = streamUrl,
                    channelNumber = channelNumber,
                    logoUrl = logoUrl,
                    category = categoryName,
                    epgChannelId = epgId,
                    isAdultOrLocked = isAdult
                )
            )
        }

        return channels
    }

    private suspend fun executeTextRequest(request: Request, contextLabel: String): String {
        okHttpClient.executeCancellable(request).use { response ->
            if (!response.isSuccessful) {
                throw IptvHttpException(
                    statusCode = response.code,
                    message = "HTTP ${response.code} while $contextLabel at ${redactUrlSecrets(request.url.toString())}"
                )
            }
            val bodyStream = response.body?.byteStream()
                ?: throw PlaylistParseException("Empty response body while $contextLabel")
            return bodyStream.unwrapGzipIfNeeded().bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
    }

    private fun normalizeBaseRoot(baseUrl: String): HttpUrl {
        val parsed = NetworkRequestBuilder.validateHttpUrl(baseUrl)
        val cleanSegments = parsed.pathSegments
            .filter { it.isNotEmpty() }
            .dropLastWhile { segment ->
                segment.equals("player_api.php", ignoreCase = true) ||
                    segment.equals("xmltv.php", ignoreCase = true) ||
                    segment.equals("get.php", ignoreCase = true)
            }

        val builder = HttpUrl.Builder()
            .scheme(parsed.scheme)
            .host(parsed.host)
            .port(parsed.port)
        cleanSegments.forEach { builder.addPathSegment(it) }
        return builder.build()
    }

    private fun buildGetRequest(
        httpUrl: HttpUrl,
        customHeaders: Map<String, String>
    ): Request {
        val builder = Request.Builder().url(httpUrl).get()
        val sensitiveHeaders = LinkedHashSet<String>()
        customHeaders.forEach { (key, value) ->
            val cleanKey = key.trim()
            if (cleanKey.isNotEmpty()) {
                builder.header(cleanKey, value)
                sensitiveHeaders.add(cleanKey.lowercase())
            }
        }
        val sensitiveQueryParams = LinkedHashMap<String, String>()
        httpUrl.queryParameter("username")?.takeIf { it.isNotEmpty() }?.let {
            sensitiveQueryParams["username"] = it
        }
        httpUrl.queryParameter("password")?.takeIf { it.isNotEmpty() }?.let {
            sensitiveQueryParams["password"] = it
        }
        return builder
            .tag(
                RedirectAuthMetadata::class.java,
                RedirectAuthMetadata(
                    originScheme = httpUrl.scheme,
                    originHost = httpUrl.host,
                    originPort = httpUrl.port,
                    sensitiveHeaderNames = sensitiveHeaders,
                    sensitiveQueryParams = sensitiveQueryParams
                )
            )
            .build()
    }

    private fun parseJsonObject(text: String, label: String): JsonObject {
        val trimmed = text.trimStart('\uFEFF').trim()
        if (trimmed.isEmpty()) {
            throw PlaylistParseException("Empty $label")
        }
        val element = try {
            json.parseToJsonElement(trimmed)
        } catch (e: SerializationException) {
            throw PlaylistParseException("Malformed $label", e)
        } catch (e: IllegalArgumentException) {
            throw PlaylistParseException("Invalid $label", e)
        }
        return element as? JsonObject
            ?: throw PlaylistParseException("Expected JSON object for $label")
    }

    private fun encodePathSegment(raw: String): String {
        return URLEncoder.encode(raw, Charsets.UTF_8.name()).replace("+", "%20")
    }

    private fun asNonBlankString(element: JsonElement?): String? {
        if (element !is JsonPrimitive || element is JsonNull) return null
        return element.content.trim().ifEmpty { null }
    }

    private fun asLong(element: JsonElement?): Long? {
        if (element !is JsonPrimitive || element is JsonNull) return null
        if (!element.isString) {
            element.longOrNull?.let { return it }
        }
        return element.content.trim().toLongOrNull()
    }

    private fun asBooleanFlag(element: JsonElement?): Boolean {
        if (element !is JsonPrimitive || element is JsonNull) return false
        element.booleanOrNull?.let { return it }
        val text = element.content.trim().lowercase()
        return text == "1" || text == "true" || text == "yes"
    }

    override suspend fun fetchVodStreams(
        profile: IptvProfile,
        secret: ProfileSecret
    ): Result<List<VodItem>> = withContext(Dispatchers.IO) {
        try {
            val baseRootUrl = normalizeBaseRoot(profile.baseUrl)
            val baseRootString = baseRootUrl.toString().trimEnd('/')
            val username = secret.username.trim()
            val password = secret.password
            if (username.isEmpty() || password.isEmpty()) {
                return@withContext Result.success(emptyList())
            }
            val categories = fetchCategoriesByAction(
                baseRootUrl, username, password, secret.customHeaders, "get_vod_categories"
            )
            val url = baseRootUrl.newBuilder()
                .addPathSegment("player_api.php")
                .setQueryParameter("username", username)
                .setQueryParameter("password", password)
                .setQueryParameter("action", "get_vod_streams")
                .build()
            val bodyText = executeTextRequest(
                request = buildGetRequest(url, secret.customHeaders),
                contextLabel = "fetching Xtream VOD streams"
            )
            val array = json.parseToJsonElement(bodyText.trimStart('\uFEFF').trim()) as? JsonArray
                ?: return@withContext Result.success(emptyList())
            val items = array.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val streamId = asNonBlankString(obj["stream_id"]) ?: return@mapNotNull null
                val name = asNonBlankString(obj["name"]) ?: return@mapNotNull null
                val ext = asNonBlankString(obj["container_extension"]) ?: "mp4"
                val catId = asNonBlankString(obj["category_id"])
                val category = catId?.let { categories[it] } ?: "Movies"
                val streamUrl = "$baseRootString/movie/${URLEncoder.encode(username, "UTF-8")}/${URLEncoder.encode(password, "UTF-8")}/$streamId.$ext"
                VodItem(
                    stableKey = "${profile.id}:vod:$streamId",
                    profileId = profile.id,
                    title = name,
                    streamUrl = streamUrl,
                    posterUrl = asNonBlankString(obj["stream_icon"]),
                    category = category,
                    rating = asNonBlankString(obj["rating"]),
                    year = asNonBlankString(obj["year"]),
                    containerExtension = ext
                )
            }
            Result.success(items)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    override suspend fun fetchSeries(
        profile: IptvProfile,
        secret: ProfileSecret
    ): Result<List<SeriesItem>> = withContext(Dispatchers.IO) {
        try {
            val baseRootUrl = normalizeBaseRoot(profile.baseUrl)
            val username = secret.username.trim()
            val password = secret.password
            if (username.isEmpty() || password.isEmpty()) {
                return@withContext Result.success(emptyList())
            }
            val categories = fetchCategoriesByAction(
                baseRootUrl, username, password, secret.customHeaders, "get_series_categories"
            )
            val url = baseRootUrl.newBuilder()
                .addPathSegment("player_api.php")
                .setQueryParameter("username", username)
                .setQueryParameter("password", password)
                .setQueryParameter("action", "get_series")
                .build()
            val bodyText = executeTextRequest(
                request = buildGetRequest(url, secret.customHeaders),
                contextLabel = "fetching Xtream series"
            )
            val array = json.parseToJsonElement(bodyText.trimStart('\uFEFF').trim()) as? JsonArray
                ?: return@withContext Result.success(emptyList())
            val items = array.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val seriesId = asNonBlankString(obj["series_id"]) ?: return@mapNotNull null
                val name = asNonBlankString(obj["name"]) ?: return@mapNotNull null
                val catId = asNonBlankString(obj["category_id"])
                val category = catId?.let { categories[it] } ?: "Series"
                SeriesItem(
                    stableKey = "${profile.id}:series:$seriesId",
                    profileId = profile.id,
                    seriesId = seriesId,
                    title = name,
                    posterUrl = asNonBlankString(obj["cover"]),
                    category = category,
                    rating = asNonBlankString(obj["rating"]),
                    year = asNonBlankString(obj["releaseDate"])?.take(4),
                    plot = asNonBlankString(obj["plot"])
                )
            }
            Result.success(items)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    override suspend fun fetchSeriesEpisodes(
        profile: IptvProfile,
        secret: ProfileSecret,
        seriesId: String
    ): Result<List<SeriesEpisode>> = withContext(Dispatchers.IO) {
        try {
            val baseRootUrl = normalizeBaseRoot(profile.baseUrl)
            val baseRootString = baseRootUrl.toString().trimEnd('/')
            val username = secret.username.trim()
            val password = secret.password
            if (username.isEmpty() || password.isEmpty()) {
                return@withContext Result.success(emptyList())
            }
            val url = baseRootUrl.newBuilder()
                .addPathSegment("player_api.php")
                .setQueryParameter("username", username)
                .setQueryParameter("password", password)
                .setQueryParameter("action", "get_series_info")
                .setQueryParameter("series_id", seriesId)
                .build()
            val bodyText = executeTextRequest(
                request = buildGetRequest(url, secret.customHeaders),
                contextLabel = "fetching Xtream series episodes"
            )
            val root = json.parseToJsonElement(bodyText.trimStart('\uFEFF').trim()) as? JsonObject
                ?: return@withContext Result.success(emptyList())
            val episodesObj = root["episodes"] as? JsonObject
                ?: return@withContext Result.success(emptyList())
            val result = mutableListOf<SeriesEpisode>()
            episodesObj.entries.forEach { (seasonKey, seasonEl) ->
                val seasonNum = seasonKey.toIntOrNull() ?: 1
                val epArray = seasonEl as? JsonArray ?: return@forEach
                epArray.forEach { epEl ->
                    val epObj = epEl as? JsonObject ?: return@forEach
                    val epId = asNonBlankString(epObj["id"]) ?: return@forEach
                    val epNum = asLong(epObj["episode_num"])?.toInt() ?: (result.size + 1)
                    val title = asNonBlankString(epObj["title"]) ?: "Episode $epNum"
                    val ext = asNonBlankString(epObj["container_extension"]) ?: "mp4"
                    val streamUrl = "$baseRootString/series/${URLEncoder.encode(username, "UTF-8")}/${URLEncoder.encode(password, "UTF-8")}/$epId.$ext"
                    result += SeriesEpisode(
                        id = epId,
                        seasonNumber = seasonNum,
                        episodeNumber = epNum,
                        title = title,
                        streamUrl = streamUrl,
                        containerExtension = ext
                    )
                }
            }
            Result.success(result.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber })))
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private suspend fun fetchCategoriesByAction(
        baseRootUrl: HttpUrl,
        username: String,
        password: String,
        customHeaders: Map<String, String>,
        action: String
    ): Map<String, String> {
        val url = baseRootUrl.newBuilder()
            .addPathSegment("player_api.php")
            .setQueryParameter("username", username)
            .setQueryParameter("password", password)
            .setQueryParameter("action", action)
            .build()

        return try {
            val bodyText = executeTextRequest(
                request = buildGetRequest(url, customHeaders),
                contextLabel = "fetching Xtream $action"
            )
            val cleanBody = bodyText.trimStart('\uFEFF').trim()
            val array = json.parseToJsonElement(cleanBody) as? JsonArray ?: return emptyMap()
            val map = LinkedHashMap<String, String>(array.size)
            for (el in array) {
                val obj = el as? JsonObject ?: continue
                val id = asNonBlankString(obj["category_id"]) ?: continue
                val name = asNonBlankString(obj["category_name"]) ?: continue
                map[id] = name
            }
            map
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    companion object {
        private val ADULT_KEYS = listOf("is_adult", "adult", "censored", "locked", "is_locked", "isLocked")
    }
}
