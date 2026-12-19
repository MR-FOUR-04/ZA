package eu.kanade.domain.extension.manga.interactor

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.util.system.LocaleHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

class GetMangaExtensionLanguages(
    private val preferences: SourcePreferences,
    private val extensionManager: MangaExtensionManager,
) {
    fun subscribe(): Flow<List<String>> {
        return combine(
            preferences.enabledLanguages().changes(),
            extensionManager.availableExtensionsFlow,
        ) { enabledLanguage, availableExtensions ->
            val enabled = enabledLanguage.mapTo(mutableSetOf()) { it.trim().lowercase() }
            availableExtensions
                .flatMap { ext ->
                    if (ext.sources.isEmpty()) {
                        listOf(ext.lang)
                    } else {
                        ext.sources.map { it.lang }
                    }
                }
                // One row per language: codes differing only
                // by padding or case ("en " beside "en") are
                // the same language, published under the
                // normalized code the enabled set compares
                // against — never two English rows, one of
                // them unchecked.
                .map { it.trim().lowercase() }
                .distinct()
                .sortedWith(
                    compareBy<String> { it !in enabled }.then(LocaleHelper.comparator),
                )
        }
    }
}
