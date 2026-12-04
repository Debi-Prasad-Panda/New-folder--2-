package com.luminatv.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageCodeTest {

    @Test
    fun indianRegionalLanguages_containsAll14InExactPriorityOrder() {
        val expectedOrder = listOf(
            LanguageCode.HINDI,
            LanguageCode.ENGLISH,
            LanguageCode.TAMIL,
            LanguageCode.TELUGU,
            LanguageCode.MALAYALAM,
            LanguageCode.KANNADA,
            LanguageCode.BENGALI,
            LanguageCode.MARATHI,
            LanguageCode.PUNJABI,
            LanguageCode.GUJARATI,
            LanguageCode.ODIA,
            LanguageCode.URDU,
            LanguageCode.ASSAMESE,
            LanguageCode.BHOJPURI
        )

        val actual = LanguageCode.indianRegionalLanguages
        assertEquals(14, actual.size)
        assertEquals(expectedOrder, actual)
        assertEquals((1..14).toList(), actual.map { it.indianPriorityOrder })
        assertTrue(actual.all { it.isIndianRegional })
    }

    @Test
    fun globalAndUnspecified_areNotMarkedIndianRegional() {
        val nonRegional = LanguageCode.entries.filterNot { it.isIndianRegional }
        assertTrue(nonRegional.contains(LanguageCode.UNSPECIFIED))
        assertTrue(nonRegional.all { it.indianPriorityOrder == Int.MAX_VALUE })
    }

    @Test
    fun isoCodes_areUniqueAndNonCollidingAcrossEntries() {
        val iso2Codes = LanguageCode.entries.map { it.iso2 }
        assertTrue(iso2Codes.all { it.isNotBlank() })
        assertEquals(iso2Codes.size, iso2Codes.toSet().size)

        val nonEmptyIso1Codes = LanguageCode.entries.map { it.iso1 }.filter { it.isNotEmpty() }
        assertEquals(nonEmptyIso1Codes.size, nonEmptyIso1Codes.toSet().size)
    }

    @Test
    fun fromIsoCode_resolvesStandardWhitespaceCaseAndIso6392BAliases() {
        assertEquals(LanguageCode.HINDI, LanguageCode.fromIsoCode("hi"))
        assertEquals(LanguageCode.HINDI, LanguageCode.fromIsoCode("hin"))
        assertEquals(LanguageCode.TAMIL, LanguageCode.fromIsoCode(" TA "))
        assertEquals(LanguageCode.BHOJPURI, LanguageCode.fromIsoCode("bho"))
        assertEquals(LanguageCode.UNSPECIFIED, LanguageCode.fromIsoCode("und"))

        // ISO 639-2/B bibliographic aliases
        assertEquals(LanguageCode.FRENCH, LanguageCode.fromIsoCode("fre"))
        assertEquals(LanguageCode.GERMAN, LanguageCode.fromIsoCode("GER"))
        assertEquals(LanguageCode.CHINESE, LanguageCode.fromIsoCode("chi"))
        assertEquals(LanguageCode.PERSIAN, LanguageCode.fromIsoCode("per"))
        assertEquals(LanguageCode.MALAY, LanguageCode.fromIsoCode("may"))
        assertEquals(LanguageCode.DUTCH, LanguageCode.fromIsoCode("dut"))
    }

    @Test
    fun fromIsoCode_returnsNullForBlankOrUnknownOrCountryIn() {
        assertNull(LanguageCode.fromIsoCode(""))
        assertNull(LanguageCode.fromIsoCode("   "))
        assertNull(LanguageCode.fromIsoCode("xx"))
        // "IN" is an ISO 3166-1 country code for India, not an Indonesian language code
        assertNull(LanguageCode.fromIsoCode("IN"))
    }

    @Test
    fun fromStorageKey_handlesEnumNameIso2AndUnknownFallback() {
        assertEquals(LanguageCode.MALAYALAM, LanguageCode.fromStorageKey("MALAYALAM"))
        assertEquals(LanguageCode.MALAYALAM, LanguageCode.fromStorageKey("mal"))
        assertEquals(LanguageCode.BHOJPURI, LanguageCode.fromStorageKey(" bho "))
        assertEquals(LanguageCode.UNSPECIFIED, LanguageCode.fromStorageKey(""))
        assertEquals(LanguageCode.UNSPECIFIED, LanguageCode.fromStorageKey("unknown_lang"))
        assertFalse(LanguageCode.UNSPECIFIED.isIndianRegional)
    }
}
