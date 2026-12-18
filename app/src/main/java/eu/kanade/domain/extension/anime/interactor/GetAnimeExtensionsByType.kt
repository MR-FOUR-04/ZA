package eu.kanade.domain.extension.anime.interactor

import eu.kanade.domain.extension.anime.model.AnimeExtensions
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

class GetAnimeExtensionsByType(
    private val preferences: SourcePreferences,
    private val extensionManager: AnimeExtensionManager,
) {

    fun subscribe(): Flow<AnimeExtensions> {
        return combine(
            preferences.enabledLanguages().changes(),
            preferences.showNsfwSource().changes(),
            extensionManager.installedExtensionsFlow,
            extensionManager.untrustedExtensionsFlow,
            extensionManager.availableExtensionsFlow,
        ) { enabledLanguages, showNsfwSources, _installed, _untrusted, _available ->
            // Installed extensions always stay visible so users can manage or
            // uninstall what they chose to install. Only discovery is filtered.
            val (updates, installed) = _installed
                .sortedWith(
                    compareBy<AnimeExtension.Installed> { !it.isObsolete }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
                )
                .partition { it.hasUpdate }

            val untrusted = _untrusted
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

            fun notInstalledOrUntrusted(extension: AnimeExtension.Available): Boolean {
                return _installed.none { it.pkgName == extension.pkgName } &&
                    _untrusted.none { it.pkgName == extension.pkgName }
            }
            // Count what each filter hides so the UI can explain "missing"
            // sources instead of dropping them silently.
            val hiddenByContentFilter = _available.count { extension ->
                notInstalledOrUntrusted(extension) && !showNsfwSources && extension.isNsfw
            }
            val hiddenByLanguage = _available.count { extension ->
                notInstalledOrUntrusted(extension) &&
                    (showNsfwSources || !extension.isNsfw) &&
                    if (extension.sources.isEmpty()) {
                        extension.lang !in enabledLanguages
                    } else {
                        extension.sources.none { it.lang in enabledLanguages }
                    }
            }
            val available = _available
                .filter { extension ->
                    notInstalledOrUntrusted(extension) &&
                        (showNsfwSources || !extension.isNsfw)
                }
                .flatMap { ext ->
                    if (ext.sources.isEmpty()) {
                        return@flatMap if (ext.lang in enabledLanguages) listOf(ext) else emptyList()
                    }
                    ext.sources.filter { it.lang in enabledLanguages }
                        .map {
                            ext.copy(
                                name = it.name,
                                lang = it.lang,
                                pkgName = "${ext.pkgName}-${it.id}",
                                sources = listOf(it),
                            )
                        }
                }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

            AnimeExtensions(updates, installed, available, untrusted, hiddenByContentFilter, hiddenByLanguage)
        }
    }
}
