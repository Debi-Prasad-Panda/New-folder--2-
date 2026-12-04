package com.luminatv.app.core.network

import com.luminatv.app.core.model.JsonFieldMapping
import com.luminatv.app.core.model.RawChannel
import com.luminatv.app.core.model.RawEpgProgram
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull

data class RestJsonParseResult(
    val channels: List<RawChannel>,
    val discoveredEpgUrl: String? = null
)

@Singleton
class RestJsonParser @Inject constructor(
    private val json: Json
) {

    fun parseChannels(
        inputStream: InputStream,
        mapping: JsonFieldMapping = JsonFieldMapping()
    ): RestJsonParseResult {
        val text = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        return parseChannels(text, mapping)
    }

    fun parseChannels(
        jsonText: String,
        mapping: JsonFieldMapping = JsonFieldMapping()
    ): RestJsonParseResult {
        val root = parseRootElement(jsonText)
        val discoveredEpgUrl = (root as? JsonObject)?.let { extractDiscoveredEpgUrl(it) }
        val itemsArray = locateItemsArray(root, mapping.itemsKey)

        val channels = ArrayList<RawChannel>(itemsArray.size)
        for (element in itemsArray) {
            val obj = element as? JsonObject ?: continue
            val name = extractString(obj, mapping.nameField) ?: continue
            val streamUrl = extractString(obj, mapping.streamUrlField) ?: continue

            val externalId = extractString(obj, mapping.idField)
            val logoUrl = extractString(obj, mapping.logoField)
            val category = extractStringOrJoinedArray(obj, mapping.categoryField, separator = ", ")
            val countryHint = extractString(obj, mapping.countryField)
            val languageHint = extractStringOrJoinedArray(obj, mapping.languageField, separator = ",")
            val qualityHint = extractString(obj, mapping.qualityField)
            val epgChannelId = extractString(obj, mapping.epgIdField)
            val channelNumber = extractInt(obj, mapping.channelNumberField)
                ?: if (mapping.channelNumberField.trim() == "number") extractInt(obj, "channel_number") else null
            val httpHeaders = extractHeadersMap(obj, mapping.headersField)
            val backupUrls = extractStringList(obj, mapping.backupUrlsField)
            val isAdult = extractBooleanFlag(obj, ADULT_KEYS)

            channels.add(
                RawChannel(
                    externalId = externalId,
                    name = name,
                    streamUrl = streamUrl,
                    backupUrls = backupUrls,
                    channelNumber = channelNumber,
                    logoUrl = logoUrl,
                    category = category,
                    countryHint = countryHint,
                    languageHint = languageHint,
                    qualityHint = qualityHint,
                    epgChannelId = epgChannelId,
                    httpHeaders = httpHeaders,
                    isAdultOrLocked = isAdult
                )
            )
        }

        return RestJsonParseResult(
            channels = channels,
            discoveredEpgUrl = discoveredEpgUrl
        )
    }

    fun parseEpgJson(inputStream: InputStream): List<RawEpgProgram> {
        val text = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        return parseEpgJson(text)
    }

    fun parseEpgJson(jsonText: String): List<RawEpgProgram> {
        val root = parseRootElement(jsonText)
        val array = when (root) {
            is JsonArray -> root
            is JsonObject -> {
                locateCandidateArray(root, EPG_ENVELOPE_KEYS)
                    ?: throw PlaylistParseException("Unable to locate EPG program array in JSON response")
            }
            else -> throw PlaylistParseException("Unexpected JSON type for EPG payload")
        }

        val programs = ArrayList<RawEpgProgram>(array.size)
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            val channelId = firstNonBlankString(obj, EPG_CHANNEL_KEYS) ?: continue
            val title = firstNonBlankString(obj, listOf("title", "name", "program_title")) ?: continue
            val startEpochMs = firstTimestamp(
                obj,
                listOf("start_utc_ms", "start_epoch_ms", "start_ms", "start_timestamp", "start_iso", "start", "start_time")
            ) ?: continue
            val endEpochMs = firstTimestamp(
                obj,
                listOf("end_utc_ms", "end_epoch_ms", "end_ms", "stop_timestamp", "end_iso", "stop", "end", "end_time")
            ) ?: continue
            if (endEpochMs <= startEpochMs) continue

            programs.add(
                RawEpgProgram(
                    epgChannelId = channelId,
                    title = title,
                    description = firstNonBlankString(obj, listOf("description", "desc", "summary")),
                    category = firstNonBlankString(obj, listOf("category", "genre")),
                    startTimeEpochMs = startEpochMs,
                    endTimeEpochMs = endEpochMs,
                    iconUrl = firstNonBlankString(obj, listOf("icon_url", "iconUrl", "icon", "poster"))
                )
            )
        }
        return programs
    }

    fun parseShortEpgJson(
        jsonText: String,
        fallbackChannelId: String? = null
    ): List<RawEpgProgram> {
        val root = parseRootElement(jsonText)
        val array = when (root) {
            is JsonArray -> root
            is JsonObject -> {
                locateCandidateArray(root, listOf("epg_listings", "listings", "programs", "data", "items"))
                    ?: emptyJsonArray()
            }
            else -> emptyJsonArray()
        }

        val programs = ArrayList<RawEpgProgram>(array.size)
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            val channelId = firstNonBlankString(obj, EPG_CHANNEL_KEYS)
                ?: fallbackChannelId?.trim()?.takeIf { it.isNotEmpty() }
                ?: continue

            val rawTitle = firstNonBlankString(obj, listOf("title")) ?: continue
            val title = decodeBase64OrPlain(rawTitle)
            if (title.isBlank()) continue

            val rawDesc = firstNonBlankString(obj, listOf("description", "desc"))
            val description = rawDesc?.let { decodeBase64OrPlain(it) }?.takeIf { it.isNotBlank() }

            val startEpochMs = firstTimestamp(obj, listOf("start_timestamp", "start_epoch_ms", "start"))
                ?: continue
            val endEpochMs = firstTimestamp(obj, listOf("stop_timestamp", "end_timestamp", "end_epoch_ms", "end", "stop"))
                ?: continue
            if (endEpochMs <= startEpochMs) continue

            programs.add(
                RawEpgProgram(
                    epgChannelId = channelId,
                    title = title,
                    description = description,
                    category = firstNonBlankString(obj, listOf("category")),
                    startTimeEpochMs = startEpochMs,
                    endTimeEpochMs = endEpochMs,
                    iconUrl = firstNonBlankString(obj, listOf("icon_url", "icon"))
                )
            )
        }
        return programs
    }

    private fun parseRootElement(jsonText: String): JsonElement {
        val trimmed = jsonText.trimStart('\uFEFF').trim()
        if (trimmed.isEmpty()) {
            throw PlaylistParseException("JSON payload is empty")
        }
        return try {
            json.parseToJsonElement(trimmed)
        } catch (e: SerializationException) {
            throw PlaylistParseException("Invalid JSON payload", e)
        } catch (e: IllegalArgumentException) {
            throw PlaylistParseException("Malformed JSON payload", e)
        }
    }

    private fun locateItemsArray(root: JsonElement, itemsKey: String?): JsonArray {
        if (!itemsKey.isNullOrBlank()) {
            val obj = root as? JsonObject
                ?: throw PlaylistParseException("Expected JSON object to resolve itemsKey '$itemsKey'")
            val target = resolveElement(obj, itemsKey.trim())
            return target as? JsonArray
                ?: throw PlaylistParseException("Field '$itemsKey' was not a JSON array")
        }

        if (root is JsonArray) return root
        if (root is JsonObject) {
            locateCandidateArray(root, CHANNEL_ENVELOPE_KEYS)?.let { return it }
            val nestedData = root["data"] as? JsonObject
            if (nestedData != null) {
                locateCandidateArray(nestedData, CHANNEL_ENVELOPE_KEYS)?.let { return it }
            }
        }
        throw PlaylistParseException("Unable to locate channel array in JSON response")
    }

    private fun locateCandidateArray(obj: JsonObject, keys: List<String>): JsonArray? {
        for (key in keys) {
            val candidate = obj[key]
            if (candidate is JsonArray) return candidate
        }
        return null
    }

    private fun extractDiscoveredEpgUrl(root: JsonObject): String? {
        return firstNonBlankString(root, listOf("epg_url", "xmltv_url", "epgUrl", "xmltvUrl"))
            ?: (root["meta"] as? JsonObject)?.let {
                firstNonBlankString(it, listOf("epg_url", "xmltv_url", "epgUrl", "xmltvUrl"))
            }
    }

    private fun resolveElement(obj: JsonObject, fieldPath: String): JsonElement? {
        val trimmed = fieldPath.trim()
        if (trimmed.isEmpty()) return null
        obj[trimmed]?.let { return it }

        if (!trimmed.contains('.')) return null
        var current: JsonElement = obj
        for (segment in trimmed.split('.')) {
            val clean = segment.trim()
            if (clean.isEmpty()) return null
            current = (current as? JsonObject)?.get(clean) ?: return null
        }
        return current
    }

    private fun extractString(obj: JsonObject, fieldPath: String): String? {
        val element = resolveElement(obj, fieldPath) ?: return null
        return asNonBlankString(element)
    }

    private fun extractStringOrJoinedArray(
        obj: JsonObject,
        fieldPath: String,
        separator: String
    ): String? {
        val element = resolveElement(obj, fieldPath) ?: return null
        return when (element) {
            is JsonArray -> {
                val joined = element.mapNotNull { asNonBlankString(it) }.joinToString(separator)
                joined.ifEmpty { null }
            }
            else -> asNonBlankString(element)
        }
    }

    private fun extractInt(obj: JsonObject, fieldPath: String): Int? {
        val text = extractString(obj, fieldPath) ?: return null
        return text.toIntOrNull()
    }

    private fun extractHeadersMap(obj: JsonObject, fieldPath: String): Map<String, String> {
        val element = resolveElement(obj, fieldPath) as? JsonObject ?: return emptyMap()
        if (element.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>(element.size)
        element.forEach { (key, value) ->
            val cleanKey = key.trim()
            val cleanValue = asNonBlankString(value)
            if (cleanKey.isNotEmpty() && cleanValue != null) {
                result[cleanKey] = cleanValue
            }
        }
        return result
    }

    private fun extractStringList(obj: JsonObject, fieldPath: String): List<String> {
        val element = resolveElement(obj, fieldPath) ?: return emptyList()
        return when (element) {
            is JsonArray -> element.mapNotNull { asNonBlankString(it) }
            is JsonPrimitive -> {
                val single = asNonBlankString(element) ?: return emptyList()
                single.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            }
            else -> emptyList()
        }
    }

    private fun extractBooleanFlag(obj: JsonObject, keys: List<String>): Boolean {
        for (key in keys) {
            val element = obj[key] as? JsonPrimitive ?: continue
            if (element is JsonNull) continue
            val bool = element.booleanOrNull
            if (bool == true) return true
            if (bool == false) continue
            val text = element.content.trim().lowercase()
            if (text == "1" || text == "true" || text == "yes") return true
        }
        return false
    }

    private fun firstNonBlankString(obj: JsonObject, keys: List<String>): String? {
        for (key in keys) {
            val str = asNonBlankString(obj[key])
            if (str != null) return str
        }
        return null
    }

    private fun firstTimestamp(obj: JsonObject, keys: List<String>): Long? {
        for (key in keys) {
            val element = obj[key] as? JsonPrimitive ?: continue
            if (element is JsonNull) continue
            if (!element.isString) {
                element.longOrNull?.let { num ->
                    return normalizeNumericEpoch(num)
                }
            }
            val text = element.content.trim()
            if (text.isEmpty()) continue
            text.toLongOrNull()?.let { num ->
                return normalizeNumericEpoch(num)
            }
            parseStringTimestamp(text)?.let { return it }
        }
        return null
    }

    private fun normalizeNumericEpoch(value: Long): Long? {
        if (value <= 0L) return null
        return if (value < 10_000_000_000L) value * 1000L else value
    }

    private fun parseStringTimestamp(raw: String): Long? {
        XmltvParser.parseXmltvTimestamp(raw)?.let { return it }
        try {
            return Instant.parse(raw).toEpochMilli()
        } catch (_: DateTimeParseException) {
            // Try next format
        }
        try {
            return OffsetDateTime.parse(raw).toInstant().toEpochMilli()
        } catch (_: DateTimeParseException) {
            // Try SQL-style UTC timestamp
        }
        return try {
            LocalDateTime.parse(raw, SPACE_DATE_TIME_FORMATTER).toInstant(ZoneOffset.UTC).toEpochMilli()
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private fun decodeBase64OrPlain(value: String): String {
        val trimmed = value.trim()
        if (trimmed.isEmpty() || trimmed.length % 4 != 0 || !BASE64_REGEX.matches(trimmed)) {
            return trimmed
        }
        val hasPadding = trimmed.endsWith('=')
        // Unpadded 4-character alphanumeric tokens (e.g. "Sita", "Star", "Kids", "MDEy")
        // are indistinguishable from short plain-text words when decoded speculatively.
        if (!hasPadding && trimmed.length < 8) {
            return trimmed
        }
        return try {
            val decodedBytes = Base64.getDecoder().decode(trimmed)
            if (decodedBytes.isEmpty()) return trimmed
            // Enforce RFC 4648 §3.5 canonical padding bits so non-canonical strings (e.g. "TV==")
            // are rejected as plain text rather than silently decoded.
            if (Base64.getEncoder().encodeToString(decodedBytes) != trimmed) {
                return trimmed
            }
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val decoded = decoder.decode(ByteBuffer.wrap(decodedBytes)).toString()
            if (!isPlausibleDecodedText(decoded, hasPadding, trimmed)) {
                trimmed
            } else {
                decoded.trim()
            }
        } catch (_: Exception) {
            trimmed
        }
    }

    private fun isPlausibleDecodedText(
        decoded: String,
        hasPadding: Boolean,
        encodedInput: String
    ): Boolean {
        if (decoded.isBlank()) return false
        if (!hasPadding) {
            val firstCp = decoded.codePointAt(0)
            val lastCp = decoded.codePointBefore(decoded.length)
            if (Character.isWhitespace(firstCp) || Character.isWhitespace(lastCp)) {
                return false
            }
        }

        var hasWhitespace = false
        var hasNonAsciiLetter = false
        var letterCount = 0
        var digitCount = 0
        var lastBaseScript: Character.UnicodeScript? = null
        var curNonLatinScript: Character.UnicodeScript? = null
        var curNonLatinRun = 0
        var curNonLatinBaseCount = 0
        val nonLatinRunLengths = ArrayList<Int>(4)
        val nonLatinBaseRunLengths = ArrayList<Int>(4)

        fun flushNonLatinRun() {
            if (curNonLatinRun > 0) {
                nonLatinRunLengths.add(curNonLatinRun)
                nonLatinBaseRunLengths.add(curNonLatinBaseCount)
                curNonLatinRun = 0
                curNonLatinBaseCount = 0
                curNonLatinScript = null
            }
        }

        var i = 0
        while (i < decoded.length) {
            val cp = decoded.codePointAt(i)
            i += Character.charCount(cp)

            if (cp == 0xFFFD) return false
            val type = Character.getType(cp)
            if (type == Character.UNASSIGNED.toInt() ||
                type == Character.PRIVATE_USE.toInt() ||
                type == Character.SURROGATE.toInt()
            ) {
                return false
            }

            if (Character.isISOControl(cp)) {
                if (cp == '\n'.code || cp == '\r'.code || (hasPadding && cp == '\t'.code)) {
                    hasWhitespace = true
                    lastBaseScript = null
                    flushNonLatinRun()
                    continue
                }
                return false
            }

            if (type == Character.FORMAT.toInt()) {
                if (!hasPadding && cp != 0x200C && cp != 0x200D) return false
                continue
            }

            if (cp == ' '.code) {
                hasWhitespace = true
                lastBaseScript = null
                flushNonLatinRun()
                continue
            }

            if (Character.isWhitespace(cp)) {
                if (!hasPadding) return false
                hasWhitespace = true
                lastBaseScript = null
                flushNonLatinRun()
                continue
            }

            val script = Character.UnicodeScript.of(cp)
            if (type == Character.NON_SPACING_MARK.toInt() ||
                type == Character.COMBINING_SPACING_MARK.toInt() ||
                type == Character.ENCLOSING_MARK.toInt()
            ) {
                val baseScript = lastBaseScript ?: return false
                if (script != Character.UnicodeScript.INHERITED && script != baseScript) {
                    return false
                }
                if (baseScript != Character.UnicodeScript.LATIN &&
                    baseScript != Character.UnicodeScript.COMMON &&
                    baseScript != Character.UnicodeScript.INHERITED &&
                    curNonLatinScript != null
                ) {
                    curNonLatinRun++
                }
                continue
            }

            if (Character.isLetter(cp)) {
                if (!hasPadding && script == Character.UnicodeScript.LATIN && cp > 0x007F) {
                    val isAllowedLatin = (cp in 0x00C0..0x00FF && cp != 0x00D7 && cp != 0x00F7) ||
                        cp in 0x0100..0x017F
                    if (!isAllowedLatin) return false
                }
                letterCount++
                if (cp > 0x007F) {
                    hasNonAsciiLetter = true
                }
                if (!hasPadding) {
                    if (cp > 0x007F && script != Character.UnicodeScript.LATIN) {
                        if (script == curNonLatinScript) {
                            curNonLatinRun++
                            curNonLatinBaseCount++
                        } else {
                            flushNonLatinRun()
                            curNonLatinScript = script
                            curNonLatinRun = 1
                            curNonLatinBaseCount = 1
                        }
                    } else {
                        flushNonLatinRun()
                    }
                }
                lastBaseScript = script
            } else if (Character.isDigit(cp)) {
                digitCount++
                if (!hasPadding && cp > 0x007F) {
                    if (curNonLatinScript != null && script == curNonLatinScript) {
                        curNonLatinRun++
                        curNonLatinBaseCount++
                    } else {
                        return false
                    }
                } else {
                    flushNonLatinRun()
                }
                lastBaseScript = null
            } else {
                lastBaseScript = null
                flushNonLatinRun()
                if (!hasPadding && cp > 0x007F && cp !in ALLOWED_UNPADDED_UNICODE_SYMBOLS) {
                    return false
                }
            }
        }
        flushNonLatinRun()

        if (hasPadding) {
            return letterCount > 0 || digitCount > 0
        }

        if (nonLatinRunLengths.any { it < 2 }) {
            return false
        }
        if (hasUnbalancedDelimiters(decoded)) {
            return false
        }

        if (hasWhitespace) {
            return isPlausibleMultiTokenWhitespaceText(decoded)
        }
        if (nonLatinRunLengths.isNotEmpty()) {
            return isPlausibleNonLatinSingleToken(decoded, nonLatinBaseRunLengths)
        }
        if (hasNonAsciiLetter) {
            return isPlausibleAccentedLatinSingleToken(decoded)
        }
        return isPlausibleSingleAsciiToken(encodedInput, decoded)
    }

    private fun hasUnbalancedDelimiters(decoded: String): Boolean {
        if (decoded.count { it == '"' } % 2 != 0) return true
        if (decoded.count { it == '\'' } % 2 != 0 &&
            (decoded.startsWith('\'') || decoded.endsWith('\''))
        ) {
            return true
        }
        var parenDepth = 0
        var bracketDepth = 0
        for (ch in decoded) {
            when (ch) {
                '(' -> parenDepth++
                ')' -> {
                    parenDepth--
                    if (parenDepth < 0) return true
                }
                '[' -> bracketDepth++
                ']' -> {
                    bracketDepth--
                    if (bracketDepth < 0) return true
                }
            }
        }
        return parenDepth != 0 || bracketDepth != 0
    }

    private fun isPlausibleMultiTokenWhitespaceText(decoded: String): Boolean {
        val tokens = decoded.split(WHITESPACE_SPLIT_REGEX)
        if (tokens.isEmpty() || tokens.any { it.isEmpty() }) return false

        var hasStrongWord = false
        for (idx in tokens.indices) {
            val tok = tokens[idx]
            if (tok in STANDALONE_SEPARATOR_TOKENS) {
                if (idx == 0 || idx == tokens.lastIndex) return false
                continue
            }

            var start = 0
            var end = tok.length
            while (start < end && tok[start] in MULTI_TOKEN_LEADING_WRAPPERS) start++
            while (end > start && tok[end - 1] in MULTI_TOKEN_TRAILING_WRAPPERS) end--
            if (start >= end) return false

            val core = tok.substring(start, end)
            val firstCp = core.codePointAt(0)
            val lastCp = core.codePointBefore(core.length)
            if (!(Character.isLetterOrDigit(firstCp) || firstCp > 0x007F)) return false
            if (!(Character.isLetterOrDigit(lastCp) || lastCp > 0x007F)) return false

            var hasLetter = false
            var allLettersAscii = true
            var purelyAlphabetic = true
            var cIdx = 0
            while (cIdx < core.length) {
                val cp = core.codePointAt(cIdx)
                cIdx += Character.charCount(cp)
                val isAlnum = Character.isLetterOrDigit(cp)
                if (!isAlnum && cp <= 0x007F && cp !in CORE_ALLOWED_ASCII_PUNCT) {
                    return false
                }
                if (Character.isLetter(cp)) {
                    hasLetter = true
                    if (cp > 0x007F) {
                        allLettersAscii = false
                    }
                } else {
                    val t = Character.getType(cp)
                    val isMark = t == Character.NON_SPACING_MARK.toInt() ||
                        t == Character.COMBINING_SPACING_MARK.toInt() ||
                        t == Character.ENCLOSING_MARK.toInt()
                    if (!isMark) {
                        purelyAlphabetic = false
                    }
                }
            }

            if (hasLetter) {
                if (allLettersAscii && purelyAlphabetic) {
                    if (core.length == 1 && core[0].isLowerCase() && core != "a") {
                        return false
                    }
                    if (LOWER_TO_UPPER_HUMP_REGEX.matches(core)) {
                        return false
                    }
                    val allUpper = core.all { it.isUpperCase() }
                    val hasVowel = core.any { it.code in ASCII_VOWEL_CODEPOINTS }
                    if (!allUpper && core.length >= 3 && !hasVowel) {
                        return false
                    }
                    if (core.length >= 2 && (hasVowel || allUpper)) {
                        hasStrongWord = true
                    }
                } else {
                    hasStrongWord = true
                }
            }
        }
        return hasStrongWord
    }

    private fun isPlausibleAsciiLetterRun(run: String): Boolean {
        if (run.isEmpty()) return false
        if (LOWER_TO_UPPER_HUMP_REGEX.matches(run)) return false
        val pieces = SEGMENT_PIECE_REGEX.findAll(run).map { it.value }.toList()
        if (pieces.isEmpty() || pieces.joinToString("") != run) return false

        for (pIdx in pieces.indices) {
            val piece = pieces[pIdx]
            val isAllUpper = piece.all { it.isUpperCase() }
            if (isAllUpper) {
                if (piece.length < 2) return false
            } else {
                if (pIdx > 0 && piece.all { it.isLowerCase() }) return false
                if (piece.none { it.code in ASCII_VOWEL_CODEPOINTS }) return false
            }
        }
        return true
    }

    private fun isPlausibleNonLatinSingleToken(
        decoded: String,
        nonLatinBaseRunLengths: List<Int>
    ): Boolean {
        var hasAsciiLetter = false
        var hasStrongAsciiRun = false
        val asciiRun = StringBuilder()

        fun flushAsciiRun(): Boolean {
            if (asciiRun.isEmpty()) return true
            val run = asciiRun.toString()
            asciiRun.setLength(0)
            if (!isPlausibleAsciiLetterRun(run)) return false
            hasAsciiLetter = true
            if (run.length >= 3 || run.all { it.isUpperCase() }) {
                hasStrongAsciiRun = true
            }
            return true
        }

        var i = 0
        while (i < decoded.length) {
            val cp = decoded.codePointAt(i)
            i += Character.charCount(cp)
            if (cp <= 0x007F && !Character.isLetterOrDigit(cp) && cp !in NON_LATIN_ASCII_PUNCT) {
                return false
            }
            if ((cp in 'A'.code..'Z'.code) || (cp in 'a'.code..'z'.code)) {
                asciiRun.append(cp.toChar())
            } else if (!flushAsciiRun()) {
                return false
            }
        }
        if (!flushAsciiRun()) return false

        if (hasAsciiLetter && nonLatinBaseRunLengths.any { it < 2 } && !hasStrongAsciiRun) {
            return false
        }
        return true
    }

    private fun isPlausibleAccentedLatinSingleToken(decoded: String): Boolean {
        var hasLetter = false
        var i = 0
        while (i < decoded.length) {
            val cp = decoded.codePointAt(i)
            i += Character.charCount(cp)
            val type = Character.getType(cp)
            val isMark = type == Character.NON_SPACING_MARK.toInt() ||
                type == Character.COMBINING_SPACING_MARK.toInt() ||
                type == Character.ENCLOSING_MARK.toInt()
            if (Character.isLetter(cp)) {
                hasLetter = true
            } else if (!Character.isDigit(cp) && !isMark && cp !in LATIN_SINGLE_TOKEN_PUNCT) {
                return false
            }
        }
        if (!hasLetter) return false

        var s = decoded
        while (s.isNotEmpty() && (s.last() == '!' || s.last() == '?')) {
            s = s.dropLast(1)
        }
        if (s.isEmpty()) return false

        val firstCp = s.codePointAt(0)
        if (!Character.isLetterOrDigit(firstCp)) return false

        val lastCp = s.codePointBefore(s.length)
        val lastType = Character.getType(lastCp)
        val lastIsMark = lastType == Character.NON_SPACING_MARK.toInt() ||
            lastType == Character.COMBINING_SPACING_MARK.toInt() ||
            lastType == Character.ENCLOSING_MARK.toInt()
        if (!Character.isLetterOrDigit(lastCp) && !lastIsMark) return false

        if ('+' in s) {
            val plusParts = s.split('+')
            if (plusParts.any { it.isEmpty() }) return false
            for (k in 1 until plusParts.size) {
                val part = plusParts[k]
                val isAllDigits = part.all { it.isDigit() }
                val isLongUpperVowelWord = part.length >= 3 &&
                    Character.isUpperCase(part.codePointAt(0)) &&
                    hasLatinVowel(part)
                if (!isAllDigits && !isLongUpperVowelWord) {
                    return false
                }
            }
        }

        val currentRun = ArrayList<Int>()
        var idx = 0
        while (idx < s.length) {
            val cp = s.codePointAt(idx)
            idx += Character.charCount(cp)
            val type = Character.getType(cp)
            val isMark = type == Character.NON_SPACING_MARK.toInt() ||
                type == Character.COMBINING_SPACING_MARK.toInt() ||
                type == Character.ENCLOSING_MARK.toInt()
            if (Character.isLetter(cp)) {
                currentRun.add(cp)
            } else if (!isMark && currentRun.isNotEmpty()) {
                if (!isPlausibleLatinLetterRun(currentRun)) return false
                currentRun.clear()
            }
        }
        if (currentRun.isNotEmpty() && !isPlausibleLatinLetterRun(currentRun)) {
            return false
        }
        return true
    }

    private fun hasLatinVowel(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (cp in LATIN_VOWEL_CODEPOINTS) return true
        }
        return false
    }

    private fun isPlausibleLatinLetterRun(cps: List<Int>): Boolean {
        if (cps.isEmpty()) return false
        if (Character.isLowerCase(cps[0]) && cps.any { Character.isUpperCase(it) }) {
            return false
        }

        var idx = 0
        var pieceIdx = 0
        while (idx < cps.size) {
            val cp = cps[idx]
            if (Character.isLowerCase(cp)) {
                if (pieceIdx > 0) return false
                val start = idx
                while (idx < cps.size && Character.isLowerCase(cps[idx])) {
                    idx++
                }
                if ((start until idx).none { cps[it] in LATIN_VOWEL_CODEPOINTS }) {
                    return false
                }
                pieceIdx++
            } else if (Character.isUpperCase(cp)) {
                var uEnd = idx
                while (uEnd < cps.size && Character.isUpperCase(cps[uEnd])) {
                    uEnd++
                }
                val uLen = uEnd - idx
                if (uEnd < cps.size && Character.isLowerCase(cps[uEnd])) {
                    if (uLen >= 2) {
                        if (uLen - 1 < 2) return false
                        pieceIdx++
                    }
                    val pieceStart = uEnd - 1
                    var lEnd = uEnd
                    while (lEnd < cps.size && Character.isLowerCase(cps[lEnd])) {
                        lEnd++
                    }
                    if ((pieceStart until lEnd).none { cps[it] in LATIN_VOWEL_CODEPOINTS }) {
                        return false
                    }
                    idx = lEnd
                    pieceIdx++
                } else {
                    if (uLen < 2) return false
                    idx = uEnd
                    pieceIdx++
                }
            } else {
                if (pieceIdx > 0) return false
                if (cp !in LATIN_VOWEL_CODEPOINTS) return false
                idx++
                pieceIdx++
            }
        }
        return true
    }

    private fun isPlausibleSingleAsciiToken(encodedInput: String, decoded: String): Boolean {
        var i = 0
        while (i < decoded.length) {
            val cp = decoded.codePointAt(i)
            i += Character.charCount(cp)
            if (cp > 0x007F) return false
            if (!Character.isLetterOrDigit(cp) && cp !in SINGLE_ASCII_ALLOWED_PUNCT) {
                return false
            }
        }

        var s = decoded
        var trailingPlus = false
        if (s.length >= 2 && s.endsWith('+') && s[s.length - 2].isLetterOrDigit()) {
            trailingPlus = true
            s = s.dropLast(1)
        }
        while (s.isNotEmpty() && (s.last() == '!' || s.last() == '?')) {
            s = s.dropLast(1)
        }
        if (s.isEmpty()) return false
        if (s.first() in SINGLE_ASCII_BOUNDARY_FORBIDDEN || s.last() in SINGLE_ASCII_BOUNDARY_FORBIDDEN) {
            return false
        }
        if (ALL_CAPS_PLAIN_INPUT_REGEX.matches(encodedInput)) {
            return false
        }

        if ('+' in s) {
            val plusParts = s.split('+')
            if (plusParts.any { it.isEmpty() }) return false
            for (k in 1 until plusParts.size) {
                val part = plusParts[k]
                val isAllDigits = part.all { it.isDigit() }
                val isLongUpperVowelWord = part.length >= 3 &&
                    part[0].isUpperCase() &&
                    part.any { it.code in ASCII_VOWEL_CODEPOINTS }
                if (!isAllDigits && !isLongUpperVowelWord) {
                    return false
                }
            }
        }

        val segments = s.split('-', '_', ':', '/', '+')
        if (segments.any { it.isEmpty() }) return false

        var hasVowelWord = false
        for (rawSeg in segments) {
            val openIdx = rawSeg.indexOf('(')
            val seg = if (openIdx >= 0) {
                if (openIdx == 0 || !rawSeg.endsWith(')')) return false
                val inner = rawSeg.substring(openIdx + 1, rawSeg.length - 1)
                if (inner.isEmpty() || !inner.all { it.isLetterOrDigit() }) return false
                val prefix = rawSeg.substring(0, openIdx)
                if ('(' in prefix || ')' in prefix) return false
                prefix
            } else {
                if (')' in rawSeg) return false
                rawSeg
            }

            val pieces = SEGMENT_PIECE_REGEX.findAll(seg).map { it.value }.toList()
            if (pieces.isEmpty() || pieces.joinToString("") != seg) return false

            for (pIdx in pieces.indices) {
                val piece = pieces[pIdx]
                if (pIdx in 1 until pieces.lastIndex &&
                    piece[0].isDigit() &&
                    pieces[pIdx - 1].last().isLetter() &&
                    pieces[pIdx + 1].first().isLetter()
                ) {
                    return false
                }

                if (piece.all { it.isLetter() }) {
                    val isAllUpper = piece.all { it.isUpperCase() }
                    if (isAllUpper) {
                        if (piece.length < 2) return false
                    } else {
                        if (pIdx > 0 && piece.all { it.isLowerCase() }) return false
                        if (piece.none { it.code in ASCII_VOWEL_CODEPOINTS }) return false
                        hasVowelWord = true
                    }
                }
            }
        }

        return hasVowelWord ||
            UPPERCASE_ACRONYM_SINGLE_TOKEN_REGEX.matches(s) ||
            (trailingPlus && s.all { it.isUpperCase() })
    }

    private fun asNonBlankString(element: JsonElement?): String? {
        if (element !is JsonPrimitive || element is JsonNull) return null
        val trimmed = element.content.trim()
        return trimmed.ifEmpty { null }
    }

    private fun emptyJsonArray() = JsonArray(emptyList())

    companion object {
        private val CHANNEL_ENVELOPE_KEYS = listOf(
            "channels",
            "streams",
            "items",
            "results",
            "data",
            "list",
            "records"
        )
        private val EPG_ENVELOPE_KEYS = listOf(
            "programs",
            "programmes",
            "epg",
            "items",
            "results",
            "data"
        )
        private val EPG_CHANNEL_KEYS = listOf(
            "epg_id",
            "epg_channel_id",
            "channel_id",
            "channel",
            "epgChannelId"
        )
        private val ADULT_KEYS = listOf("is_adult", "adult", "censored", "locked", "is_locked", "isLocked")
        private val BASE64_REGEX = Regex("^[A-Za-z0-9+/]+={0,2}$")
        private val ASCII_VOWEL_CODEPOINTS = setOf(
            'a'.code, 'e'.code, 'i'.code, 'o'.code, 'u'.code,
            'A'.code, 'E'.code, 'I'.code, 'O'.code, 'U'.code
        )
        private val LATIN_VOWEL_CODEPOINTS: Set<Int> = buildSet {
            addAll(ASCII_VOWEL_CODEPOINTS)
            addAll(0x00C0..0x00C6) // À..Æ
            addAll(0x00C8..0x00CF) // È..Ï
            addAll(0x00D2..0x00D6) // Ò..Ö
            addAll(0x00D8..0x00DC) // Ø..Ü
            addAll(0x00E0..0x00E6) // à..æ
            addAll(0x00E8..0x00EF) // è..ï
            addAll(0x00F2..0x00F6) // ò..ö
            addAll(0x00F8..0x00FC) // ø..ü
            addAll(0x0100..0x0105) // Ā..ą
            addAll(0x0112..0x011B) // Ē..ě
            addAll(0x0128..0x0131) // Ĩ..ı
            addAll(0x014C..0x0153) // Ō..œ
            addAll(0x0168..0x0173) // Ũ..ų
        }
        private val ALLOWED_UNPADDED_UNICODE_SYMBOLS = setOf(
            0x00B0, // °
            0x20B9, // ₹
            0x20AC, // €
            0x00A3, // £
            0x00A5, // ¥
            0x2013, // –
            0x2014, // —
            0x2018, // ‘
            0x2019, // ’
            0x201C, // “
            0x201D, // ”
            0x2022, // •
            0x2026  // …
        )
        private val WHITESPACE_SPLIT_REGEX = Regex("[ \\n\\r\\t]+")
        private val STANDALONE_SEPARATOR_TOKENS = setOf("|", "-", "&", "/", "+", ":", "@", "–", "—", "•")
        private val MULTI_TOKEN_LEADING_WRAPPERS = setOf(
            '$', '₹', '€', '£', '¥', '#', '@', '(', '[', '"', '\'', '‘', '“'
        )
        private val MULTI_TOKEN_TRAILING_WRAPPERS = setOf(
            '!', '?', '.', ':', ',', ';', ')', ']', '"', '%', '+', '\'', '’', '”'
        )
        private val CORE_ALLOWED_ASCII_PUNCT = setOf(
            '-'.code, '+'.code, '/'.code, '.'.code, ':'.code, '\''.code, '@'.code, '&'.code
        )
        private val LOWER_TO_UPPER_HUMP_REGEX = Regex("^[a-z]+[A-Z].*$")
        private val NON_LATIN_ASCII_PUNCT = setOf(
            '+'.code, '-'.code, '!'.code, '?'.code, ':'.code, '('.code, ')'.code, '['.code, ']'.code
        )
        private val LATIN_SINGLE_TOKEN_PUNCT = setOf(
            '!'.code, '?'.code, '\''.code, '-'.code, '.'.code, '+'.code
        )
        private val SINGLE_ASCII_ALLOWED_PUNCT = setOf(
            '+'.code, '-'.code, '!'.code, '?'.code, '.'.code, ':'.code, '_'.code,
            '('.code, ')'.code, '['.code, ']'.code, '/'.code
        )
        private val SINGLE_ASCII_BOUNDARY_FORBIDDEN = setOf('-', '_', '.', ':', '/', '+')
        private val ALL_CAPS_PLAIN_INPUT_REGEX = Regex("^[A-Z]+[0-9]*$")
        private val SEGMENT_PIECE_REGEX = Regex("[A-Z]{2,}(?=[A-Z][a-z]|\\d|$)|[A-Z][a-z]+|[a-z]+|\\d+x\\d+|\\d+")
        private val UPPERCASE_ACRONYM_SINGLE_TOKEN_REGEX = Regex("^[A-Z]{2,}(?:-[A-Z]{2,}|-[0-9]{2,}|[0-9]+)$")
        private val SPACE_DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    }
}
