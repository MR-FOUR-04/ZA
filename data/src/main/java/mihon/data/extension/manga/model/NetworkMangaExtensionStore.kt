package mihon.data.extension.manga.model

import android.annotation.SuppressLint
import eu.kanade.tachiyomi.extension.manga.model.MangaExtension
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.protobuf.ProtoNumber
import mihon.domain.extension.manga.model.MangaContentWarning
import mihon.domain.extension.manga.model.MangaExtensionStore
import tachiyomi.domain.source.model.legacyLangOf

@SuppressLint("UnsafeOptInUsageError")
@Serializable
data class NetworkMangaExtensionStore(
    @ProtoNumber(1) val name: String,
    @ProtoNumber(2) val badgeLabel: String,
    @ProtoNumber(3) val signingKey: String,
    @ProtoNumber(4) val contact: Contact,
    @ProtoNumber(5) val iconUrl: String?,
    @ProtoNumber(101) val extensionList: ExtensionList?,
    @ProtoNumber(102) val extensionListUrl: String?,
) : BaseNetworkMangaExtensionStore {
    @Serializable
    data class Contact(
        @ProtoNumber(1) val website: String,
        @ProtoNumber(2) val discord: String?,
    )

    @Serializable
    data class ExtensionList(@ProtoNumber(1) val extensions: List<Extension>)

    @Serializable
    data class Extension(
        @ProtoNumber(1) val name: String,
        @ProtoNumber(2) val packageName: String,
        @ProtoNumber(3) val resources: Resources,
        @ProtoNumber(4) val extensionLib: String,
        @ProtoNumber(5) val versionCode: Long,
        @ProtoNumber(6) val versionName: String,
        @ProtoNumber(7) val contentWarning: ContentWarning,
        @ProtoNumber(8) val sources: List<Source>,
    )

    @Serializable
    data class Resources(
        @ProtoNumber(1) val apkUrl: String,
        @ProtoNumber(2) val iconUrl: String,
    )

    @Serializable
    data class Source(
        @ProtoNumber(1) val id: Long,
        @ProtoNumber(2) val name: String,
        @ProtoNumber(3) val language: String,
        @ProtoNumber(4) val homeUrl: String = "",
        @ProtoNumber(5) val mirrorUrls: List<String> = emptyList(),
        // @ProtoNumber(6) val contentWarning: ContentWarning = ContentWarning.SAFE,
        @ProtoNumber(7) val message: String? = null,
    )

    @Suppress("Unused")
    enum class ContentWarning {
        @ProtoNumber(0)
        @JsonNames("CONTENT_WARNING_UNSPECIFIED")
        UNSPECIFIED,

        @ProtoNumber(1)
        @JsonNames("CONTENT_WARNING_SAFE")
        SAFE,

        @ProtoNumber(2)
        @JsonNames("CONTENT_WARNING_MIXED")
        MIXED,

        @ProtoNumber(3)
        @JsonNames("CONTENT_WARNING_NSFW")
        NSFW,
        ;

        fun toDomain(): MangaContentWarning = MangaContentWarning.fromStoreIndex(ordinal)
    }

    override fun toExtensionStore(indexUrl: String): MangaExtensionStore {
        return MangaExtensionStore(
            indexUrl = indexUrl,
            name = name,
            badgeLabel = badgeLabel,
            signingKey = signingKey,
            contact = MangaExtensionStore.Contact(
                website = contact.website,
                discord = contact.discord,
            ),
            isLegacy = false,
            extensionListUrl = extensionListUrl,
            iconUrl = iconUrl,
        )
    }
}

fun NetworkMangaExtensionStore.ExtensionList.toAvailableExtensions(
    store: MangaExtensionStore,
): List<MangaExtension.Available> {
    return extensions.map { extension ->
        val lang = extension.sources.map { legacyLangOf(it.language) }.toSet()
        MangaExtension.Available(
            name = extension.name,
            pkgName = extension.packageName,
            apkUrl = extension.resources.apkUrl,
            iconUrl = extension.resources.iconUrl,
            libVersion = extension.extensionLib.toDouble(),
            versionCode = extension.versionCode,
            versionName = extension.versionName,
            lang = if (lang.size == 1) lang.first() else "all",
            contentWarning = extension.contentWarning.toDomain(),
            warningSpecified = extension.contentWarning !=
                NetworkMangaExtensionStore.ContentWarning.UNSPECIFIED,
            sources = extension.sources.map { source ->
                MangaExtension.Available.MangaSource(
                    id = source.id,
                    name = source.name,
                    lang = legacyLangOf(source.language),
                    baseUrl = source.homeUrl,
                )
            },
            store = store,
        )
    }
}
