package com.luminatv.app.core.network

import com.luminatv.app.core.model.RawChannel
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import javax.inject.Inject
import javax.inject.Singleton

data class M3uParseResult(
    val channels: List<RawChannel>,
    val discoveredEpgUrl: String? = null
)

@Singleton
class M3uStreamingParser @Inject constructor() {

    private data class PendingEntry(
        val externalId: String? = null,
        val tvgName: String? = null,
        val displayName: String = "",
        val logoUrl: String? = null,
        var category: String? = null,
        val countryHint: String? = null,
        val languageHint: String? = null,
        val channelNumber: Int? = null,
        val epgChannelId: String? = null,
        val isAdultOrLocked: Boolean = false,
        val httpHeaders: MutableMap<String, String> = LinkedHashMap()
    )

    fun parse(inputStream: InputStream): M3uParseResult {
        val reader = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8))
        return parse(reader)
    }

    fun parse(reader: BufferedReader): M3uParseResult {
        val channels = ArrayList<RawChannel>()
        var discoveredEpgUrl: String? = null
        var pending: PendingEntry? = null
        var isFirstLine = true

        while (true) {
            var line = reader.readLine() ?: break
            if (isFirstLine) {
                isFirstLine = false
                if (line.startsWith('\uFEFF')) {
                    line = line.substring(1)
                }
            }

            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            when {
                trimmed.startsWith("#EXTM3U", ignoreCase = true) -> {
                    if (discoveredEpgUrl == null) {
                        discoveredEpgUrl = extractEpgUrlFromHeader(trimmed)
                    }
                }

                trimmed.startsWith("#EXTINF:", ignoreCase = true) -> {
                    // Discard any previous orphan #EXTINF entry and start fresh
                    pending = parseExtInf(trimmed)
                }

                trimmed.startsWith("#EXTGRP:", ignoreCase = true) -> {
                    val current = pending ?: continue
                    if (current.category.isNullOrBlank()) {
                        val grp = trimmed.substringAfter(':').trim()
                        if (grp.isNotEmpty()) {
                            current.category = grp
                        }
                    }
                }

                trimmed.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val current = pending ?: continue
                    parseExtVlcOpt(trimmed, current.httpHeaders)
                }

                trimmed.startsWith("#") -> {
                    // Ignore other M3U comment/tag lines
                }

                else -> {
                    val current = pending ?: continue
                    pending = null

                    val (cleanUrl, pipeHeaders) = splitPipeHeaders(trimmed)
                    if (!isSupportedStreamUrl(cleanUrl)) {
                        continue
                    }

                    val mergedHeaders = LinkedHashMap<String, String>(current.httpHeaders.size + pipeHeaders.size)
                    mergedHeaders.putAll(current.httpHeaders)
                    mergedHeaders.putAll(pipeHeaders)

                    val resolvedName = current.displayName.trim()
                        .ifEmpty { current.tvgName?.trim().orEmpty() }
                        .ifEmpty { current.externalId?.trim().orEmpty() }
                        .ifEmpty { "Channel ${channels.size + 1}" }

                    channels.add(
                        RawChannel(
                            externalId = current.externalId,
                            name = resolvedName,
                            streamUrl = cleanUrl,
                            channelNumber = current.channelNumber,
                            logoUrl = current.logoUrl,
                            category = current.category,
                            countryHint = current.countryHint,
                            languageHint = current.languageHint,
                            epgChannelId = current.epgChannelId,
                            httpHeaders = if (mergedHeaders.isEmpty()) emptyMap() else mergedHeaders,
                            isAdultOrLocked = current.isAdultOrLocked
                        )
                    )
                }
            }
        }

        return M3uParseResult(
            channels = channels,
            discoveredEpgUrl = discoveredEpgUrl
        )
    }

    private fun extractEpgUrlFromHeader(line: String): String? {
        val attrs = parseAttributes(line.substring(7))
        val candidates = listOfNotNull(
            attrs["url-tvg"]?.takeIf { it.isNotBlank() },
            attrs["x-tvg-url"]?.takeIf { it.isNotBlank() },
            attrs["tvg-url"]?.takeIf { it.isNotBlank() }
        )
        for (raw in candidates) {
            val firstValid = raw.split(',')
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() }
            if (firstValid != null) return firstValid
        }
        return null
    }

    private fun parseExtInf(line: String): PendingEntry {
        val payload = line.substring(8)
        val commaIndex = findFirstUnquotedComma(payload)
        val metaPart: String
        val displayName: String

        if (commaIndex >= 0) {
            metaPart = payload.substring(0, commaIndex)
            displayName = payload.substring(commaIndex + 1).trim()
        } else {
            metaPart = payload
            displayName = ""
        }

        val attrs = parseAttributes(metaPart)
        val tvgId = attrs["tvg-id"]?.trim()?.ifEmpty { null }
        val tvgName = attrs["tvg-name"]?.trim()?.ifEmpty { null }
        val tvgLogo = attrs["tvg-logo"]?.trim()?.ifEmpty { null }
        val groupTitle = attrs["group-title"]?.trim()?.ifEmpty { null }
        val tvgCountry = attrs["tvg-country"]?.trim()?.ifEmpty { null }
        val tvgLanguage = attrs["tvg-language"]?.trim()?.ifEmpty { null }
        val tvgChno = (attrs["tvg-chno"] ?: attrs["channel-number"])?.trim()?.toIntOrNull()
        val isAdult = ADULT_LOCKED_KEYS.any { key -> isTruthyFlag(attrs[key]) }

        return PendingEntry(
            externalId = tvgId,
            tvgName = tvgName,
            displayName = displayName,
            logoUrl = tvgLogo,
            category = groupTitle,
            countryHint = tvgCountry,
            languageHint = tvgLanguage,
            channelNumber = tvgChno,
            epgChannelId = tvgId,
            isAdultOrLocked = isAdult
        )
    }

    private fun parseExtVlcOpt(line: String, headers: MutableMap<String, String>) {
        val body = line.substringAfter(':', missingDelimiterValue = "").trim()
        val eqIdx = body.indexOf('=')
        if (eqIdx <= 0) return

        val key = body.substring(0, eqIdx).trim().lowercase()
        val value = body.substring(eqIdx + 1).trim()
        if (value.isEmpty()) return

        when (key) {
            "http-user-agent" -> headers["User-Agent"] = value
            "http-referrer", "http-referer" -> headers["Referer"] = value
            "http-origin" -> headers["Origin"] = value
            "http-cookie" -> headers["Cookie"] = value
        }
    }

    private fun splitPipeHeaders(line: String): Pair<String, Map<String, String>> {
        val firstPipe = line.indexOf('|')
        if (firstPipe <= 0) return line to emptyMap()

        val pipeIndices = ArrayList<Int>(4)
        var scan = firstPipe
        while (scan >= 0) {
            pipeIndices.add(scan)
            scan = line.indexOf('|', scan + 1)
        }

        var urlHasQueryOrFragment = hasQueryOrFragment(line, 0, pipeIndices[0])
        var headerStartPipePos = -1
        var headerStartIdx = -1

        for (i in pipeIndices.indices) {
            val segStart = pipeIndices[i] + 1
            val segEnd = if (i + 1 < pipeIndices.size) pipeIndices[i + 1] else line.length
            val trimmedSeg = line.substring(segStart, segEnd).trim()

            if (isPipeHeaderSegmentStart(trimmedSeg, inQueryContext = urlHasQueryOrFragment)) {
                headerStartPipePos = pipeIndices[i]
                headerStartIdx = i
                break
            }
            if (!urlHasQueryOrFragment && hasQueryOrFragment(line, segStart, segEnd)) {
                urlHasQueryOrFragment = true
            }
        }

        if (headerStartPipePos <= 0 || headerStartIdx < 0) {
            return line to emptyMap()
        }

        val cleanUrl = line.substring(0, headerStartPipePos).trim()
        val rawHeaderSegments = ArrayList<String>(pipeIndices.size - headerStartIdx)
        var currentBuilder: StringBuilder? = null
        var currentHasQueryOrFragment = false

        for (i in headerStartIdx until pipeIndices.size) {
            val segStart = pipeIndices[i] + 1
            val segEnd = if (i + 1 < pipeIndices.size) pipeIndices[i + 1] else line.length
            val rawSeg = line.substring(segStart, segEnd)
            val trimmedSeg = rawSeg.trim()

            if (currentBuilder == null) {
                currentBuilder = StringBuilder(rawSeg)
                currentHasQueryOrFragment = lastHeaderHasQueryOrFragment(rawSeg)
            } else if (isPipeHeaderSegmentStart(trimmedSeg, inQueryContext = currentHasQueryOrFragment)) {
                rawHeaderSegments.add(currentBuilder.toString().trim())
                currentBuilder = StringBuilder(rawSeg)
                currentHasQueryOrFragment = lastHeaderHasQueryOrFragment(rawSeg)
            } else {
                currentBuilder.append('|').append(rawSeg)
                currentHasQueryOrFragment = lastHeaderHasQueryOrFragment(currentBuilder.toString())
            }
        }
        if (currentBuilder != null) {
            rawHeaderSegments.add(currentBuilder.toString().trim())
        }

        val headers = LinkedHashMap<String, String>()
        for (segment in rawHeaderSegments) {
            if (segment.isEmpty()) continue
            val splitIndices = ArrayList<Int>()
            for (match in PIPE_HEADER_DELIM_REGEX.findAll(segment)) {
                if (isStrongPipeHeaderKey(match.groupValues[1])) {
                    splitIndices.add(match.range.first)
                }
            }

            var start = 0
            for (splitAt in splitIndices) {
                parsePipeHeaderPair(segment.substring(start, splitAt), headers)
                start = splitAt + 1
            }
            parsePipeHeaderPair(segment.substring(start), headers)
        }

        return cleanUrl to headers
    }

    private fun parsePipeHeaderPair(pair: String, headers: MutableMap<String, String>) {
        val eqIdx = pair.indexOf('=')
        if (eqIdx <= 0) return
        val rawKey = pair.substring(0, eqIdx).trim()
        val rawVal = pair.substring(eqIdx + 1).trim()
        if (rawKey.isEmpty() || rawVal.isEmpty()) return

        val canonicalKey = when (rawKey.lowercase()) {
            "user-agent", "http-user-agent" -> "User-Agent"
            "referer", "referrer", "http-referer", "http-referrer" -> "Referer"
            "origin", "http-origin" -> "Origin"
            "cookie", "http-cookie" -> "Cookie"
            "authorization", "http-authorization" -> "Authorization"
            "accept-language" -> "Accept-Language"
            "accept-encoding" -> "Accept-Encoding"
            "cache-control" -> "Cache-Control"
            "content-type" -> "Content-Type"
            "host" -> "Host"
            "accept" -> "Accept"
            "range" -> "Range"
            else -> rawKey
        }
        headers[canonicalKey] = rawVal
    }

    private fun isPipeHeaderSegmentStart(segment: String, inQueryContext: Boolean): Boolean {
        if (segment.isEmpty()) return false
        val eqIdx = segment.indexOf('=')
        if (eqIdx <= 0) return false

        val key = segment.substring(0, eqIdx).trim()
        val value = segment.substring(eqIdx + 1).trim()
        if (key.isEmpty() || !PIPE_HEADER_KEY_REGEX.matches(key)) return false

        if (isStrongPipeHeaderKey(key)) return true
        if (!inQueryContext && key.length >= 2) return true
        if (value.isEmpty()) return false

        return PIPE_HEADER_DELIM_REGEX.findAll(segment).any { match ->
            isStrongPipeHeaderKey(match.groupValues[1])
        }
    }

    private fun isStrongPipeHeaderKey(key: String): Boolean {
        if (!PIPE_HEADER_KEY_REGEX.matches(key)) return false
        val lower = key.lowercase()
        if (lower in KNOWN_HTTP_HEADERS) return true
        if (key[0].isUpperCase() && lower in TITLE_CASE_ONLY_HTTP_HEADERS) return true
        if (lower.startsWith("x-") && lower.length > 2) return true
        if (lower.startsWith("http-") && lower.length > 5) {
            val suffix = lower.removePrefix("http-")
            return suffix in KNOWN_HTTP_HEADERS ||
                suffix in TITLE_CASE_ONLY_HTTP_HEADERS ||
                (suffix.startsWith("x-") && suffix.length > 2)
        }
        return false
    }

    private fun lastHeaderHasQueryOrFragment(segment: String): Boolean {
        var scanFrom = 0
        for (match in PIPE_HEADER_DELIM_REGEX.findAll(segment)) {
            if (isStrongPipeHeaderKey(match.groupValues[1])) {
                scanFrom = match.range.last + 1
            }
        }
        return hasQueryOrFragment(segment, scanFrom, segment.length)
    }

    private fun hasQueryOrFragment(text: String, start: Int, end: Int): Boolean {
        for (i in start until end) {
            val ch = text[i]
            if (ch == '?' || ch == '#') return true
        }
        return false
    }

    private fun isSupportedStreamUrl(url: String): Boolean {
        if (url.isEmpty() || url.any { it.isWhitespace() }) return false
        val lower = url.lowercase()
        return SUPPORTED_SCHEMES.any { lower.startsWith(it) }
    }

    private fun findFirstUnquotedComma(text: String): Int {
        var inDoubleQuote = false
        var inSingleQuote = false
        var escaped = false

        for (i in text.indices) {
            val ch = text[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && (inDoubleQuote || inSingleQuote)) {
                escaped = true
                continue
            }
            when (ch) {
                '"' -> if (!inSingleQuote) inDoubleQuote = !inDoubleQuote
                '\'' -> if (!inDoubleQuote) inSingleQuote = !inSingleQuote
                ',' -> if (!inDoubleQuote && !inSingleQuote) return i
            }
        }
        return -1
    }

    private fun parseAttributes(input: String): Map<String, String> {
        val attrs = HashMap<String, String>()
        var i = 0
        val len = input.length

        while (i < len) {
            while (i < len && input[i].isWhitespace()) i++
            if (i >= len) break

            val tokenStart = i
            while (i < len && !input[i].isWhitespace() && input[i] != '=') {
                i++
            }
            val tokenEnd = i
            while (i < len && input[i].isWhitespace()) {
                i++
            }
            if (i >= len || input[i] != '=') {
                // Skip non-attribute token such as duration "-1"
                continue
            }

            val key = input.substring(tokenStart, tokenEnd).trim().lowercase()
            i++ // skip '='
            while (i < len && input[i].isWhitespace()) i++
            if (i >= len) {
                if (key.isNotEmpty()) attrs[key] = ""
                break
            }

            val value: String
            val quote = input[i]
            if (quote == '"' || quote == '\'') {
                i++
                val sb = StringBuilder()
                var escaped = false
                while (i < len) {
                    val ch = input[i]
                    if (escaped) {
                        sb.append(ch)
                        escaped = false
                        i++
                    } else if (ch == '\\') {
                        escaped = true
                        i++
                    } else if (ch == quote) {
                        i++
                        break
                    } else {
                        sb.append(ch)
                        i++
                    }
                }
                value = sb.toString()
            } else {
                val valStart = i
                while (i < len && !input[i].isWhitespace()) {
                    i++
                }
                value = input.substring(valStart, i)
            }

            if (key.isNotEmpty()) {
                attrs[key] = value
            }
        }
        return attrs
    }

    private fun isTruthyFlag(raw: String?): Boolean {
        val normalized = raw?.trim()?.lowercase() ?: return false
        return normalized == "1" || normalized == "true" || normalized == "yes"
    }

    companion object {
        private val ADULT_LOCKED_KEYS = listOf(
            "censored",
            "adult",
            "is_adult",
            "is-adult",
            "isadult",
            "locked",
            "is_locked",
            "is-locked",
            "islocked"
        )
        private val PIPE_HEADER_KEY_REGEX = Regex("^[A-Za-z][A-Za-z0-9-]*$")
        private val PIPE_HEADER_DELIM_REGEX = Regex("&([A-Za-z][A-Za-z0-9-]*)[ \\t]*=")
        private val TITLE_CASE_ONLY_HTTP_HEADERS = setOf("host", "accept", "range")
        private val KNOWN_HTTP_HEADERS = setOf(
            "referer",
            "referrer",
            "origin",
            "cookie",
            "authorization",
            "user-agent",
            "accept-language",
            "accept-encoding",
            "accept-charset",
            "cache-control",
            "content-type",
            "content-length",
            "if-modified-since",
            "if-none-match",
            "if-match",
            "if-range",
            "if-unmodified-since",
            "proxy-authorization",
            "upgrade-insecure-requests",
            "sec-fetch-site",
            "sec-fetch-mode",
            "sec-fetch-dest",
            "sec-fetch-user",
            "sec-ch-ua",
            "sec-ch-ua-mobile",
            "sec-ch-ua-platform",
            "true-client-ip",
            "cf-connecting-ip"
        )
        private val SUPPORTED_SCHEMES = listOf(
            "http://",
            "https://",
            "rtsp://",
            "rtmp://",
            "udp://",
            "rtp://"
        )
    }
}
