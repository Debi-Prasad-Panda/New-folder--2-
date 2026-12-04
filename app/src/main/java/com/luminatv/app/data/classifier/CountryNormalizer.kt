package com.luminatv.app.data.classifier

import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.RawChannel
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CountryNormalizer @Inject constructor() {

    fun normalize(raw: RawChannel, resolvedLanguages: Set<LanguageCode>): String {
        normalizeExplicitHint(raw.countryHint)?.let { return it }

        val category = raw.category?.trim().orEmpty()
        if (category.isNotEmpty() && INDIA_CATEGORY_PREFIX_REGEX.containsMatchIn(category)) {
            return INDIA_CODE
        }

        val epgId = raw.epgChannelId?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (epgId.isNotEmpty()) {
            for ((suffix, code) in EPG_TLD_MAP) {
                if (epgId.endsWith(suffix)) {
                    return code
                }
            }
        }

        if (category.isNotEmpty() && INTL_CATEGORY_PREFIX_REGEX.containsMatchIn(category)) {
            return INTERNATIONAL_CODE
        }

        if (resolvedLanguages.any { it.isIndianRegional && it != LanguageCode.ENGLISH }) {
            return INDIA_CODE
        }

        return ""
    }

    fun displayName(countryCode: String): String {
        val clean = countryCode.trim().uppercase(Locale.ROOT)
        return when (clean) {
            "" -> "Other"
            INDIA_CODE -> "India"
            INTERNATIONAL_CODE -> "International"
            else -> runCatching {
                Locale.Builder().setRegion(clean).build().getDisplayCountry(Locale.ENGLISH)
            }.getOrDefault("").ifBlank { clean }
        }
    }

    fun isIndia(countryCode: String): Boolean = countryCode.equals(INDIA_CODE, ignoreCase = true)

    private fun normalizeExplicitHint(countryHint: String?): String? {
        val clean = countryHint?.trim()?.uppercase(Locale.ROOT).orEmpty()
        if (clean.isEmpty()) return null
        COUNTRY_ALIASES[clean]?.let { return it }
        if (clean.length == 2 && clean.all { it in 'A'..'Z' }) {
            return clean
        }
        return null
    }

    companion object {
        const val INDIA_CODE = "IN"
        const val INTERNATIONAL_CODE = "INTL"

        private val INDIA_CATEGORY_PREFIX_REGEX = Regex(
            pattern = "^(?:(?i:india)(?:\\s*[-:|/]|\\s+|$)|IN(?:\\s*[-:|/]|\\s+|$)|(?i:in)(?:\\s+[-:|/]|\\s*[-:|/](?:\\s+|$)))"
        )

        private val INTL_CATEGORY_PREFIX_REGEX = Regex(
            pattern = "^(?:global|international|intl|world)(?:\\s*[-:|/]|\\s+|$)",
            option = RegexOption.IGNORE_CASE
        )

        private val COUNTRY_ALIASES: Map<String, String> = mapOf(
            "IN" to "IN",
            "IND" to "IN",
            "INDIA" to "IN",
            "UK" to "GB",
            "GB" to "GB",
            "GBR" to "GB",
            "UNITED KINGDOM" to "GB",
            "GREAT BRITAIN" to "GB",
            "US" to "US",
            "USA" to "US",
            "UNITED STATES" to "US",
            "UNITED STATES OF AMERICA" to "US",
            "AE" to "AE",
            "UAE" to "AE",
            "ARE" to "AE",
            "UNITED ARAB EMIRATES" to "AE",
            "CA" to "CA",
            "CAN" to "CA",
            "CANADA" to "CA",
            "AU" to "AU",
            "AUS" to "AU",
            "AUSTRALIA" to "AU",
            "JP" to "JP",
            "JPN" to "JP",
            "JAPAN" to "JP",
            "ES" to "ES",
            "ESP" to "ES",
            "SPAIN" to "ES",
            "FR" to "FR",
            "FRA" to "FR",
            "FRANCE" to "FR",
            "DE" to "DE",
            "DEU" to "DE",
            "GER" to "DE",
            "GERMANY" to "DE",
            "PK" to "PK",
            "PAK" to "PK",
            "PAKISTAN" to "PK",
            "BD" to "BD",
            "BGD" to "BD",
            "BANGLADESH" to "BD",
            "NP" to "NP",
            "NPL" to "NP",
            "NEPAL" to "NP",
            "LK" to "LK",
            "LKA" to "LK",
            "SRI LANKA" to "LK",
            "SG" to "SG",
            "SGP" to "SG",
            "SINGAPORE" to "SG",
            "MY" to "MY",
            "MYS" to "MY",
            "MALAYSIA" to "MY",
            "SA" to "SA",
            "SAU" to "SA",
            "SAUDI ARABIA" to "SA",
            "INTL" to INTERNATIONAL_CODE,
            "INTERNATIONAL" to INTERNATIONAL_CODE,
            "GLOBAL" to INTERNATIONAL_CODE,
            "WORLD" to INTERNATIONAL_CODE
        )

        private val EPG_TLD_MAP: List<Pair<String, String>> = listOf(
            ".co.uk" to "GB",
            ".in" to "IN",
            ".uk" to "GB",
            ".jp" to "JP",
            ".es" to "ES",
            ".us" to "US",
            ".de" to "DE",
            ".fr" to "FR",
            ".au" to "AU",
            ".ca" to "CA",
            ".ae" to "AE",
            ".pk" to "PK",
            ".bd" to "BD",
            ".np" to "NP",
            ".lk" to "LK"
        )
    }
}
