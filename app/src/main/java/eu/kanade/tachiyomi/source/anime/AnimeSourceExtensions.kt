package eu.kanade.tachiyomi.source.anime

import android.graphics.drawable.Drawable
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import tachiyomi.domain.source.anime.model.StubAnimeSource
import tachiyomi.source.local.entries.anime.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

fun AnimeSource.icon(): Drawable? = Injekt.get<AnimeExtensionManager>().getAppIconForSource(this.id)

fun AnimeSource.getPreferenceKey(): String = "source_$id"

fun AnimeSource.toStubSource(): StubAnimeSource = StubAnimeSource(id = id, lang = lang, name = name)

fun AnimeSource.getNameForAnimeInfo(): String {
    val preferences = Injekt.get<SourcePreferences>()
    // Distinct normalized codes: "en" beside a legacy
    // padded "en " is one active language, not two.
    val enabledLanguages = preferences.enabledLanguages().get()
        .map { it.trim().lowercase() }
        .filterNot { it in listOf("all", "other") }
        .toSet()
    val hasOneActiveLanguages = enabledLanguages.size == 1
    val isInEnabledLanguages = lang.trim().lowercase() in enabledLanguages
    return when {
        // For edge cases where user disables a source they got manga of in their library.
        hasOneActiveLanguages && !isInEnabledLanguages -> toString()

        // Hide the language tag when only one language is used.
        hasOneActiveLanguages && isInEnabledLanguages -> name

        else -> toString()
    }
}

fun AnimeSource.isLocalOrStub(): Boolean = isLocal() || this is StubAnimeSource

fun AnimeSource?.isSourceForTorrents(): Boolean {
    if (this == null || this.isLocalOrStub()) return false
    // The extension may have been uninstalled or become untrusted
    // while this source snapshot was on screen.
    return Injekt.get<AnimeExtensionManager>().installedExtensionsFlow.value
        .find { ext -> ext.sources.any { it.id == this.id } }?.isTorrent ?: false
}
