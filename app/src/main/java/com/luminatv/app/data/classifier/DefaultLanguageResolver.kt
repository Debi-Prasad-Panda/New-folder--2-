package com.luminatv.app.data.classifier

import com.luminatv.app.core.model.LanguageCode
import com.luminatv.app.core.model.LanguageResolutionSource
import com.luminatv.app.core.model.RawChannel
import com.luminatv.app.core.model.ResolvedLanguageResult
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultLanguageResolver @Inject constructor() : LanguageResolver {

    override fun resolve(
        raw: RawChannel,
        manualOverride: Set<LanguageCode>?
    ): ResolvedLanguageResult {
        if (!manualOverride.isNullOrEmpty()) {
            val nonUnspecified = manualOverride
                .filter { it != LanguageCode.UNSPECIFIED }
                .sortedWith(LANGUAGE_COMPARATOR)
            return if (nonUnspecified.isNotEmpty()) {
                ResolvedLanguageResult(
                    languages = LinkedHashSet(nonUnspecified),
                    source = LanguageResolutionSource.USER_OVERRIDE
                )
            } else {
                ResolvedLanguageResult(
                    languages = setOf(LanguageCode.UNSPECIFIED),
                    source = LanguageResolutionSource.USER_OVERRIDE
                )
            }
        }

        resolveExplicitMetadata(raw.languageHint)?.let { languages ->
            return ResolvedLanguageResult(
                languages = languages,
                source = LanguageResolutionSource.EXPLICIT
            )
        }

        resolveFromCategory(raw.category)?.let { languages ->
            return ResolvedLanguageResult(
                languages = languages,
                source = LanguageResolutionSource.GROUP
            )
        }

        resolveFromTitle(raw.name)?.let { languages ->
            return ResolvedLanguageResult(
                languages = languages,
                source = LanguageResolutionSource.TITLE
            )
        }

        resolveFromBroadcasterHeuristic(raw.name)?.let { language ->
            return ResolvedLanguageResult(
                languages = setOf(language),
                source = LanguageResolutionSource.NETWORK_HEURISTIC
            )
        }

        return ResolvedLanguageResult(
            languages = setOf(LanguageCode.UNSPECIFIED),
            source = LanguageResolutionSource.UNSPECIFIED
        )
    }

    private fun resolveExplicitMetadata(languageHint: String?): Set<LanguageCode>? {
        val raw = languageHint?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val normalizedConjunctions = BRACKETED_CONJUNCTION_REGEX.replace(raw, " , ")
        val resolved = LinkedHashSet<LanguageCode>()
        collectExplicitLanguages(normalizedConjunctions, resolved)
        return resolved.takeIf { it.isNotEmpty() }
    }

    private fun collectExplicitLanguages(raw: String, out: MutableSet<LanguageCode>) {
        var current = raw.trim()
        while (current.isNotEmpty()) {
            val unwrapped = unwrapMatchingOuterBrackets(current)
            if (unwrapped.length < current.length) {
                current = unwrapped
                continue
            }
            val topLevelParts = splitAtTopLevel(current)
            if (topLevelParts != null) {
                for (part in topLevelParts) {
                    collectExplicitLanguages(part, out)
                }
                return
            }
            val stripped = stripBalancedTrailingBracket(current)
            if (stripped.length < current.length) {
                current = stripped
                continue
            }
            break
        }
        if (current.isEmpty()) return

        val normalizedToken = current.lowercase(Locale.ROOT)
        val primary = normalizedToken.substringBefore('-').substringBefore('_').trim()
        if (primary.isEmpty()) return

        val matched = EXPLICIT_ALIASES[normalizedToken]
            ?: EXPLICIT_ALIASES[primary]
            ?: LanguageCode.fromIsoCode(primary)?.takeIf { it != LanguageCode.UNSPECIFIED }

        if (matched != null && matched != LanguageCode.UNSPECIFIED) {
            out.add(matched)
        }
    }

    private fun splitAtTopLevel(input: String): List<String>? {
        val parts = mutableListOf<String>()
        var parenDepth = 0
        var bracketDepth = 0
        var tokenStart = 0
        var foundDelimiter = false
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            when (ch) {
                '(' -> {
                    parenDepth++
                    i++
                }
                ')' -> {
                    parenDepth--
                    i++
                }
                '[' -> {
                    bracketDepth++
                    i++
                }
                ']' -> {
                    bracketDepth--
                    i++
                }
                else -> if (parenDepth == 0 && bracketDepth == 0) {
                    if (ch == ',' || ch == ';' || ch == '/' || ch == '|' || ch == '+' || ch == '&') {
                        parts.add(input.substring(tokenStart, i))
                        foundDelimiter = true
                        i++
                        tokenStart = i
                    } else {
                        val conjLen = matchConjunctionAt(input, i)
                        if (conjLen > 0) {
                            parts.add(input.substring(tokenStart, i))
                            foundDelimiter = true
                            i += conjLen
                            tokenStart = i
                        } else {
                            i++
                        }
                    }
                } else {
                    i++
                }
            }
        }
        if (!foundDelimiter) return null
        parts.add(input.substring(tokenStart))
        return parts
    }

    private fun matchConjunctionAt(input: String, index: Int): Int {
        if (index > 0 && isConjunctionBoundaryChar(input[index - 1])) return 0
        for (kw in EXPLICIT_CONJUNCTIONS) {
            val end = index + kw.length
            if (end <= input.length &&
                input.regionMatches(index, kw, 0, kw.length, ignoreCase = true)
            ) {
                val nextIsWord = end < input.length && isConjunctionBoundaryChar(input[end])
                if (!nextIsWord) return kw.length
            }
        }
        return 0
    }

    private fun isConjunctionBoundaryChar(ch: Char): Boolean =
        ch.isLetterOrDigit() || ch == '_' || ch == '-'

    private fun areBracketsBalanced(input: String): Boolean {
        val stack = ArrayDeque<Char>()
        for (ch in input) {
            when (ch) {
                '(', '[' -> stack.addLast(ch)
                ')' -> if (stack.isEmpty() || stack.removeLast() != '(') return false
                ']' -> if (stack.isEmpty() || stack.removeLast() != '[') return false
            }
        }
        return stack.isEmpty()
    }

    private fun stripBalancedTrailingBracket(input: String): String {
        val trimmed = input.trim()
        if (trimmed.length < 3 || !areBracketsBalanced(trimmed)) return trimmed
        val close = trimmed.last()
        val open = when (close) {
            ')' -> '('
            ']' -> '['
            else -> return trimmed
        }
        var depth = 0
        for (i in trimmed.lastIndex downTo 0) {
            when (trimmed[i]) {
                close -> depth++
                open -> {
                    depth--
                    if (depth == 0) {
                        if (i == 0) return trimmed
                        val prefix = trimmed.substring(0, i).trim()
                        return if (prefix.isNotEmpty()) prefix else trimmed
                    }
                }
            }
        }
        return trimmed
    }

    private fun unwrapMatchingOuterBrackets(input: String): String {
        var current = input.trim()
        while (current.length >= 2 && areBracketsBalanced(current)) {
            val open = current.first()
            val close = current.last()
            val matchesPair = (open == '(' && close == ')') || (open == '[' && close == ']')
            if (!matchesPair) break

            var depth = 0
            var closesBeforeEnd = false
            for (i in current.indices) {
                val ch = current[i]
                if (ch == open) depth++
                else if (ch == close) depth--
                if (depth == 0 && i < current.lastIndex) {
                    closesBeforeEnd = true
                    break
                }
            }
            if (closesBeforeEnd || depth != 0) break
            current = current.substring(1, current.length - 1).trim()
        }
        return current
    }

    private fun resolveFromCategory(category: String?): Set<LanguageCode>? {
        val trimmed = category?.trim().orEmpty()
        if (trimmed.isEmpty()) return null

        val resolved = LinkedHashSet<LanguageCode>()
        resolved.addAll(extractBracketedLanguages(trimmed))
        for (match in WORD_TOKEN_REGEX.findAll(trimmed.lowercase())) {
            TEXT_LANGUAGE_WORDS[match.value]?.let { resolved.add(it) }
        }
        return resolved.takeIf { it.isNotEmpty() }
    }

    private fun resolveFromTitle(name: String): Set<LanguageCode>? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null

        val resolved = LinkedHashSet<LanguageCode>()
        resolved.addAll(extractBracketedLanguages(trimmed))
        for (match in WORD_TOKEN_REGEX.findAll(trimmed.lowercase())) {
            TEXT_LANGUAGE_WORDS[match.value]?.let { resolved.add(it) }
        }
        return resolved.takeIf { it.isNotEmpty() }
    }

    private fun extractBracketedLanguages(text: String): Set<LanguageCode> {
        val resolved = LinkedHashSet<LanguageCode>()
        for (bracketMatch in BRACKET_CONTENT_REGEX.findAll(text)) {
            val content = bracketMatch.groupValues[1]
            val segments = EXPLICIT_SPLIT_REGEX.split(content)
            for (rawSegment in segments) {
                val segment = rawSegment.trim()
                if (segment.isEmpty()) continue
                if (segment.any { it.isWhitespace() }) {
                    for (wordMatch in WORD_TOKEN_REGEX.findAll(segment.lowercase(Locale.ROOT))) {
                        TEXT_LANGUAGE_WORDS[wordMatch.value]?.let { resolved.add(it) }
                    }
                } else {
                    val lower = segment.lowercase(Locale.ROOT)
                    val bcp47Lang = parseValidBcp47Language(segment)
                    val wordPrimary = lower.substringBefore('-').substringBefore('_')
                    val matched = TEXT_LANGUAGE_WORDS[lower]
                        ?: SAFE_BRACKET_ISO_MAP[lower]
                        ?: TEXT_LANGUAGE_WORDS[wordPrimary]
                        ?: bcp47Lang
                    if (matched != null && matched != LanguageCode.UNSPECIFIED) {
                        resolved.add(matched)
                    }
                }
            }
        }
        return resolved
    }

    private fun parseValidBcp47Language(segment: String): LanguageCode? {
        val normalizedKey = segment.lowercase(Locale.ROOT).replace('_', '-')
        if (normalizedKey in NON_LANGUAGE_HYPHENATED_QUALIFIERS) {
            return null
        }

        val canonicalMatch = BCP47_CANONICAL_REGEX.matchEntire(segment)
        val uniformMatch = if (canonicalMatch == null) {
            BCP47_UPPER_REGEX.matchEntire(segment) ?: BCP47_LOWER_REGEX.matchEntire(segment)
        } else {
            null
        }
        val match = canonicalMatch ?: uniformMatch ?: return null
        val isUniformCase = uniformMatch != null

        if (isUniformCase && normalizedKey in UNIFORM_CASE_ENGLISH_WORD_TRAPS) {
            return null
        }

        val langCode = match.groupValues[1].lowercase(Locale.ROOT)
        val language = (LanguageCode.fromIsoCode(langCode) ?: SAFE_BRACKET_ISO_MAP[langCode])
            ?.takeIf { it != LanguageCode.UNSPECIFIED }
            ?: return null

        val script = match.groupValues[2].takeIf { it.isNotEmpty() }
        val region = (match.groupValues[3].ifEmpty { match.groupValues[4] }).takeIf { it.isNotEmpty() }

        if (script != null) {
            val lowerScript = script.lowercase(Locale.ROOT)
            val validScript = if (isUniformCase) {
                lowerScript in UNIFORM_CASE_SCRIPTS
            } else {
                lowerScript in ISO_15924_SCRIPTS
            }
            if (!validScript) {
                return null
            }
        }
        if (region != null) {
            val isNumericRegion = region.length == 3 && region.all { it in '0'..'9' }
            val upperRegion = region.uppercase(Locale.ROOT)
            val validRegion = if (isUniformCase) {
                isNumericRegion || upperRegion in UNIFORM_CASE_LANGUAGE_REGIONS[language].orEmpty()
            } else {
                isNumericRegion || upperRegion in ISO_3166_1_COUNTRIES
            }
            if (!validRegion) {
                return null
            }
        }
        return language
    }

    private fun resolveFromBroadcasterHeuristic(name: String): LanguageCode? {
        val normalized = name.trim().lowercase().replace(MULTI_SPACE_REGEX, " ")
        if (normalized.isEmpty()) return null
        for ((regex, language) in COMPILED_ANCHORED_BROADCASTER_RULES) {
            if (regex.containsMatchIn(normalized)) {
                return language
            }
        }
        for ((regex, language) in COMPILED_BROADCASTER_RULES) {
            if (regex.containsMatchIn(normalized)) {
                return language
            }
        }
        return null
    }

    private companion object {
        val LANGUAGE_COMPARATOR: Comparator<LanguageCode> =
            compareBy<LanguageCode>({ it.indianPriorityOrder }, { it.displayName })

        val EXPLICIT_SPLIT_REGEX = Regex("[,;/|+&]+")
        val BRACKETED_CONJUNCTION_REGEX = Regex(
            "\\(\\s*(?:or|and)\\s*\\)|\\[\\s*(?:or|and)\\s*\\]",
            RegexOption.IGNORE_CASE
        )
        val EXPLICIT_CONJUNCTIONS = listOf("and", "or")

        val BCP47_CANONICAL_REGEX = Regex(
            "^([a-z]{2,3})(?:[-_]([A-Z][a-z]{3})(?:[-_]([A-Z]{2}|[0-9]{3}))?|[-_]([A-Z]{2}|[0-9]{3}))$"
        )
        val BCP47_UPPER_REGEX = Regex(
            "^([A-Z]{2,3})(?:[-_]([A-Z]{4})(?:[-_]([A-Z]{2}|[0-9]{3}))?|[-_]([A-Z]{2}|[0-9]{3}))$"
        )
        val BCP47_LOWER_REGEX = Regex(
            "^([a-z]{2,3})(?:[-_]([a-z]{4})(?:[-_]([a-z]{2}|[0-9]{3}))?|[-_]([a-z]{2}|[0-9]{3}))$"
        )

        val ISO_3166_1_COUNTRIES: Set<String> = (Locale.getISOCountries().toSet() + "UK") - "TV"

        val NON_LANGUAGE_HYPHENATED_QUALIFIERS: Set<String> = setOf(
            "hi-fi",
            "si-fi",
            "vi-va",
            "te-ch",
            "ne-ws"
        )

        val UNIFORM_CASE_ENGLISH_WORD_TRAPS: Set<String> = setOf(
            "ta-lk",
            "pa-in",
            "fa-ir",
            "si-lk",
            "ru-by",
            "de-li",
            "it-ch",
            "ne-in",
            "es-py",
            "pan-arab"
        )

        val UNIFORM_CASE_SCRIPTS: Set<String> = setOf(
            "arab", "beng", "cyrl", "deva", "gujr", "guru", "hans", "hant",
            "jpan", "knda", "kore", "latn", "mlym", "orya", "sinh", "taml",
            "telu", "thai"
        )

        val UNIFORM_CASE_LANGUAGE_REGIONS: Map<LanguageCode, Set<String>> = mapOf(
            LanguageCode.HINDI to setOf("IN", "FJ", "NP", "MU", "AE", "SG", "US", "GB", "UK", "CA"),
            LanguageCode.ENGLISH to setOf(
                "US", "GB", "UK", "IN", "AU", "CA", "NZ", "IE", "SG", "ZA",
                "PH", "NG", "KE", "PK", "HK", "AE", "MY", "MT", "JM", "TT", "GH"
            ),
            LanguageCode.TAMIL to setOf("IN", "LK", "SG", "MY"),
            LanguageCode.TELUGU to setOf("IN"),
            LanguageCode.MALAYALAM to setOf("IN"),
            LanguageCode.KANNADA to setOf("IN"),
            LanguageCode.BENGALI to setOf("IN", "BD"),
            LanguageCode.MARATHI to setOf("IN"),
            LanguageCode.PUNJABI to setOf("IN", "PK"),
            LanguageCode.GUJARATI to setOf("IN"),
            LanguageCode.ODIA to setOf("IN"),
            LanguageCode.URDU to setOf("PK", "IN"),
            LanguageCode.ASSAMESE to setOf("IN"),
            LanguageCode.BHOJPURI to setOf("IN", "NP", "MU", "FJ"),
            LanguageCode.ARABIC to setOf(
                "SA", "AE", "EG", "DZ", "TN", "IQ", "JO", "LB", "KW", "QA",
                "BH", "OM", "YE", "SY", "SD", "LY", "PS"
            ),
            LanguageCode.SPANISH to setOf(
                "ES", "MX", "AR", "CO", "CL", "PE", "VE", "EC", "GT", "CU",
                "BO", "DO", "HN", "PY", "SV", "NI", "CR", "PA", "UY", "PR", "US"
            ),
            LanguageCode.FRENCH to setOf("FR", "CA", "BE", "CH", "LU", "MC", "SN", "CI", "MA", "DZ", "TN"),
            LanguageCode.GERMAN to setOf("DE", "AT", "CH", "LI", "LU", "BE"),
            LanguageCode.PORTUGUESE to setOf("PT", "BR", "AO", "MZ", "CV"),
            LanguageCode.RUSSIAN to setOf("RU", "BY", "KZ", "KG", "UA", "MD"),
            LanguageCode.JAPANESE to setOf("JP"),
            LanguageCode.KOREAN to setOf("KR", "KP"),
            LanguageCode.CHINESE to setOf("CN", "TW", "HK", "MO", "SG"),
            LanguageCode.ITALIAN to setOf("IT", "CH", "SM", "VA"),
            LanguageCode.TURKISH to setOf("TR", "CY"),
            LanguageCode.PERSIAN to setOf("IR", "AF", "TJ"),
            LanguageCode.INDONESIAN to setOf("ID"),
            LanguageCode.MALAY to setOf("MY", "SG", "BN"),
            LanguageCode.THAI to setOf("TH"),
            LanguageCode.VIETNAMESE to setOf("VN"),
            LanguageCode.NEPALI to setOf("NP", "IN"),
            LanguageCode.SINHALA to setOf("LK"),
            LanguageCode.DUTCH to setOf("NL", "BE", "SR"),
            LanguageCode.POLISH to setOf("PL"),
            LanguageCode.UKRAINIAN to setOf("UA")
        )

        val ISO_15924_SCRIPTS: Set<String> = setOf(
            "adlm", "ahom", "arab", "armi", "armn", "avst", "bali", "bamu", "bass", "batk",
            "beng", "bhks", "bopo", "brah", "brai", "bugi", "buhd", "cakm", "cans", "cari",
            "cham", "cher", "chrs", "copt", "cpmn", "cprt", "cyrl", "deva", "diak", "dogr",
            "dsrt", "dupl", "egyp", "elba", "elym", "ethi", "geor", "glag", "gong", "gonm",
            "goth", "gran", "grek", "gujr", "guru", "hang", "hani", "hano", "hans", "hant",
            "hatr", "hebr", "hira", "hluw", "hmng", "hmnp", "hrkt", "hung", "ital", "jamo",
            "java", "jpan", "kali", "kana", "khar", "khmr", "khoj", "kits", "knda", "kore",
            "kthi", "lana", "laoo", "latn", "lepc", "limb", "lina", "linb", "lisu", "lyci",
            "lydi", "mahj", "maka", "mand", "mani", "marc", "medf", "mend", "merc", "mero",
            "mlym", "modi", "mong", "mroo", "mtei", "mult", "mymr", "nagm", "nand", "narb",
            "nbat", "newa", "nkoo", "nshu", "ogam", "olck", "orkh", "orya", "osge", "osma",
            "ougr", "palm", "pauc", "perm", "phag", "phli", "phlp", "phnx", "plrd", "prti",
            "rjng", "rohg", "runr", "samr", "sarb", "saur", "sgnw", "shaw", "shrd", "sidd",
            "sind", "sinh", "sogd", "sogo", "sora", "soyo", "sund", "sylo", "syrc", "tagb",
            "takr", "tale", "talu", "taml", "tang", "tavt", "telu", "tfng", "tglg", "thaa",
            "thai", "tibt", "tirh", "tnsa", "toto", "ugar", "vaii", "vith", "wara", "wcho",
            "xpeo", "xsux", "yezi", "yiii", "zanb", "zinh", "zmth", "zsye", "zsym", "zxxx",
            "zyyy", "zzzz"
        )
        val WORD_TOKEN_REGEX = Regex("[a-z]+")
        val BRACKET_CONTENT_REGEX = Regex("[\\[\\(]([^\\]\\)]+)[\\]\\)]")
        val MULTI_SPACE_REGEX = Regex("\\s+")

        val TEXT_LANGUAGE_WORDS: Map<String, LanguageCode> = buildMap {
            for (code in LanguageCode.entries) {
                if (code != LanguageCode.UNSPECIFIED) {
                    put(code.displayName.lowercase(), code)
                }
            }
            put("bangla", LanguageCode.BENGALI)
            put("oriya", LanguageCode.ODIA)
            put("panjabi", LanguageCode.PUNJABI)
            put("mandarin", LanguageCode.CHINESE)
            put("cantonese", LanguageCode.CHINESE)
            put("farsi", LanguageCode.PERSIAN)
            put("castilian", LanguageCode.SPANISH)
            put("bihari", LanguageCode.BHOJPURI)
            put("kollywood", LanguageCode.TAMIL)
            put("tollywood", LanguageCode.TELUGU)
            put("mollywood", LanguageCode.MALAYALAM)
            put("sandalwood", LanguageCode.KANNADA)
            put("bollywood", LanguageCode.HINDI)
        }

        val EXPLICIT_ALIASES: Map<String, LanguageCode> = buildMap {
            putAll(TEXT_LANGUAGE_WORDS)
            put("ory", LanguageCode.ODIA)
        }

        val SAFE_BRACKET_ISO_MAP: Map<String, LanguageCode> = mapOf(
            "hi" to LanguageCode.HINDI,
            "hin" to LanguageCode.HINDI,
            "en" to LanguageCode.ENGLISH,
            "eng" to LanguageCode.ENGLISH,
            "ta" to LanguageCode.TAMIL,
            "tam" to LanguageCode.TAMIL,
            "te" to LanguageCode.TELUGU,
            "tel" to LanguageCode.TELUGU,
            "ml" to LanguageCode.MALAYALAM,
            "mal" to LanguageCode.MALAYALAM,
            "kn" to LanguageCode.KANNADA,
            "kan" to LanguageCode.KANNADA,
            "bn" to LanguageCode.BENGALI,
            "ben" to LanguageCode.BENGALI,
            "mr" to LanguageCode.MARATHI,
            "mar" to LanguageCode.MARATHI,
            "pa" to LanguageCode.PUNJABI,
            "pan" to LanguageCode.PUNJABI,
            "gu" to LanguageCode.GUJARATI,
            "guj" to LanguageCode.GUJARATI,
            "ori" to LanguageCode.ODIA,
            "ory" to LanguageCode.ODIA,
            "ur" to LanguageCode.URDU,
            "urd" to LanguageCode.URDU,
            "asm" to LanguageCode.ASSAMESE,
            "bho" to LanguageCode.BHOJPURI,
            "ja" to LanguageCode.JAPANESE,
            "jpn" to LanguageCode.JAPANESE,
            "es" to LanguageCode.SPANISH,
            "spa" to LanguageCode.SPANISH,
            "fr" to LanguageCode.FRENCH,
            "fra" to LanguageCode.FRENCH,
            "fre" to LanguageCode.FRENCH,
            "de" to LanguageCode.GERMAN,
            "deu" to LanguageCode.GERMAN,
            "ger" to LanguageCode.GERMAN,
            "ar" to LanguageCode.ARABIC,
            "ara" to LanguageCode.ARABIC,
            "pt" to LanguageCode.PORTUGUESE,
            "por" to LanguageCode.PORTUGUESE,
            "ru" to LanguageCode.RUSSIAN,
            "rus" to LanguageCode.RUSSIAN,
            "ko" to LanguageCode.KOREAN,
            "kor" to LanguageCode.KOREAN,
            "zh" to LanguageCode.CHINESE,
            "zho" to LanguageCode.CHINESE,
            "chi" to LanguageCode.CHINESE,
            "tr" to LanguageCode.TURKISH,
            "tur" to LanguageCode.TURKISH,
            "fa" to LanguageCode.PERSIAN,
            "fas" to LanguageCode.PERSIAN,
            "per" to LanguageCode.PERSIAN,
            "ne" to LanguageCode.NEPALI,
            "nep" to LanguageCode.NEPALI,
            "si" to LanguageCode.SINHALA,
            "sin" to LanguageCode.SINHALA,
            "vi" to LanguageCode.VIETNAMESE,
            "vie" to LanguageCode.VIETNAMESE,
            "th" to LanguageCode.THAI,
            "tha" to LanguageCode.THAI,
            "pl" to LanguageCode.POLISH,
            "pol" to LanguageCode.POLISH,
            "nl" to LanguageCode.DUTCH,
            "nld" to LanguageCode.DUTCH,
            "dut" to LanguageCode.DUTCH,
            "ukr" to LanguageCode.UKRAINIAN
        )

        val BROADCASTER_DICTIONARY: List<Pair<String, LanguageCode>> = listOf(
            // English (Indian Viacom18 / Network18 flagship English GEC)
            "colors infinity" to LanguageCode.ENGLISH,

            // Hindi
            "times now navbharat" to LanguageCode.HINDI,
            "republic bharat" to LanguageCode.HINDI,
            "good news today" to LanguageCode.HINDI,
            "sony entertainment" to LanguageCode.HINDI,
            "tv9 bharatvarsh" to LanguageCode.HINDI,
            "colors cineplex" to LanguageCode.HINDI,
            "colors rishtey" to LanguageCode.HINDI,
            "shemaroo umang" to LanguageCode.HINDI,
            "news18 india" to LanguageCode.HINDI,
            "zee classic" to LanguageCode.HINDI,
            "zee anmol" to LanguageCode.HINDI,
            "zee bharat" to LanguageCode.HINDI,
            "zee cinema" to LanguageCode.HINDI,
            "star bharat" to LanguageCode.HINDI,
            "b4u movies" to LanguageCode.HINDI,
            "b4u music" to LanguageCode.HINDI,
            "b4u kadak" to LanguageCode.HINDI,
            "dd national" to LanguageCode.HINDI,
            "dd bharati" to LanguageCode.HINDI,
            "ndtv india" to LanguageCode.HINDI,
            "star plus" to LanguageCode.HINDI,
            "star gold" to LanguageCode.HINDI,
            "star utsav" to LanguageCode.HINDI,
            "sony sab" to LanguageCode.HINDI,
            "sony max" to LanguageCode.HINDI,
            "sony wah" to LanguageCode.HINDI,
            "sony pal" to LanguageCode.HINDI,
            "sony yay" to LanguageCode.HINDI,
            "sony set" to LanguageCode.HINDI,
            "zee action" to LanguageCode.HINDI,
            "zee news" to LanguageCode.HINDI,
            "abp news" to LanguageCode.HINDI,
            "india tv" to LanguageCode.HINDI,
            "shemaroo" to LanguageCode.HINDI,
            "dd kisan" to LanguageCode.HINDI,
            "dd sports" to LanguageCode.HINDI,
            "dd news" to LanguageCode.HINDI,
            "doordarshan" to LanguageCode.HINDI,
            "aaj tak" to LanguageCode.HINDI,
            "sanskar" to LanguageCode.HINDI,
            "mastiii" to LanguageCode.HINDI,
            "dangal" to LanguageCode.HINDI,
            "aastha" to LanguageCode.HINDI,
            "zee tv" to LanguageCode.HINDI,
            "&pictures" to LanguageCode.HINDI,
            "colors" to LanguageCode.HINDI,
            "and tv" to LanguageCode.HINDI,
            "&tv" to LanguageCode.HINDI,
            "9xm" to LanguageCode.HINDI,
            "zoom" to LanguageCode.HINDI,

            // Tamil
            "puthiya thalaimurai" to LanguageCode.TAMIL,
            "news18 tamil" to LanguageCode.TAMIL,
            "polimer news" to LanguageCode.TAMIL,
            "kalaignar tv" to LanguageCode.TAMIL,
            "vijay takkar" to LanguageCode.TAMIL,
            "vijay super" to LanguageCode.TAMIL,
            "dd podhigai" to LanguageCode.TAMIL,
            "adithya tv" to LanguageCode.TAMIL,
            "colors tamil" to LanguageCode.TAMIL,
            "thanthi tv" to LanguageCode.TAMIL,
            "captain tv" to LanguageCode.TAMIL,
            "star vijay" to LanguageCode.TAMIL,
            "zee thirai" to LanguageCode.TAMIL,
            "zee tamil" to LanguageCode.TAMIL,
            "sun music" to LanguageCode.TAMIL,
            "jaya plus" to LanguageCode.TAMIL,
            "isaiaruvi" to LanguageCode.TAMIL,
            "sirippoli" to LanguageCode.TAMIL,
            "sun news" to LanguageCode.TAMIL,
            "sun life" to LanguageCode.TAMIL,
            "vijay tv" to LanguageCode.TAMIL,
            "dd tamil" to LanguageCode.TAMIL,
            "jaya tv" to LanguageCode.TAMIL,
            "raj tv" to LanguageCode.TAMIL,
            "sun tv" to LanguageCode.TAMIL,
            "ktv" to LanguageCode.TAMIL,

            // Telugu
            "abn andhra jyothi" to LanguageCode.TELUGU,
            "etv telangana" to LanguageCode.TELUGU,
            "etv abhiruchi" to LanguageCode.TELUGU,
            "etv andhra" to LanguageCode.TELUGU,
            "etv cinema" to LanguageCode.TELUGU,
            "gemini movies" to LanguageCode.TELUGU,
            "gemini comedy" to LanguageCode.TELUGU,
            "gemini music" to LanguageCode.TELUGU,
            "gemini life" to LanguageCode.TELUGU,
            "dd saptagiri" to LanguageCode.TELUGU,
            "zee cinemalu" to LanguageCode.TELUGU,
            "dd yadagiri" to LanguageCode.TELUGU,
            "maa movies" to LanguageCode.TELUGU,
            "etv telugu" to LanguageCode.TELUGU,
            "tv5 telugu" to LanguageCode.TELUGU,
            "tv9 telugu" to LanguageCode.TELUGU,
            "ntv telugu" to LanguageCode.TELUGU,
            "zee telugu" to LanguageCode.TELUGU,
            "gemini tv" to LanguageCode.TELUGU,
            "sakshi tv" to LanguageCode.TELUGU,
            "maa music" to LanguageCode.TELUGU,
            "etv plus" to LanguageCode.TELUGU,
            "etv life" to LanguageCode.TELUGU,
            "star maa" to LanguageCode.TELUGU,
            "maa gold" to LanguageCode.TELUGU,
            "v6 news" to LanguageCode.TELUGU,
            "maa tv" to LanguageCode.TELUGU,

            // Malayalam
            "mazhavil manorama" to LanguageCode.MALAYALAM,
            "mathrubhumi news" to LanguageCode.MALAYALAM,
            "asianet movies" to LanguageCode.MALAYALAM,
            "manorama news" to LanguageCode.MALAYALAM,
            "asianet news" to LanguageCode.MALAYALAM,
            "asianet plus" to LanguageCode.MALAYALAM,
            "surya movies" to LanguageCode.MALAYALAM,
            "surya comedy" to LanguageCode.MALAYALAM,
            "dd malayalam" to LanguageCode.MALAYALAM,
            "surya music" to LanguageCode.MALAYALAM,
            "zee keralam" to LanguageCode.MALAYALAM,
            "kaumudy tv" to LanguageCode.MALAYALAM,
            "reporter tv" to LanguageCode.MALAYALAM,
            "flowers tv" to LanguageCode.MALAYALAM,
            "kairali tv" to LanguageCode.MALAYALAM,
            "amrita tv" to LanguageCode.MALAYALAM,
            "surya tv" to LanguageCode.MALAYALAM,
            "mediaone" to LanguageCode.MALAYALAM,
            "asianet" to LanguageCode.MALAYALAM,
            "we tv malayalam" to LanguageCode.MALAYALAM,
            "kairali we" to LanguageCode.MALAYALAM,

            // Kannada
            "colors kannada" to LanguageCode.KANNADA,
            "udaya movies" to LanguageCode.KANNADA,
            "udaya comedy" to LanguageCode.KANNADA,
            "suvarna news" to LanguageCode.KANNADA,
            "suvarna plus" to LanguageCode.KANNADA,
            "colors super" to LanguageCode.KANNADA,
            "udaya music" to LanguageCode.KANNADA,
            "star suvarna" to LanguageCode.KANNADA,
            "zee kannada" to LanguageCode.KANNADA,
            "zee picchar" to LanguageCode.KANNADA,
            "tv9 kannada" to LanguageCode.KANNADA,
            "dd chandana" to LanguageCode.KANNADA,
            "kasturi tv" to LanguageCode.KANNADA,
            "public tv" to LanguageCode.KANNADA,
            "udaya tv" to LanguageCode.KANNADA,

            // Bengali
            "zee bangla cinema" to LanguageCode.BENGALI,
            "calcutta news" to LanguageCode.BENGALI,
            "news18 bangla" to LanguageCode.BENGALI,
            "sangeet bangla" to LanguageCode.BENGALI,
            "rupashi bangla" to LanguageCode.BENGALI,
            "jalsha movies" to LanguageCode.BENGALI,
            "zee 24 ghanta" to LanguageCode.BENGALI,
            "colors bangla" to LanguageCode.BENGALI,
            "star jalsha" to LanguageCode.BENGALI,
            "abp ananda" to LanguageCode.BENGALI,
            "zee bangla" to LanguageCode.BENGALI,
            "sun bangla" to LanguageCode.BENGALI,
            "akash aath" to LanguageCode.BENGALI,
            "sony aath" to LanguageCode.BENGALI,
            "dd bangla" to LanguageCode.BENGALI,
            "24 ghanta" to LanguageCode.BENGALI,

            // Marathi
            "pravah picture" to LanguageCode.MARATHI,
            "news18 lokmat" to LanguageCode.MARATHI,
            "colors marathi" to LanguageCode.MARATHI,
            "fakt marathi" to LanguageCode.MARATHI,
            "star pravah" to LanguageCode.MARATHI,
            "zee talkies" to LanguageCode.MARATHI,
            "zee marathi" to LanguageCode.MARATHI,
            "zee 24 taas" to LanguageCode.MARATHI,
            "sony marathi" to LanguageCode.MARATHI,
            "dd sahyadri" to LanguageCode.MARATHI,
            "sun marathi" to LanguageCode.MARATHI,
            "tv9 marathi" to LanguageCode.MARATHI,
            "9x jhakaas" to LanguageCode.MARATHI,
            "abp majha" to LanguageCode.MARATHI,
            "zee yuva" to LanguageCode.MARATHI,
            "saam tv" to LanguageCode.MARATHI,
            "maiboli" to LanguageCode.MARATHI,

            // Punjabi
            "ptc punjabi gold" to LanguageCode.PUNJABI,
            "ptc punjabi" to LanguageCode.PUNJABI,
            "ptc chak de" to LanguageCode.PUNJABI,
            "zee punjabi" to LanguageCode.PUNJABI,
            "balle balle" to LanguageCode.PUNJABI,
            "dd punjabi" to LanguageCode.PUNJABI,
            "9x tashan" to LanguageCode.PUNJABI,
            "ptc music" to LanguageCode.PUNJABI,
            "ptc news" to LanguageCode.PUNJABI,
            "mh1 news" to LanguageCode.PUNJABI,
            "pitaara" to LanguageCode.PUNJABI,
            "mh1" to LanguageCode.PUNJABI,

            // Gujarati
            "colors gujarati cinema" to LanguageCode.GUJARATI,
            "colors gujarati" to LanguageCode.GUJARATI,
            "zee 24 kalak" to LanguageCode.GUJARATI,
            "tv9 gujarati" to LanguageCode.GUJARATI,
            "vtv gujarati" to LanguageCode.GUJARATI,
            "sandesh news" to LanguageCode.GUJARATI,
            "abp asmita" to LanguageCode.GUJARATI,
            "dd girnar" to LanguageCode.GUJARATI,
            "gstv" to LanguageCode.GUJARATI,

            // Odia
            "nandighosha tv" to LanguageCode.ODIA,
            "sidharth gold" to LanguageCode.ODIA,
            "tarang music" to LanguageCode.ODIA,
            "colors odia" to LanguageCode.ODIA,
            "zee sarthak" to LanguageCode.ODIA,
            "sidharth tv" to LanguageCode.ODIA,
            "news18 odia" to LanguageCode.ODIA,
            "kalinga tv" to LanguageCode.ODIA,
            "manjari tv" to LanguageCode.ODIA,
            "kanak news" to LanguageCode.ODIA,
            "argus news" to LanguageCode.ODIA,
            "prarthana" to LanguageCode.ODIA,
            "alankar" to LanguageCode.ODIA,
            "dd odia" to LanguageCode.ODIA,
            "tarang" to LanguageCode.ODIA,
            "otv" to LanguageCode.ODIA,

            // Urdu
            "gulistan news" to LanguageCode.URDU,
            "tehzeeb tv" to LanguageCode.URDU,
            "zee salaam" to LanguageCode.URDU,
            "munsif tv" to LanguageCode.URDU,
            "dd kashir" to LanguageCode.URDU,
            "etv urdu" to LanguageCode.URDU,
            "4tv news" to LanguageCode.URDU,
            "dd urdu" to LanguageCode.URDU,

            // Assamese
            "dd north east" to LanguageCode.ASSAMESE,
            "news18 assam" to LanguageCode.ASSAMESE,
            "pratidintime" to LanguageCode.ASSAMESE,
            "assam talks" to LanguageCode.ASSAMESE,
            "prag news" to LanguageCode.ASSAMESE,
            "ramdhenu" to LanguageCode.ASSAMESE,
            "rengoni" to LanguageCode.ASSAMESE,
            "spandan" to LanguageCode.ASSAMESE,
            "dy 365" to LanguageCode.ASSAMESE,
            "jonack" to LanguageCode.ASSAMESE,
            "nk tv" to LanguageCode.ASSAMESE,
            "rang" to LanguageCode.ASSAMESE,

            // Bhojpuri
            "filamchi bhojpuri" to LanguageCode.BHOJPURI,
            "sangeet bhojpuri" to LanguageCode.BHOJPURI,
            "b4u bhojpuri" to LanguageCode.BHOJPURI,
            "zee bhojpuri" to LanguageCode.BHOJPURI,
            "zee ganga" to LanguageCode.BHOJPURI,
            "big ganga" to LanguageCode.BHOJPURI,
            "dd bihar" to LanguageCode.BHOJPURI,
            "biskope" to LanguageCode.BHOJPURI,
            "dabangg" to LanguageCode.BHOJPURI,
            "mahuaa" to LanguageCode.BHOJPURI
        )

        val COMPILED_ANCHORED_BROADCASTER_RULES: List<Pair<Regex, LanguageCode>> = listOf(
            Regex("^24 news(?:\\s+(?:hd|sd|fhd|uhd|4k|malayalam|live|\\(hd\\)|\\[hd\\]))*$") to LanguageCode.MALAYALAM
        )

        val COMPILED_BROADCASTER_RULES: List<Pair<Regex, LanguageCode>> = BROADCASTER_DICTIONARY
            .sortedByDescending { it.first.length }
            .map { (pattern, lang) ->
                Regex("(?<![a-z0-9])${Regex.escape(pattern)}(?![a-z0-9])") to lang
            }
    }
}
