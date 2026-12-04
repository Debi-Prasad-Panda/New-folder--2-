package com.luminatv.app.core.network

import com.luminatv.app.core.model.AuthPlacement
import com.luminatv.app.core.model.IptvProfile
import com.luminatv.app.core.model.ProfileSecret
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream
import java.util.zip.GZIPInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.internal.closeQuietly

enum class StreamContentFormat {
    XML,
    JSON,
    UNKNOWN
}

internal data class RedirectAuthMetadata(
    val originScheme: String,
    val originHost: String,
    val originPort: Int,
    val sensitiveHeaderNames: Set<String>,
    val sensitiveQueryParams: Map<String, String> = emptyMap()
) {
    fun isSameOrigin(url: HttpUrl): Boolean {
        return url.scheme.equals(originScheme, ignoreCase = true) &&
            url.host.equals(originHost, ignoreCase = true) &&
            url.port == originPort
    }
}

object NetworkRequestBuilder {

    fun validateHttpUrl(url: String): HttpUrl {
        val parsed = url.trim().toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid HTTP/HTTPS URL: ${redactUrlSecrets(url)}")
        if (!parsed.scheme.equals("http", ignoreCase = true) &&
            !parsed.scheme.equals("https", ignoreCase = true)
        ) {
            throw IllegalArgumentException("Unsupported URL scheme '${parsed.scheme}'; expected http or https")
        }
        return parsed
    }

    fun buildRequest(
        url: String,
        profile: IptvProfile,
        secret: ProfileSecret,
        includeAuth: Boolean = true,
        extraQueryParams: Map<String, String> = emptyMap()
    ): Request {
        val baseHttpUrl = validateHttpUrl(url)
        val urlBuilder = baseHttpUrl.newBuilder()

        extraQueryParams.forEach { (key, value) ->
            if (key.isNotBlank()) {
                urlBuilder.setQueryParameter(key.trim(), value)
            }
        }

        val requestBuilder = Request.Builder()
        val sensitiveHeaderNames = LinkedHashSet<String>()
        val sensitiveQueryParams = LinkedHashMap<String, String>()

        if (includeAuth) {
            val apiKey = secret.apiKey.trim()
            if (apiKey.isNotEmpty()) {
                when (profile.authPlacement) {
                    AuthPlacement.HEADER_X_API_KEY -> {
                        val headerName = profile.customHeaderName.trim().ifEmpty { "X-API-Key" }
                        requestBuilder.header(headerName, apiKey)
                        sensitiveHeaderNames.add(headerName.lowercase())
                    }
                    AuthPlacement.BEARER_TOKEN -> {
                        val stripped = if (apiKey.startsWith("Bearer ", ignoreCase = true)) {
                            apiKey.substring(7).trim()
                        } else {
                            apiKey
                        }
                        if (stripped.isNotEmpty()) {
                            requestBuilder.header("Authorization", "Bearer $stripped")
                            sensitiveHeaderNames.add("authorization")
                        }
                    }
                    AuthPlacement.QUERY_PARAM -> {
                        val paramName = profile.queryParamName.trim().ifEmpty { "api_key" }
                        urlBuilder.setQueryParameter(paramName, apiKey)
                        sensitiveQueryParams[paramName] = apiKey
                    }
                }
            }

            secret.customHeaders.forEach { (key, value) ->
                val cleanKey = key.trim()
                if (cleanKey.isNotEmpty()) {
                    requestBuilder.header(cleanKey, value)
                    sensitiveHeaderNames.add(cleanKey.lowercase())
                }
            }
        }

        val builtUrl = urlBuilder.build()
        return requestBuilder
            .url(builtUrl)
            .tag(
                RedirectAuthMetadata::class.java,
                RedirectAuthMetadata(
                    originScheme = builtUrl.scheme,
                    originHost = builtUrl.host,
                    originPort = builtUrl.port,
                    sensitiveHeaderNames = sensitiveHeaderNames,
                    sensitiveQueryParams = sensitiveQueryParams
                )
            )
            .get()
            .build()
    }

    fun resolveRelativeUrl(baseUrl: String, targetUrl: String?): String? {
        val trimmedTarget = targetUrl?.trim().orEmpty()
        if (trimmedTarget.isEmpty()) return null

        val direct = trimmedTarget.toHttpUrlOrNull()
        if (direct != null) return direct.toString()

        val base = baseUrl.trim().toHttpUrlOrNull() ?: return null
        return base.resolve(trimmedTarget)?.toString()
    }

    fun isSameOriginOrHost(baseUrl: String, targetUrl: String): Boolean {
        val base = baseUrl.trim().toHttpUrlOrNull() ?: return false
        val target = targetUrl.trim().toHttpUrlOrNull() ?: return false
        return base.scheme.equals(target.scheme, ignoreCase = true) &&
            base.host.equals(target.host, ignoreCase = true) &&
            base.port == target.port
    }
}

suspend fun OkHttpClient.executeCancellable(request: Request): Response {
    return suspendCancellableCoroutine { continuation ->
        val call = newCall(request)
        continuation.invokeOnCancellation {
            call.cancel()
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!continuation.isCancelled) {
                    continuation.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isCancelled) {
                    response.closeQuietly()
                } else {
                    continuation.resume(response)
                }
            }
        })
    }
}

fun InputStream.unwrapGzipIfNeeded(): InputStream {
    val pushback = PushbackInputStream(this, 2)
    val b0 = pushback.read()
    if (b0 == -1) return pushback
    val b1 = pushback.read()
    if (b1 != -1) {
        pushback.unread(b1)
    }
    pushback.unread(b0)
    return if (b0 == 0x1F && b1 == 0x8B) {
        GZIPInputStream(pushback)
    } else {
        pushback
    }
}

fun sniffXmlOrJsonStream(
    contentType: String?,
    stream: InputStream
): Pair<StreamContentFormat, InputStream> {
    val buffered = if (stream.markSupported()) stream else BufferedInputStream(stream, 8192)
    buffered.mark(8192)
    val firstChar = readFirstNonWhitespaceChar(buffered)
    buffered.reset()

    val format = when (firstChar) {
        '<' -> StreamContentFormat.XML
        '{', '[' -> StreamContentFormat.JSON
        else -> {
            val lowerCt = contentType?.lowercase().orEmpty()
            when {
                lowerCt.contains("json") -> StreamContentFormat.JSON
                lowerCt.contains("xml") -> StreamContentFormat.XML
                else -> StreamContentFormat.UNKNOWN
            }
        }
    }
    return format to buffered
}

private fun readFirstNonWhitespaceChar(stream: InputStream): Char? {
    var index = 0
    while (index < 8192) {
        val b = stream.read()
        if (b == -1) return null
        // Skip UTF-8 BOM (EF BB BF) at start
        if (index == 0 && b == 0xEF) {
            val b1 = stream.read()
            val b2 = stream.read()
            index += 2
            if (b1 == 0xBB && b2 == 0xBF) {
                index++
                continue
            } else {
                return (b and 0xFF).toChar()
            }
        }
        val ch = (b and 0xFF).toChar()
        if (!ch.isWhitespace()) {
            return ch
        }
        index++
    }
    return null
}
