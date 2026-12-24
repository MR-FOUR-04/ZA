package eu.kanade.domain.source.anime.interactor

import eu.kanade.domain.source.service.SourceLanguagePolicy
import eu.kanade.domain.source.service.SourcePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import tachiyomi.domain.source.anime.model.AnimeSource
import tachiyomi.domain.source.anime.model.Pin
import tachiyomi.domain.source.anime.model.Pins
import tachiyomi.domain.source.anime.repository.AnimeSourceRepository
import tachiyomi.source.local.entries.anime.LocalAnimeSource

class GetEnabledAnimeSources(
    private val repository: AnimeSourceRepository,
    private val preferences: SourcePreferences,
) {

    fun subscribe(): Flow<List<AnimeSource>> {
        return combine(
            preferences.pinnedAnimeSources().changes(),
            preferences.enabledLanguages().changes(),
            preferences.disabledAnimeSources().changes(),
            preferences.lastUsedAnimeSource().changes(),
            repository.getAnimeSources(),
        ) { pinnedSourceIds, enabledLanguages, disabledSources, lastUsedSource, sources ->
            // Source discovery is English first, Arabic
            // second. Intersecting here also neutralizes
            // stored or restored preferences containing
            // other languages; regional variants count as
            // their base language (en-US, ar-EG).
            val enabledLanguageKeys = SourceLanguagePolicy.intersectEnabled(enabledLanguages)
            sources
                .filter {
                    // An unreadable code excludes the source
                    // instead of failing the whole
                    // enabled-sources flow. The local source
                    // is always exempt from the language gate.
                    runCatching {
                        SourceLanguagePolicy.isEnabledFor(it.lang, enabledLanguageKeys)
                    }.getOrDefault(false) ||
                        it.id == LocalAnimeSource.ID
                }
                .filterNot { it.id.toString() in disabledSources }
                .sortedWith(
                    compareBy<AnimeSource> { SourceLanguagePolicy.rank(it.lang) }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
                )
                .flatMap {
                    val flag = if ("${it.id}" in pinnedSourceIds) Pins.pinned else Pins.unpinned
                    val source = it.copy(pin = flag)
                    val toFlatten = mutableListOf(source)
                    if (source.id == lastUsedSource) {
                        toFlatten.add(source.copy(isUsedLast = true, pin = source.pin - Pin.Actual))
                    }
                    toFlatten
                }
        }
            .distinctUntilChanged()
    }
}
