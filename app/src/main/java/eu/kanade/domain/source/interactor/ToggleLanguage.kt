package eu.kanade.domain.source.interactor

import eu.kanade.domain.source.service.SourceLanguagePolicy
import eu.kanade.domain.source.service.SourcePreferences
import tachiyomi.core.common.preference.getAndSet

class ToggleLanguage(
    val preferences: SourcePreferences,
) {

    fun await(language: String) {
        // Normalize so a padded or differently-cased stored code ("en ")
        // toggles the same row the filter screens show for "en".
        val normalized = SourceLanguagePolicy.normalize(language)
        val isEnabled = normalized in preferences.enabledLanguages().get()
            .mapTo(mutableSetOf()) { SourceLanguagePolicy.normalize(it) }
        preferences.enabledLanguages().getAndSet { enabled ->
            val normalizedEnabled = enabled.mapTo(mutableSetOf()) {
                SourceLanguagePolicy.normalize(it)
            }
            if (isEnabled) normalizedEnabled.minus(normalized) else normalizedEnabled.plus(normalized)
        }
    }
}
