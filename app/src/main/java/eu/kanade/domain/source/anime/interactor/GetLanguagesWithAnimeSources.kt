package eu.kanade.domain.source.anime.interactor

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.util.system.LocaleHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import tachiyomi.domain.source.anime.model.AnimeSource
import tachiyomi.domain.source.anime.repository.AnimeSourceRepository
import java.util.SortedMap

class GetLanguagesWithAnimeSources(
    private val repository: AnimeSourceRepository,
    private val preferences: SourcePreferences,
) {

    fun subscribe(): Flow<SortedMap<String, List<AnimeSource>>> {
        return combine(
            preferences.enabledLanguages().changes(),
            preferences.disabledAnimeSources().changes(),
            repository.getOnlineAnimeSources(),
        ) { enabledLanguage, disabledSource, onlineSources ->
            val sortedSources = onlineSources.sortedWith(
                compareBy<AnimeSource> { it.id.toString() in disabledSource }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
            )

            // Group by normalized language code so a source reporting a padded
            // or differently-cased lang ("en ", " EN") merges into the same row
            // as "en" instead of showing a duplicate identically-labeled entry.
            val enabledKeys = enabledLanguage.mapTo(mutableSetOf()) { it.trim().lowercase() }
            sortedSources
                .groupBy { it.lang.trim().lowercase() }
                .toSortedMap(
                    compareBy<String> { it !in enabledKeys }.then(LocaleHelper.comparator),
                )
        }
    }
}
