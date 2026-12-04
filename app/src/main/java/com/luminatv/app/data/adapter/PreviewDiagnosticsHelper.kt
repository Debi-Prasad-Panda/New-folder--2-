package com.luminatv.app.data.adapter

import com.luminatv.app.core.model.ConnectionPreview
import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.RawChannel
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PreviewDiagnosticsHelper @Inject constructor() {

    fun buildPreview(
        channels: List<RawChannel>,
        latencyMs: Long,
        hasEpg: Boolean,
        serverMessage: String? = null
    ): ConnectionPreview {
        var indiaChannelCount = 0
        val languageCounts = LinkedHashMap<LanguageCode, Int>()

        for (channel in channels) {
            val detected = detectLanguages(channel)
            for (lang in detected) {
                languageCounts[lang] = (languageCounts[lang] ?: 0) + 1
            }
            if (isIndiaChannel(channel, detected)) {
                indiaChannelCount++
            }
        }

        val orderedLanguages = languageCounts.entries
            .sortedWith(
                Comparator { a, b ->
                    val langA = a.key
                    val langB = b.key
                    when {
                        langA.isIndianRegional && !langB.isIndianRegional -> -1
                        !langA.isIndianRegional && langB.isIndianRegional -> 1
                        langA.isIndianRegional && langB.isIndianRegional ->
                            langA.indianPriorityOrder.compareTo(langB.indianPriorityOrder)
                        else -> {
                            val countCmp = b.value.compareTo(a.value)
                            if (countCmp != 0) countCmp else langA.displayName.compareTo(langB.displayName)
                        }
                    }
                }
            )
            .map { it.key }

        val isSuccess = channels.isNotEmpty()
        val resolvedMessage = when {
            !serverMessage.isNullOrBlank() -> serverMessage
            !isSuccess -> "Connected, but 0 playable channels were found"
            else -> null
        }

        return ConnectionPreview(
            isSuccess = isSuccess,
            latencyMs = latencyMs.coerceAtLeast(0L),
            totalChannels = channels.size,
            indiaChannelCount = indiaChannelCount,
            detectedLanguageCount = orderedLanguages.size,
            detectedLanguages = orderedLanguages,
            hasEpg = hasEpg,
            sampleChannelNames = channels.take(5).map { it.name },
            serverMessage = resolvedMessage
        )
    }

    private fun isIndiaChannel(
        channel: RawChannel,
        detectedLanguages: Set<LanguageCode>
    ): Boolean {
        val country = channel.countryHint?.trim()?.lowercase().orEmpty()
        if (country == "in" || country == "ind" || country == "india") {
            return true
        }
        if (detectedLanguages.any { it.isIndianRegional && it != LanguageCode.ENGLISH }) {
            return true
        }
        val combinedMeta = "${channel.category.orEmpty()} ${channel.name}".lowercase()
        return INDIA_HINT_KEYWORDS.any { keyword ->
            combinedMeta.contains(keyword)
        }
    }

    private fun detectLanguages(channel: RawChannel): Set<LanguageCode> {
        val result = LinkedHashSet<LanguageCode>()

        val hint = channel.languageHint?.trim().orEmpty()
        if (hint.isNotEmpty()) {
            for (token in hint.split(',', '/', '|', ';', '&')) {
                val clean = token.trim()
                if (clean.isEmpty()) continue
                resolveLanguageToken(clean)?.let { result.add(it) }
            }
        }

        if (result.isEmpty()) {
            val category = channel.category?.trim().orEmpty()
            if (category.isNotEmpty()) {
                extractFromText(category, result)
            }
        }

        if (result.isEmpty()) {
            extractFromText(channel.name, result)
        }

        return result
    }

    private fun extractFromText(text: String, out: MutableSet<LanguageCode>) {
        val lower = text.lowercase()
        for ((keyword, language) in KEYWORD_PATTERNS) {
            if (keyword.containsMatchIn(lower)) {
                out.add(language)
            }
        }
    }

    private fun resolveLanguageToken(token: String): LanguageCode? {
        val normalized = token.trim().lowercase()
        if (normalized.isEmpty()) return null

        val primaryTag = normalized.substringBefore('-').substringBefore('_')
        LanguageCode.fromIsoCode(primaryTag)
            ?.takeIf { it != LanguageCode.UNSPECIFIED }
            ?.let { return it }

        return TOKEN_ALIASES[normalized]
    }

    companion object {
        private val INDIA_HINT_KEYWORDS = listOf(
            "india",
            "indian",
            "bollywood",
            "tollywood",
            "kollywood",
            "mollywood",
            "sandalwood",
            "cricket",
            "ipl",
            "doordarshan",
            "dd news",
            "dd sports"
        )

        private val TOKEN_ALIASES: Map<String, LanguageCode> = buildMap {
            for (entry in LanguageCode.entries) {
                if (entry != LanguageCode.UNSPECIFIED) {
                    put(entry.displayName.lowercase(), entry)
                }
            }
            put("bangla", LanguageCode.BENGALI)
            put("panjabi", LanguageCode.PUNJABI)
            put("oriya", LanguageCode.ODIA)
            put("ory", LanguageCode.ODIA)
            put("mandarin", LanguageCode.CHINESE)
        }

        private val KEYWORD_PATTERNS: List<Pair<Regex, LanguageCode>> = listOf(
            "hindi" to LanguageCode.HINDI,
            "tamil" to LanguageCode.TAMIL,
            "telugu" to LanguageCode.TELUGU,
            "malayalam" to LanguageCode.MALAYALAM,
            "kannada" to LanguageCode.KANNADA,
            "bengali" to LanguageCode.BENGALI,
            "bangla" to LanguageCode.BENGALI,
            "marathi" to LanguageCode.MARATHI,
            "punjabi" to LanguageCode.PUNJABI,
            "gujarati" to LanguageCode.GUJARATI,
            "odia" to LanguageCode.ODIA,
            "oriya" to LanguageCode.ODIA,
            "urdu" to LanguageCode.URDU,
            "assamese" to LanguageCode.ASSAMESE,
            "bhojpuri" to LanguageCode.BHOJPURI,
            "english" to LanguageCode.ENGLISH,
            "arabic" to LanguageCode.ARABIC,
            "spanish" to LanguageCode.SPANISH,
            "french" to LanguageCode.FRENCH,
            "german" to LanguageCode.GERMAN,
            "portuguese" to LanguageCode.PORTUGUESE,
            "russian" to LanguageCode.RUSSIAN,
            "japanese" to LanguageCode.JAPANESE,
            "korean" to LanguageCode.KOREAN,
            "chinese" to LanguageCode.CHINESE,
            "italian" to LanguageCode.ITALIAN,
            "turkish" to LanguageCode.TURKISH,
            "nepali" to LanguageCode.NEPALI,
            "sinhala" to LanguageCode.SINHALA
        ).map { (word, code) ->
            Regex("\\b$word\\b") to code
        }
    }
}
