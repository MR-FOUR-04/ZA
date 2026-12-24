package eu.kanade.domain.source.manga.interactor

import eu.kanade.domain.source.service.SourceLanguagePolicy
import eu.kanade.domain.source.service.SourcePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import tachiyomi.domain.source.manga.model.Pin
import tachiyomi.domain.source.manga.model.Pins
import tachiyomi.domain.source.manga.model.Source
import tachiyomi.domain.source.manga.repository.MangaSourceRepository
import tachiyomi.source.local.entries.manga.LocalMangaSource

class GetEnabledMangaSources(
    private val repository: MangaSourceRepository,
    private val preferences: SourcePreferences,
) {

    fun subscribe(): Flow<List<Source>> {
        return combine(
            preferences.pinnedMangaSources().changes(),
            preferences.enabledLanguages().changes(),
            combine(
                preferences.disabledMangaSources().changes(),
                preferences.lastUsedMangaSource().changes(),
                // SY -->
                preferences.dataSaverExcludedSources().changes(),
                // SY <--
            ) { a, b, c -> Triple(a, b, c) },
            repository.getMangaSources(),
        ) { pinnedSourceIds, enabledLanguages, (disabledSources, lastUsedSource, excludedFromDataSaver), sources ->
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
                        it.id == LocalMangaSource.ID
                }
                .filterNot { it.id.toString() in disabledSources }
                .sortedWith(
                    compareBy<Source> { SourceLanguagePolicy.rank(it.lang) }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
                )
                .flatMap {
                    val flag = if ("${it.id}" in pinnedSourceIds) Pins.pinned else Pins.unpinned
                    val source = it.copy(
                        pin = flag,
                        // SY -->
                        isExcludedFromDataSaver = it.id.toString() in excludedFromDataSaver,
                        // SY <--
                    )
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
