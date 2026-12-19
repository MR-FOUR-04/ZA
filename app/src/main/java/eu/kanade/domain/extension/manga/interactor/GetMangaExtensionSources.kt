package eu.kanade.domain.extension.manga.interactor

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.manga.model.MangaExtension
import eu.kanade.tachiyomi.source.MangaSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class GetExtensionSources(
    private val preferences: SourcePreferences,
) {

    fun subscribe(extension: MangaExtension.Installed): Flow<List<MangaExtensionSourceItem>> {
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

        return preferences.disabledMangaSources().changes().map { disabledSources ->
            usableSources.map { source ->
                MangaExtensionSourceItem(
                    source = source,
                    enabled = runCatching { source.id.toString() !in disabledSources }
                        .getOrDefault(false),
                    labelAsName = isMultiSource && !isMultiLangSingleSource,
                )
            }
        }
    }
}

data class MangaExtensionSourceItem(
    val source: MangaSource,
    val enabled: Boolean,
    val labelAsName: Boolean,
)
