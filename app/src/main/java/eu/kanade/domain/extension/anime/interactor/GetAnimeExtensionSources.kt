package eu.kanade.domain.extension.anime.interactor

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class GetAnimeExtensionSources(
    private val preferences: SourcePreferences,
) {

    fun subscribe(extension: AnimeExtension.Installed): Flow<List<AnimeExtensionSourceItem>> {
        // Identity reads (id, name, lang) run extension code
        // and can throw. Callers invoke subscribe outside
        // their flow catch, so a throw here would escape
        // unhandled; a source that cannot identify itself
        // cannot be displayed or toggled either, so it drops
        // out and the remaining sources list normally.
        val usableSources = extension.sources.filter { source ->
            runCatching {
                source.id
                source.name
                source.lang
            }.isSuccess
        }
        val isMultiSource = usableSources.size > 1
        val isMultiLangSingleSource = isMultiSource &&
            usableSources.mapNotNull { runCatching { it.name }.getOrNull() }
                .distinct().size == 1

        return preferences.disabledAnimeSources().changes().map { disabledSources ->
            usableSources.map { source ->
                AnimeExtensionSourceItem(
                    source = source,
                    enabled = runCatching { source.id.toString() !in disabledSources }
                        .getOrDefault(false),
                    labelAsName = isMultiSource && !isMultiLangSingleSource,
                )
            }
        }
    }
}

data class AnimeExtensionSourceItem(
    val source: AnimeSource,
    val enabled: Boolean,
    val labelAsName: Boolean,
)
