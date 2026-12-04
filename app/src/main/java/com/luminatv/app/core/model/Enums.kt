package com.luminatv.app.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM;

    companion object {
        val DEFAULT: ThemeMode = DARK
    }
}

@Serializable
enum class AuthPlacement {
    HEADER_X_API_KEY,
    BEARER_TOKEN,
    QUERY_PARAM
}

@Serializable
enum class SourceMode {
    REST_JSON,
    M3U_XMLTV,
    XTREAM_CODES
}

@Serializable
enum class LanguageCode(
    val iso1: String,
    val iso2: String,
    val displayName: String,
    val isIndianRegional: Boolean,
    val indianPriorityOrder: Int
) {
    // 14 Indian regional languages in strict priority order (1..14)
    HINDI("hi", "hin", "Hindi", true, 1),
    ENGLISH("en", "eng", "English", true, 2),
    TAMIL("ta", "tam", "Tamil", true, 3),
    TELUGU("te", "tel", "Telugu", true, 4),
    MALAYALAM("ml", "mal", "Malayalam", true, 5),
    KANNADA("kn", "kan", "Kannada", true, 6),
    BENGALI("bn", "ben", "Bengali", true, 7),
    MARATHI("mr", "mar", "Marathi", true, 8),
    PUNJABI("pa", "pan", "Punjabi", true, 9),
    GUJARATI("gu", "guj", "Gujarati", true, 10),
    ODIA("or", "ori", "Odia", true, 11),
    URDU("ur", "urd", "Urdu", true, 12),
    ASSAMESE("as", "asm", "Assamese", true, 13),
    BHOJPURI("", "bho", "Bhojpuri", true, 14),

    // Major global languages
    ARABIC("ar", "ara", "Arabic", false, Int.MAX_VALUE),
    SPANISH("es", "spa", "Spanish", false, Int.MAX_VALUE),
    FRENCH("fr", "fra", "French", false, Int.MAX_VALUE),
    GERMAN("de", "deu", "German", false, Int.MAX_VALUE),
    PORTUGUESE("pt", "por", "Portuguese", false, Int.MAX_VALUE),
    RUSSIAN("ru", "rus", "Russian", false, Int.MAX_VALUE),
    JAPANESE("ja", "jpn", "Japanese", false, Int.MAX_VALUE),
    KOREAN("ko", "kor", "Korean", false, Int.MAX_VALUE),
    CHINESE("zh", "zho", "Chinese", false, Int.MAX_VALUE),
    ITALIAN("it", "ita", "Italian", false, Int.MAX_VALUE),
    TURKISH("tr", "tur", "Turkish", false, Int.MAX_VALUE),
    PERSIAN("fa", "fas", "Persian", false, Int.MAX_VALUE),
    INDONESIAN("id", "ind", "Indonesian", false, Int.MAX_VALUE),
    MALAY("ms", "msa", "Malay", false, Int.MAX_VALUE),
    THAI("th", "tha", "Thai", false, Int.MAX_VALUE),
    VIETNAMESE("vi", "vie", "Vietnamese", false, Int.MAX_VALUE),
    NEPALI("ne", "nep", "Nepali", false, Int.MAX_VALUE),
    SINHALA("si", "sin", "Sinhala", false, Int.MAX_VALUE),
    DUTCH("nl", "nld", "Dutch", false, Int.MAX_VALUE),
    POLISH("pl", "pol", "Polish", false, Int.MAX_VALUE),
    UKRAINIAN("uk", "ukr", "Ukrainian", false, Int.MAX_VALUE),

    // Explicit fallback bucket for unclassifiable feeds
    UNSPECIFIED("", "und", "Unspecified", false, Int.MAX_VALUE);

    companion object {
        val indianRegionalLanguages: List<LanguageCode> by lazy {
            entries
                .filter { it.isIndianRegional }
                .sortedBy { it.indianPriorityOrder }
        }

        private val iso6392BAliases: Map<String, LanguageCode> = mapOf(
            "fre" to FRENCH,
            "ger" to GERMAN,
            "chi" to CHINESE,
            "per" to PERSIAN,
            "may" to MALAY,
            "dut" to DUTCH
        )

        fun fromIsoCode(code: String): LanguageCode? {
            val normalized = code.trim().lowercase()
            if (normalized.isEmpty()) return null
            iso6392BAliases[normalized]?.let { return it }
            return entries.firstOrNull { entry ->
                (entry.iso1.isNotEmpty() && entry.iso1 == normalized) ||
                    entry.iso2 == normalized
            }
        }

        fun fromStorageKey(key: String): LanguageCode {
            val normalized = key.trim()
            if (normalized.isEmpty()) return UNSPECIFIED
            return entries.firstOrNull { entry ->
                entry.name.equals(normalized, ignoreCase = true) ||
                    entry.iso2.equals(normalized, ignoreCase = true)
            } ?: UNSPECIFIED
        }
    }
}

@Serializable
enum class LanguageResolutionSource {
    EXPLICIT,
    GROUP,
    TITLE,
    NETWORK_HEURISTIC,
    USER_OVERRIDE,
    UNSPECIFIED
}

@Serializable
enum class QualityTier(
    val shortLabel: String,
    val rank: Int
) {
    UHD_4K("4K", 4),
    FHD_1080P("FHD", 3),
    HD_720P("HD", 2),
    SD("SD", 1),
    UNKNOWN("", 0)
}

@Serializable
enum class LanguageMatchMode {
    ANY,
    ONLY_PREFERRED
}

@Serializable
enum class ChannelSortOrder {
    INDIA_FIRST,
    CHANNEL_NUMBER,
    NAME_ASC,
    RECENTLY_WATCHED,
    MOST_WATCHED,
    QUALITY_DESC
}

@Serializable
enum class BufferProfile(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int
) {
    FAST_ZAP(1_500, 10_000, 500, 1_000),
    BALANCED(5_000, 25_000, 1_500, 3_000),
    ANTI_FREEZE(15_000, 50_000, 3_500, 6_000)
}

@Serializable
enum class DataSaverCap(
    val maxHeightPx: Int,
    val maxBitrateBps: Int
) {
    OFF(Int.MAX_VALUE, Int.MAX_VALUE),
    CAP_720P(720, 3_000_000),
    CAP_480P(480, 1_500_000)
}

@Serializable
enum class AspectRatioMode {
    FIT,
    FILL,
    RATIO_16_9,
    RATIO_4_3,
    STRETCH
}

@Serializable
enum class StreamHealthStatus {
    UNKNOWN,
    VERIFIED_ONLINE,
    OFFLINE
}

@Serializable
enum class SleepTimerOption(val durationMinutes: Int?) {
    OFF(null),
    MINUTES_15(15),
    MINUTES_30(30),
    MINUTES_60(60),
    END_OF_PROGRAM(null)
}

@Serializable
enum class ChannelViewMode {
    LIST,
    GRID,
    COMPACT_EPG
}

@Serializable
enum class SyncInterval(val intervalHours: Long?) {
    MANUAL(null),
    HOURS_6(6L),
    HOURS_12(12L),
    HOURS_24(24L)
}
