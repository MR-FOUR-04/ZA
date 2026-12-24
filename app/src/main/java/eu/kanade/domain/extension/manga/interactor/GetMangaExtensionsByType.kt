package eu.kanade.domain.extension.manga.interactor

import eu.kanade.domain.extension.manga.model.MangaExtensions
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.extension.manga.model.MangaExtension
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

class GetMangaExtensionsByType(
    private val preferences: SourcePreferences,
    private val extensionManager: MangaExtensionManager,
) {

    fun subscribe(): Flow<MangaExtensions> {
        return combine(
            preferences.enabledLanguages().changes(),
            preferences.mangaContentTierChanges(),
            extensionManager.installedExtensionsFlow,
            extensionManager.untrustedExtensionsFlow,
            extensionManager.availableExtensionsFlow,
        ) { enabledLanguages, contentTier, _installed, _untrusted, _available ->
            // Installed extensions always stay visible so users can manage or
            // uninstall what they chose to install. Only discovery is filtered.
            val (updates, installed) = _installed
                .sortedWith(
                    compareBy<MangaExtension.Installed> { !it.isObsolete }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
                )
                .partition { it.hasUpdate }

            val untrusted = _untrusted
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

            // Discovery shows SAFE and MIXED by default; NSFW follows the
            // user's content tier. An available entry is hidden when the same
            // package is installed from the same signing store (a copy from
            // another store stays installable, matching Mihon).
            val enabledWarnings = contentTier.enabledWarnings()
            fun notInstalledOrUntrusted(extension: MangaExtension.Available): Boolean {
                return _installed.none {
                    val installedStore = it.store
                    it.pkgName == extension.pkgName &&
                        (installedStore == null || installedStore.signingKey == extension.store.signingKey)
                } &&
                    _untrusted.none { it.pkgName == extension.pkgName }
            }
            // Language codes compare normalized (trimmed, lowercased) on
            // both sides, matching the Discover/search gates: a store
            // shipping "en " must be covered by enabling "en", and a
            // legacy stored "en " must keep covering "en" sources.
            val enabledLanguageKeys = enabledLanguages
                .mapTo(mutableSetOf()) { it.trim().lowercase() }
            fun isLanguageEnabled(lang: String): Boolean =
                lang.trim().lowercase() in enabledLanguageKeys

            // Count what each filter hides so the UI can explain "missing"
            // sources instead of dropping them silently.
            val hiddenByContentFilter = _available.count { extension ->
                notInstalledOrUntrusted(extension) && extension.contentWarning !in enabledWarnings
            }
            val hiddenByLanguage = _available.count { extension ->
                notInstalledOrUntrusted(extension) &&
                    extension.contentWarning in enabledWarnings &&
                    if (extension.sources.isEmpty()) {
                        !isLanguageEnabled(extension.lang)
                    } else {
                        extension.sources.none { isLanguageEnabled(it.lang) }
                    }
            }
            val available = _available
                .filter { extension ->
                    notInstalledOrUntrusted(extension) &&
                        extension.contentWarning in enabledWarnings
                }
                .flatMap { ext ->
                    if (ext.sources.isEmpty()) {
                        return@flatMap if (isLanguageEnabled(ext.lang)) listOf(ext) else emptyList()
                    }
                    ext.sources.filter { isLanguageEnabled(it.lang) }
                        .map {
                            ext.copy(
                                name = it.name,
                                lang = it.lang,
                                pkgName = "${ext.pkgName}-${it.id}",
                                sources = listOf(it),
                            )
                        }
                }
                // A store index listing one source id twice in an
                // extension explodes to two equal items; dedupe by
                // the exploded identity so list keys stay unique
                // by construction.
                .distinctBy { it.pkgName }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

            MangaExtensions(updates, installed, available, untrusted, hiddenByContentFilter, hiddenByLanguage)
        }.combine(extensionManager.failedExtensionsFlow) { extensions, failed ->
            // A failed package also listed as available would show
            // twice (broken row + install row); the failed row is
            // the one with the reason and the uninstall action.
            // Available pkgNames are exploded per source as
            // "<pkg>-<sourceId>", hence the prefix check.
            val failedPkgs = failed.map { it.pkgName }
            extensions.copy(
                available = extensions.available.filterNot { available ->
                    failedPkgs.any { pkg ->
                        available.pkgName == pkg || available.pkgName.startsWith("$pkg-")
                    }
                },
                failed = failed.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }),
            )
        }
    }
}
