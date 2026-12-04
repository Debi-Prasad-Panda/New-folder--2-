package com.luminatv.app.data.classifier

import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CategoryNormalizer @Inject constructor() {

    fun normalize(
        rawCategory: String?,
        channelName: String = "",
        isAdultOrLocked: Boolean = false
    ): String {
        val cleanedRaw = rawCategory?.trim().orEmpty()
        if (isAdultOrLocked || ADULT_REGEX.containsMatchIn(cleanedRaw)) {
            return "Adult"
        }

        val stripped = stripCountryPrefix(cleanedRaw)
        matchSpotlightBucket(stripped)?.let { return it }

        if (stripped.isEmpty() || GENERIC_CATEGORY_REGEX.matches(stripped)) {
            matchSpotlightBucket(channelName)?.let { return it }
            return "General"
        }

        if (COUNTRY_OR_LANGUAGE_ONLY_REGEX.matches(stripped)) {
            matchSpotlightBucket(channelName)?.let { return it }
            return "General"
        }

        return toTitleCase(stripped)
    }

    fun spotlightPriorityOrder(category: String): Int {
        val idx = SPOTLIGHT_ORDER.indexOfFirst { it.equals(category, ignoreCase = true) }
        return if (idx >= 0) idx else SPOTLIGHT_ORDER.size
    }

    private fun stripCountryPrefix(value: String): String {
        return value.replace(COUNTRY_PREFIX_STRIP_REGEX, "").trim()
    }

    private fun matchSpotlightBucket(text: String): String? {
        if (text.isBlank()) return null
        val lower = text.lowercase(Locale.ROOT)
        for ((regex, bucket) in SPOTLIGHT_RULES) {
            if (regex.containsMatchIn(lower)) {
                return bucket
            }
        }
        return null
    }

    private fun toTitleCase(value: String): String {
        return value.split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .joinToString(" ") { word ->
                word.replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(Locale.ENGLISH) else ch.toString()
                }
            }
    }

    companion object {
        val SPOTLIGHT_ORDER: List<String> = listOf(
            "Cricket & Sports",
            "News",
            "Entertainment",
            "Movies",
            "Kids",
            "Music",
            "Devotional",
            "Documentary",
            "General"
        )

        private val ADULT_REGEX = Regex(
            pattern = "\\b(adult|xxx|nsfw|erotic|porn)\\b|18\\+",
            option = RegexOption.IGNORE_CASE
        )

        private val COUNTRY_PREFIX_STRIP_REGEX = Regex(
            pattern = "^(?:(?i:india|global|international|intl)(?:\\s*[-:|/]\\s*|\\s+|$)|(?:IN|UK|GB|US)(?:\\s*[-:|/]\\s*|\\s+|$)|(?i:in|uk|gb|us)(?:\\s+[-:|/]\\s*|\\s*[-:|/](?:\\s+|$)))"
        )

        private val GENERIC_CATEGORY_REGEX = Regex(
            pattern = "^(?:general|misc|miscellaneous|other|others|fta|all|live|channels|india|global)$",
            option = RegexOption.IGNORE_CASE
        )

        private val COUNTRY_OR_LANGUAGE_ONLY_REGEX = Regex(
            pattern = "^(?:hindi|english|tamil|telugu|malayalam|kannada|bengali|bangla|marathi|punjabi|gujarati|odia|oriya|urdu|assamese|bhojpuri)$",
            option = RegexOption.IGNORE_CASE
        )

        private val SPOTLIGHT_RULES: List<Pair<Regex, String>> = listOf(
            Regex("\\b(cricket|ipl|sports?|football|soccer|tennis|kabaddi|motorsport|wrestling)\\b") to "Cricket & Sports",
            Regex("\\b(news|samachar|bulletin|current\\s+affairs)\\b") to "News",
            Regex("\\b(kids?|cartoons?|animations?|anime|children)\\b") to "Kids",
            Regex("\\b(music|songs?|hits)\\b") to "Music",
            Regex("\\b(devotional|spiritual|bhakti|religi(?:ous|on)|gurbani)\\b") to "Devotional",
            Regex("\\b(documentar(?:y|ies)|doc|science|nature|history|wildlife|discovery|infotainment|lifestyle)\\b") to "Documentary",
            Regex("\\b(movies?|cinemas?|films?|kollywood|tollywood|mollywood|sandalwood|bollywood)\\b") to "Movies",
            Regex("\\b(entertainment|gec|drama|comedy|family)\\b") to "Entertainment"
        )
    }
}
