package eu.kanade.tachiyomi.extension.manga.model

import android.graphics.drawable.Drawable
import eu.kanade.tachiyomi.extension.ExtensionLoadFailure
import eu.kanade.tachiyomi.source.MangaSource
import mihon.domain.extension.manga.model.MangaContentWarning
import mihon.domain.extension.manga.model.MangaExtensionStore
import tachiyomi.domain.source.manga.model.StubMangaSource

sealed class MangaExtension {

    abstract val name: String
    abstract val pkgName: String
    abstract val versionName: String
    abstract val versionCode: Long
    abstract val libVersion: Double
    abstract val lang: String?
    abstract val contentWarning: MangaContentWarning

    /**
     * Legacy Boolean view of [contentWarning]: anything not [MangaContentWarning.SAFE]
     * counts as NSFW for discovery purposes, matching the anime side's mapping.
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
        val pkgFactory: String?,
        val sources: List<MangaSource>,
        val icon: Drawable?,
        val hasUpdate: Boolean = false,
        val isObsolete: Boolean = false,
        val isShared: Boolean,
        val store: MangaExtensionStore? = null,
    ) : MangaExtension() {

        /** Index URL of the store this extension is matched to, if any. */
        val repoUrl: String?
            get() = store?.indexUrl
    }

    data class Available(
        override val name: String,
        override val pkgName: String,
        override val versionName: String,
        override val versionCode: Long,
        override val libVersion: Double,
        override val lang: String,
        override val contentWarning: MangaContentWarning,
        val sources: List<MangaSource>,
        val apkUrl: String,
        val iconUrl: String,
        val store: MangaExtensionStore,
        /**
         * False when the store index declared no content warning
         * (UNSPECIFIED, mapped to [MangaContentWarning.SAFE] for
         * listing). The APK itself may still fail closed as NSFW
         * after install, so bulk installs skip unspecified
         * extensions below the ALL tier; manual installs stay.
         */
        val warningSpecified: Boolean = true,
    ) : MangaExtension() {

        data class MangaSource(
            val id: Long,
            val lang: String,
            val name: String,
            val baseUrl: String,
        ) {
            fun toStubSource(): StubMangaSource {
                return StubMangaSource(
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
    ) : MangaExtension()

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
    ) : MangaExtension()
}
