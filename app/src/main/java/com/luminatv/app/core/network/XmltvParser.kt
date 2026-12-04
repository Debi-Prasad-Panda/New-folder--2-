package com.luminatv.app.core.network

import android.util.Xml
import com.luminatv.app.core.model.RawEpgProgram
import java.io.InputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Singleton
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

@Singleton
class XmltvParser(
    private val pullParserProvider: () -> XmlPullParser
) {
    @Inject
    constructor() : this({ Xml.newPullParser() })

    fun parse(inputStream: InputStream): List<RawEpgProgram> {
        val programs = ArrayList<RawEpgProgram>()
        val parser = pullParserProvider()
        try {
            runCatching {
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            }
            parser.setInput(inputStream, null)

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) {
                    when (parser.name.lowercase()) {
                        "channel" -> skipElement(parser)
                        "programme" -> parseProgramme(parser)?.let { programs.add(it) }
                    }
                }
                eventType = parser.next()
            }
        } catch (e: XmlPullParserException) {
            throw PlaylistParseException("Malformed XMLTV EPG payload", e)
        }
        return programs
    }

    private fun parseProgramme(parser: XmlPullParser): RawEpgProgram? {
        val channelId = parser.getAttributeValue(null, "channel")?.trim().orEmpty()
        val startAttr = parser.getAttributeValue(null, "start")
        val stopAttr = parser.getAttributeValue(null, "stop")

        var primaryTitle: String? = null
        var englishTitle: String? = null
        var description: String? = null
        var category: String? = null
        var iconUrl: String? = null

        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    when (parser.name.lowercase()) {
                        "title" -> {
                            val lang = parser.getAttributeValue(null, "lang")?.trim()
                            val text = readElementText(parser).trim()
                            if (text.isNotEmpty()) {
                                if (primaryTitle == null) primaryTitle = text
                                if (englishTitle == null && isEnglishLang(lang)) {
                                    englishTitle = text
                                }
                            }
                        }

                        "desc" -> {
                            val text = readElementText(parser).trim()
                            if (description == null && text.isNotEmpty()) {
                                description = text
                            }
                        }

                        "category" -> {
                            val text = readElementText(parser).trim()
                            if (category == null && text.isNotEmpty()) {
                                category = text
                            }
                        }

                        "icon" -> {
                            val src = parser.getAttributeValue(null, "src")?.trim()
                            if (iconUrl == null && !src.isNullOrEmpty()) {
                                iconUrl = src
                            }
                            skipElement(parser)
                        }

                        else -> {
                            skipElement(parser)
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    depth--
                }

                XmlPullParser.END_DOCUMENT -> {
                    depth = 0
                }
            }
        }

        val resolvedTitle = englishTitle ?: primaryTitle
        val startEpochMs = parseXmltvTimestamp(startAttr)
        val endEpochMs = parseXmltvTimestamp(stopAttr)

        if (channelId.isEmpty() ||
            resolvedTitle.isNullOrBlank() ||
            startEpochMs == null ||
            endEpochMs == null ||
            endEpochMs <= startEpochMs
        ) {
            return null
        }

        return RawEpgProgram(
            epgChannelId = channelId,
            title = resolvedTitle,
            description = description,
            category = category,
            startTimeEpochMs = startEpochMs,
            endTimeEpochMs = endEpochMs,
            iconUrl = iconUrl
        )
    }

    private fun isEnglishLang(lang: String?): Boolean {
        val primary = lang?.trim()
            ?.substringBefore('-')
            ?.substringBefore('_')
            ?.lowercase()
            ?: return false
        return primary == "en" || primary == "eng"
    }

    private fun readElementText(parser: XmlPullParser): String {
        val sb = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> {
                    sb.append(parser.text ?: "")
                }

                XmlPullParser.START_TAG -> {
                    depth++
                }

                XmlPullParser.END_TAG -> {
                    depth--
                }

                XmlPullParser.END_DOCUMENT -> {
                    break
                }
            }
        }
        return sb.toString()
    }

    private fun skipElement(parser: XmlPullParser) {
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }
    }

    companion object {
        private val COMPACT_XMLTV_REGEX = Regex(
            pattern = "^(\\d{12}|\\d{14})(?:\\.\\d+)?(?:\\s*(Z|z|[+-]\\d{2}:?\\d{2}))?$"
        )
        private val COMPACT_14_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
        private val COMPACT_12_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmm")

        fun parseXmltvTimestamp(raw: String?): Long? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return null

            if (trimmed.contains('T') || trimmed.contains('-')) {
                try {
                    return Instant.parse(trimmed).toEpochMilli()
                } catch (_: DateTimeParseException) {
                    // Fall through to OffsetDateTime
                }
                try {
                    return OffsetDateTime.parse(trimmed).toInstant().toEpochMilli()
                } catch (_: DateTimeParseException) {
                    // Fall through to compact XMLTV
                }
            }

            val match = COMPACT_XMLTV_REGEX.matchEntire(trimmed) ?: return null
            val digits = match.groupValues[1]
            val offsetPart = match.groupValues[2].trim()

            return try {
                val localDateTime = when (digits.length) {
                    14 -> LocalDateTime.parse(digits, COMPACT_14_FORMATTER)
                    12 -> LocalDateTime.parse(digits, COMPACT_12_FORMATTER)
                    else -> return null
                }
                val zoneOffset = when {
                    offsetPart.isEmpty() || offsetPart.equals("Z", ignoreCase = true) -> ZoneOffset.UTC
                    offsetPart.length == 5 -> {
                        val normalized = "${offsetPart.substring(0, 3)}:${offsetPart.substring(3, 5)}"
                        ZoneOffset.of(normalized)
                    }
                    else -> ZoneOffset.of(offsetPart)
                }
                localDateTime.toInstant(zoneOffset).toEpochMilli()
            } catch (_: Exception) {
                null
            }
        }
    }
}
