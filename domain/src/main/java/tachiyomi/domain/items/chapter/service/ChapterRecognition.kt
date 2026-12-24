package tachiyomi.domain.items.chapter.service

/**
 * -R> = regex conversion.
 */
object ChapterRecognition {

    private const val NUMBER_PATTERN = """([0-9]+)(\.[0-9]+)?(\.?[a-z]+)?"""

    /**
     * All cases with Ch.xx
     * Mokushiroku Alice Vol.1 Ch. 4: Misrepresentation -R> 4
     */
    private val basic = Regex("""(?<=ch\.) *$NUMBER_PATTERN""")

    /**
     * Example: Bleach 567: Down With Snowwhite -R> 567
     */
    private val number = Regex(NUMBER_PATTERN)

    /**
     * Regex used to remove unwanted tags
     * Example Prison School 12 v.1 vol004 version1243 volume64 -R> Prison School 12
     */
    private val unwanted = Regex("""\b(?:v|ver|vol|version|volume|season|s)[^a-z]?[0-9]+""")

    /**
     * Regex used to remove unwanted whitespace
     * Example One Piece 12 special -R> One Piece 12special
     */
    private val unwantedWhiteSpace = Regex("""\s(?=extra|special|omake)""")

    /**
     * Explicit chapter markers in the languages sources actually
     * use. This must win over the first-number fallback: a name
     * like "Solo Leveling 2021 - الفصل 137" is chapter 137, not
     * chapter 2021.
     */
    private val explicitChapter = Regex(
        """(?:(?<![a-z])(?:chapter|chap|ch|episode|ep)|الفصل|فصل|الحلقة|حلقة)\s*[.\-_:/#]*\s*$NUMBER_PATTERN""",
    )

    /**
     * Chapter number embedded in a source URL slug, e.g.
     * "/solo-leveling/chapter-137", "/read/ch-137.5" or
     * "/الفصل-137". Used only to repair a missing or suspicious
     * zero number from the name/extension.
     */
    private val urlChapter = Regex(
        """(?:chapter|chap|ch|episode|ep|الفصل|فصل|الحلقة|حلقة)[\-_/+.]*$NUMBER_PATTERN""",
    )

    private fun normalizeDigits(value: String): String = buildString(value.length) {
        for (char in value) {
            append(
                when (char) {
                    in '٠'..'٩' -> '0' + (char - '٠')
                    in '۰'..'۹' -> '0' + (char - '۰')
                    '٫' -> '.'
                    else -> char
                },
            )
        }
    }

    fun parseChapterNumber(
        mangaTitle: String,
        chapterName: String,
        chapterNumber: Double? = null,
        chapterUrl: String? = null,
    ): Double {
        // A positive source-provided number is authoritative. Zero
        // is not: broken extensions stamp 0 on ordinary chapters
        // (the Azora "Chapter 0" that is really chapter 137), so a
        // zero must be repaired from the name or URL when either
        // carries the real number. A genuine prologue named
        // "Chapter 0" with no other number still stays 0.
        if (chapterNumber != null && (chapterNumber == -2.0 || chapterNumber > 0.0)) {
            return chapterNumber
        }

        // Get chapter title with lower case, folding Arabic-Indic
        // and Eastern Arabic digits (١٣٧ / ۱۳۷) to ASCII first.
        val cleanChapterName = normalizeDigits(chapterName).lowercase()
            // Remove manga title from chapter title.
            .replace(normalizeDigits(mangaTitle).lowercase(), "").trim()
            // Remove comma's or hyphens.
            .replace(',', '.')
            .replace('-', '.')
            // Remove unwanted white spaces.
            .replace(unwantedWhiteSpace, "")

        // An explicit marker ("Chapter 137", "الفصل ١٣٧") wins
        // unless a real chapter number already precedes it:
        // "Tokyo ESP 027: Part 002: Chapter 001" is chapter 27,
        // the trailing marker is subtitle text. Volume/season
        // tags and a bare year before the marker do not count
        // as a preceding chapter number.
        explicitChapter.find(cleanChapterName)?.let { match ->
            val prefix = unwanted.replace(
                cleanChapterName.substring(0, match.range.first),
                "",
            )
            val prefixNumbers = number.findAll(prefix).map {
                it.groups[1]?.value?.toIntOrNull()
            }.toList()
            val onlyYearsBefore = prefixNumbers.all { it != null && it in 1900..2099 }
            if (onlyYearsBefore) {
                val explicit = getChapterNumberFromMatch(match)
                if (explicit > 0.0) return explicit
                parseChapterNumberFromUrl(chapterUrl)
                    ?.takeIf { it > 0.0 }
                    ?.let { return it }
                if (chapterNumber == null) return explicit
            }
        }

        val numberMatch = number.findAll(cleanChapterName)

        when {
            numberMatch.none() -> {
                return parseChapterNumberFromUrl(chapterUrl)
                    ?: chapterNumber
                    ?: -1.0
            }

            numberMatch.count() > 1 -> {
                // Remove unwanted tags.
                unwanted.replace(cleanChapterName, "").let { name ->
                    // Check base case ch.xx
                    basic.find(name)?.let { return getChapterNumberFromMatch(it) }

                    // need to find again first number might already removed
                    number.find(name)?.let { first ->
                        val parsed = getChapterNumberFromMatch(first)
                        if (parsed == 0.0) {
                            parseChapterNumberFromUrl(chapterUrl)
                                ?.takeIf { it > 0.0 }
                                ?.let { return it }
                        }
                        return parsed
                    }
                }
            }
        }

        // Return the first number encountered. A lone zero is
        // suspicious when the URL carries a real chapter number,
        // so repair it instead of persisting a false chapter 0.
        val parsed = getChapterNumberFromMatch(numberMatch.first())
        if (parsed == 0.0) {
            parseChapterNumberFromUrl(chapterUrl)?.takeIf { it > 0.0 }?.let { return it }
        }
        return parsed
    }

    private fun parseChapterNumberFromUrl(chapterUrl: String?): Double? {
        if (chapterUrl.isNullOrBlank()) return null
        val cleanUrl = normalizeDigits(chapterUrl).lowercase()
        val match = urlChapter.find(cleanUrl) ?: return null
        return getChapterNumberFromMatch(match)
    }

    /**
     * Check if chapter number is found and return it
     * @param match result of regex
     * @return chapter number if found else null
     */
    private fun getChapterNumberFromMatch(match: MatchResult): Double {
        return match.let {
            val initial = it.groups[1]?.value?.toDouble()!!
            val subChapterDecimal = it.groups[2]?.value
            val subChapterAlpha = it.groups[3]?.value
            val addition = checkForDecimal(subChapterDecimal, subChapterAlpha)
            initial.plus(addition)
        }
    }

    /**
     * Check for decimal in received strings
     * @param decimal decimal value of regex
     * @param alpha alpha value of regex
     * @return decimal/alpha float value
     */
    private fun checkForDecimal(decimal: String?, alpha: String?): Double {
        if (!decimal.isNullOrEmpty()) {
            return decimal.toDouble()
        }

        if (!alpha.isNullOrEmpty()) {
            if (alpha.contains("extra")) {
                return 0.99
            }

            if (alpha.contains("omake")) {
                return 0.98
            }

            if (alpha.contains("special")) {
                return 0.97
            }

            val trimmedAlpha = alpha.trimStart('.')
            if (trimmedAlpha.length == 1) {
                return parseAlphaPostFix(trimmedAlpha[0])
            }
        }

        return 0.0
    }

    /**
     * x.a -> x.1, x.b -> x.2, etc
     */
    private fun parseAlphaPostFix(alpha: Char): Double {
        val number = alpha.code - ('a'.code - 1)
        if (number >= 10) return 0.0
        return number / 10.0
    }
}
