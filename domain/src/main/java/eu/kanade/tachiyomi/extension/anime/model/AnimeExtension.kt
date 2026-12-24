package eu.kanade.tachiyomi.extension.anime.model

import android.graphics.drawable.Drawable
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.extension.ExtensionLoadFailure
import mihon.domain.extension.anime.model.AnimeExtensionStore
import mihon.domain.extension.manga.model.MangaContentWarning
import tachiyomi.domain.source.anime.model.StubAnimeSource

sealed class AnimeExtension {

    abstract val name: String
    abstract val pkgName: String
    abstract val versionName: String
    abstract val versionCode: Long
    abstract val libVersion: Double
    abstract val lang: String?
    abstract val contentWarning: MangaContentWarning
    abstract val isTorrent: Boolean

    /**
     * Legacy Boolean view of [contentWarning]: anything not
     * [MangaContentWarning.SAFE] counts as NSFW for badge
     * purposes, matching the manga side's mapping. Tier
     * decisions must read [contentWarning] directly — MIXED is
     * visible below ALL even though this view reads true.
     */
    val isNsfw: Boolean
        get() = contentWarning != MangaContentWarning.SAFE

    data class Installed(
        override val name: String,
        override val pkgName: String,
        override val versionName: String,
        override val versionCode: Long,
        override val libVersion: Double,
        override val lang: String,
        override val contentWarning: MangaContentWarning,
        override val isTorrent: Boolean,
        val pkgFactory: String?,
        val sources: List<AnimeSource>,
        val icon: Drawable?,
        val hasUpdate: Boolean = false,
        val isObsolete: Boolean = false,
        val isShared: Boolean,
        val store: AnimeExtensionStore? = null,
    ) : AnimeExtension()

    data class Available(
        override val name: String,
        override val pkgName: String,
        override val versionName: String,
        override val versionCode: Long,
        override val libVersion: Double,
        override val lang: String,
        override val contentWarning: MangaContentWarning,
        override val isTorrent: Boolean,
        val sources: List<AnimeSource>,
        val apkUrl: String,
        val iconUrl: String,
        val store: AnimeExtensionStore,
        /**
         * False when the store index declared no content warning
         * (UNSPECIFIED, listed as SAFE). The APK itself may
         * still fail closed as NSFW after install, so bulk
         * installs skip unspecified extensions below the ALL
         * tier; manual installs stay.
         */
        val warningSpecified: Boolean = true,
    ) : AnimeExtension() {

        data class AnimeSource(
            val id: Long,
            val lang: String,
            val name: String,
            val baseUrl: String,
        ) {
            fun toStubSource(): StubAnimeSource {
                return StubAnimeSource(
                    id = this.id,
                    lang = this.lang,
                    name = this.name,
                )
            }
        }
    }

    data class Untrusted(
        override val name: String,
        override val pkgName: String,
        override val versionName: String,
        override val versionCode: Long,
        override val libVersion: Double,
        val signatureHash: String,
        override val lang: String? = null,
        override val contentWarning: MangaContentWarning = MangaContentWarning.SAFE,
        override val isTorrent: Boolean = false,
    ) : AnimeExtension()

    /**
     * Installed on the device but failed to load (unsupported
     * library version, unsigned, or broken source classes).
     * Kept visible so the user can see why its sources are
     * missing and uninstall it; never provides sources.
     */
    data class Failed(
        override val name: String,
        override val pkgName: String,
        override val versionName: String,
        override val versionCode: Long,
        override val libVersion: Double,
        val failure: ExtensionLoadFailure,
        val isShared: Boolean,
        override val lang: String? = null,
        override val contentWarning: MangaContentWarning = MangaContentWarning.SAFE,
        override val isTorrent: Boolean = false,
    ) : AnimeExtension()
}
