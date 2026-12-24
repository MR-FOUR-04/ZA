package eu.kanade.domain.source.manga.interactor

import eu.kanade.domain.source.service.SourceLanguagePolicy
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.util.system.LocaleHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import tachiyomi.domain.source.manga.model.Source
import tachiyomi.domain.source.manga.repository.MangaSourceRepository
import java.util.SortedMap

class GetLanguagesWithMangaSources(
    private val repository: MangaSourceRepository,
    private val preferences: SourcePreferences,
) {

    fun subscribe(): Flow<SortedMap<String, List<Source>>> {
        return combine(
            preferences.enabledLanguages().changes(),
            preferences.disabledMangaSources().changes(),
            repository.getOnlineMangaSources(),
        ) { enabledLanguage, disabledSource, onlineSources ->
            val sortedSources = onlineSources.sortedWith(
                compareBy<Source> { it.id.toString() in disabledSource }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
            )

            // Group by normalized language code so a source reporting a padded
            // or differently-cased lang ("en ", " EN") merges into the same row
            // as "en" instead of showing a duplicate identically-labeled entry.
            val enabledKeys = enabledLanguage.mapTo(mutableSetOf()) {
                SourceLanguagePolicy.normalize(it)
            }
            // Only policy languages get a toggle row: enabling
            // any other language changed nothing (the enabled
            // catalog intersects to English/Arabic), and
            // regional variants (en-US) merge into their base
            // row instead of duplicating it. Multilingual
            // sources follow the English/Arabic toggles and
            // are managed per source in the Sources room.
            sortedSources
                .filter { SourceLanguagePolicy.isAllowed(it.lang) }
                .groupBy { SourceLanguagePolicy.normalize(it.lang) }
                .toSortedMap(
                    compareBy<String> { it !in enabledKeys }.then(LocaleHelper.comparator),
                )
        }
    }
}
