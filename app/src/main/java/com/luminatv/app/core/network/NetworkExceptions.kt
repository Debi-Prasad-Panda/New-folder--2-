package com.luminatv.app.core.network

import java.io.IOException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class IptvHttpException(
    val statusCode: Int,
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

class XtreamAuthException(
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

class PlaylistParseException(
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

private val SENSITIVE_QUERY_KEYS = setOf(
    "api_key",
    "apikey",
    "token",
    "password",
    "pass",
    "key",
    "secret",
    "auth",
    "access_token",
    "x-api-key",
    "username",
    "user"
)

private val SENSITIVE_QUERY_REGEX = Regex(
    pattern = "(?i)([?&](?:api_key|apikey|token|password|pass|key|secret|auth|access_token|x-api-key|username|user)=)([^&#]*)"
)

private val USERINFO_REGEX = Regex(
    pattern = "^([a-zA-Z][a-zA-Z0-9+.-]*://)([^/:@\\s]*)(?::([^/@\\s]*))?@"
)

private val XTREAM_LIVE_PATH_REGEX = Regex(
    pattern = "(?i)(/live/)([^/?#]+)/([^/?#]+)(/[^?#]*)"
)

fun redactUrlSecrets(url: String): String {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return ""

    val parsed = trimmed.toHttpUrlOrNull()
    if (parsed != null) {
        val builder = parsed.newBuilder()
        var modified = false
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            if (parsed.username.isNotEmpty()) builder.username("***")
            if (parsed.password.isNotEmpty()) builder.password("***")
            modified = true
        }
        for (name in parsed.queryParameterNames) {
            if (name.lowercase() in SENSITIVE_QUERY_KEYS) {
                builder.removeAllQueryParameters(name)
                builder.addQueryParameter(name, "***")
                modified = true
            }
        }
        val pathSegments = parsed.pathSegments
        for (i in 0 until pathSegments.size - 3) {
            if (pathSegments[i].equals("live", ignoreCase = true)) {
                builder.setPathSegment(i + 1, "***")
                builder.setPathSegment(i + 2, "***")
                modified = true
                break
            }
        }
        return if (modified) builder.build().toString() else parsed.toString()
    }

    var redacted = USERINFO_REGEX.replace(trimmed) { match ->
        val scheme = match.groupValues[1]
        val user = match.groupValues[2]
        val hasColon = match.value.substring(scheme.length).contains(':')
        when {
            user.isNotEmpty() && hasColon -> "$scheme***:***@"
            user.isNotEmpty() -> "$scheme***@"
            hasColon -> "$scheme:***@"
            else -> match.value
        }
    }
    redacted = XTREAM_LIVE_PATH_REGEX.replace(redacted) { match ->
        "${match.groupValues[1]}***/***${match.groupValues[4]}"
    }
    return SENSITIVE_QUERY_REGEX.replace(redacted) { match ->
        "${match.groupValues[1]}***"
    }
}
