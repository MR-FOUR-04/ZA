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

    val allowedLanguages: List<String> = listOf("en", "ar", "ko")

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

    /**
     * Whether a source in [language] may browse given the
     * already-intersected [enabledKeys]. A multilingual
     * (`all`) source serves English and Arabic too, so it is
     * enabled whenever either allowed language is; before
     * this it showed in the picker and search yet never in
     * the enabled catalog.
     */
    fun isEnabledFor(language: String?, enabledKeys: Set<String>): Boolean {
        val normalized = normalize(language)
        return normalized in enabledKeys ||
            (normalized == "all" && enabledKeys.isNotEmpty())
    }

    fun intersectEnabled(enabledLanguages: Set<String>): Set<String> {
        return enabledLanguages
            .map(::normalize)
            .filter { it in allowedLanguages }
            .toSet()
    }
}
