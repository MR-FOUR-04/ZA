package eu.kanade.domain.source.service

import java.util.Locale

/**
 * Source-language policy for discovery surfaces.
 *
 * English sources come first and Arabic sources second. Regional
 * variants count as their base language, so `en-US` is English and
 * `ar-EG` is Arabic. This policy does not affect the app UI language.
 */
object SourceLanguagePolicy {

    val allowedLanguages: List<String> = listOf("en", "ar")

    fun normalize(language: String?): String {
        return language
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.substringBefore('-')
            .orEmpty()
    }

    fun isAllowed(language: String?): Boolean {
        return normalize(language) in allowedLanguages
    }

    fun rank(language: String?): Int {
        val index = allowedLanguages.indexOf(normalize(language))
        return if (index >= 0) index else allowedLanguages.size
    }

    fun intersectEnabled(enabledLanguages: Set<String>): Set<String> {
        return enabledLanguages
            .map(::normalize)
            .filter { it in allowedLanguages }
            .toSet()
    }
}
