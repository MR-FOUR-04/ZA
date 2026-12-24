package eu.kanade.tachiyomi.extension.manga.util

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import dalvik.system.PathClassLoader
import eu.kanade.domain.extension.manga.interactor.TrustMangaExtension
import eu.kanade.tachiyomi.extension.ExtensionLoadFailure
import eu.kanade.tachiyomi.extension.manga.model.MangaExtension
import eu.kanade.tachiyomi.extension.manga.model.MangaLoadResult
import eu.kanade.tachiyomi.source.MangaSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceFactory
import eu.kanade.tachiyomi.util.lang.Hash
import eu.kanade.tachiyomi.util.system.ChildFirstPathClassLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import logcat.LogPriority
import mihon.domain.extension.manga.model.MangaContentWarning
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.source.model.legacyLangOf
import uy.kohesive.injekt.injectLazy
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Class that handles the loading of the extensions. Supports two kinds of extensions:
 *
 * 1. Shared extension: This extension is installed to the system with package
 * installer, so other variants of Tachiyomi/Aniyomi and its forks can also use this extension.
 *
 * 2. Private extension: This extension is put inside private data directory of the
 * running app, so this extension can only be used by the running app and not shared
 * with other apps.
 *
 * When both kinds of extensions are installed with a same package name, shared
 * extension will be used unless the version codes are different. In that case the
 * one with higher version code will be used.
 */
@SuppressLint("PackageManagerGetSignatures")
internal object MangaExtensionLoader {

    private val trustExtension: TrustMangaExtension by injectLazy()

    private const val EXTENSION_FEATURE = "tachiyomi.extension"
    private const val METADATA_SOURCE_CLASS = "tachiyomi.extension.class"
    private const val METADATA_SOURCE_FACTORY = "tachiyomi.extension.factory"
    private const val METADATA_NSFW = "tachiyomi.extension.nsfw"
    private const val METADATA_NAME = "tachiyomix.name"
    private const val METADATA_EXTENSION_LIB = "tachiyomix.extensionLib"
    private const val METADATA_CONTENT_WARNING = "tachiyomix.contentWarning"

    /**
     * Lib versions accepted during the 1.6 transition: legacy 1.4/1.5
     * extensions (lib parsed from `versionName`) keep loading alongside
     * lib 1.6 extensions (`tachiyomix.extensionLib` metadata).
     */
    val SUPPORTED_LIB_VERSIONS = listOf(1.4, 1.5, 1.6)

    @Suppress("DEPRECATION")
    private val PACKAGE_FLAGS = PackageManager.GET_CONFIGURATIONS or
        PackageManager.GET_META_DATA or
        PackageManager.GET_SIGNATURES or
        (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0)

    private const val PRIVATE_EXTENSION_EXTENSION = "ext"

    private fun getPrivateExtensionDir(context: Context) = File(context.filesDir, "exts")

    fun installPrivateExtensionFile(
        context: Context,
        file: File,
        isCancelled: () -> Boolean = { false },
    ): Boolean {
        val extension = context.packageManager.getPackageArchiveInfo(
            file.absolutePath,
            PACKAGE_FLAGS,
        )
            ?.takeIf { isPackageAnExtension(it) } ?: return false
        val currentExtension = getMangaExtensionPackageInfoFromPkgName(
            context,
            extension.packageName,
        )

        if (currentExtension != null) {
            if (PackageInfoCompat.getLongVersionCode(extension) <
                PackageInfoCompat.getLongVersionCode(currentExtension)
            ) {
                logcat(LogPriority.ERROR) { "Installed extension version is higher. Downgrading is not allowed." }
                return false
            }

            val extensionSignatures = getSignatures(extension)
            if (extensionSignatures.isNullOrEmpty()) {
                logcat(LogPriority.ERROR) { "Extension to be installed is not signed." }
                return false
            }

            // Fail closed: an installed extension whose
            // signatures cannot be read can never verify a
            // match, so the update is refused, never crashed on.
            val currentSignatures = getSignatures(currentExtension)
            if (currentSignatures.isNullOrEmpty()) {
                logcat(LogPriority.ERROR) { "Installed extension signatures are unreadable." }
                return false
            }

            if (!extensionSignatures.containsAll(currentSignatures)) {
                logcat(LogPriority.ERROR) { "Installed extension signature is not matched." }
                return false
            }
        }

        val dir = getPrivateExtensionDir(context)
        val target = File(
            dir,
            "${extension.packageName}.$PRIVATE_EXTENSION_EXTENSION",
        )
        // Atomic replace: the new archive is copied to a
        // temp file in the same directory, fsynced, marked
        // read-only, then renamed over the target. The old
        // working archive is never deleted or truncated
        // first, so process death, an OEM kill, a full
        // disk, or a cancel mid-copy leaves the old version
        // fully intact — the rename is the single instant
        // the new version becomes visible, whole or not at
        // all. Every failure path deletes only the temp.
        // Unique per invocation: two concurrent installs
        // of the same package (e.g. a resumed run racing
        // a manual one, possibly across processes) must
        // never share a temp file — with a fixed name
        // they would truncate and rename each other's
        // half-copied archive. A stale temp from a dead
        // process is simply never reused; no sweep is
        // needed (and none is safe cross-process).
        val temp = File(
            dir,
            "${extension.packageName}.$PRIVATE_EXTENSION_EXTENSION.${UUID.randomUUID()}.tmp",
        )
        return try {
            // Cancel checks bracket the copy: before it
            // starts, between chunks, and before the
            // rename — a cancelled install leaves the old
            // archive untouched and no temp behind.
            if (isCancelled()) return false
            dir.mkdirs()
            val copied = FileOutputStream(temp).use { output ->
                file.inputStream().use { input ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var cancelled = false
                    while (true) {
                        if (isCancelled()) {
                            cancelled = true
                            break
                        }
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                    !cancelled
                }.also { completed ->
                    if (completed) {
                        output.flush()
                        output.fd.sync()
                    }
                }
            }
            if (!copied || isCancelled()) {
                temp.delete()
                return false
            }
            // Read-only before the rename: Android 14+
            // refuses to load writable dex, and the rename
            // carries the temp's permissions onto the
            // target atomically with its bytes.
            temp.setReadOnly()
            try {
                Files.move(
                    temp.toPath(),
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                // Same-directory move without the atomic
                // flag is still a single rename(2) on
                // Android's filesystems: the target is
                // replaced whole, never truncated first.
                Files.move(
                    temp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
            syncDirectory(dir)
            // Accepted residual: a cancel landing after
            // the rename still installs — the window is
            // now the rename itself, and honest accounting
            // counts the landed package installed, the same
            // accepted class as the commit-exec residual.
            if (currentExtension != null) {
                MangaExtensionInstallReceiver.notifyReplaced(context, extension.packageName)
            } else {
                MangaExtensionInstallReceiver.notifyAdded(context, extension.packageName)
            }
            true
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to copy extension file." }
            temp.delete()
            false
        }
    }

    fun uninstallPrivateExtension(context: Context, pkgName: String) {
        File(getPrivateExtensionDir(context), "$pkgName.$PRIVATE_EXTENSION_EXTENSION").delete()
    }

    /**
     * Best-effort fsync of [dir] after a rename, so the
     * rename itself — not only the file's bytes — survives
     * a power loss. Process death never needed it (the
     * page cache outlives the process); a failure here
     * leaves the rename correct, just not power-loss
     * durable, so it is logged and ignored.
     */
    private fun syncDirectory(dir: File) {
        try {
            val fd = android.system.Os.open(
                dir.absolutePath,
                android.system.OsConstants.O_RDONLY,
                0,
            )
            try {
                android.system.Os.fsync(fd)
            } finally {
                android.system.Os.close(fd)
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to sync private extension directory" }
        }
    }

    /**
     * Return a list of all the available extensions initialized concurrently.
     *
     * @param context The application context.
     */
    fun loadMangaExtensions(context: Context): List<MangaLoadResult> {
        val pkgManager = context.packageManager

        val installedPkgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pkgManager.getInstalledPackages(
                PackageManager.PackageInfoFlags.of(PACKAGE_FLAGS.toLong()),
            )
        } else {
            pkgManager.getInstalledPackages(PACKAGE_FLAGS)
        }

        val sharedExtPkgs = installedPkgs
            .asSequence()
            .filter { isPackageAnExtension(it) }
            .map { MangaExtensionInfo(packageInfo = it, isShared = true) }

        val privateExtPkgs = getPrivateExtensionDir(context)
            .listFiles()
            ?.asSequence()
            ?.filter { it.isFile && it.extension == PRIVATE_EXTENSION_EXTENSION }
            ?.mapNotNull {
                // Just in case, since Android 14+ requires them to be read-only
                if (it.canWrite()) {
                    it.setReadOnly()
                }

                val path = it.absolutePath
                pkgManager.getPackageArchiveInfo(path, PACKAGE_FLAGS)
                    ?.apply { applicationInfo?.fixBasePaths(path) }
            }
            ?.filter { isPackageAnExtension(it) }
            ?.map { MangaExtensionInfo(packageInfo = it, isShared = false) }
            ?: emptySequence()

        val extPkgs = (sharedExtPkgs + privateExtPkgs)
            // Remove duplicates. Shared takes priority than private by default
            .distinctBy { it.packageInfo.packageName }
            // Compare version number
            .mapNotNull { sharedPkg ->
                val privatePkg = privateExtPkgs
                    .singleOrNull { it.packageInfo.packageName == sharedPkg.packageInfo.packageName }
                selectExtensionPackage(sharedPkg, privatePkg)
            }
            .toList()

        if (extPkgs.isEmpty()) return emptyList()

        // Load each extension concurrently and wait for completion.
        // Per-extension loading is total: one malformed extension
        // (a null/throwing language getter, a store DB failure, a
        // broken icon) degrades to a load error for that package
        // alone instead of failing the whole batch and crashing
        // cold start before any UI could uninstall it.
        return runBlocking {
            val deferred = extPkgs.map { extPkg ->
                async {
                    runCatching { loadMangaExtension(context, extPkg) }
                        .getOrElse { e ->
                            if (e is CancellationException) throw e
                            logcat(LogPriority.ERROR, e) {
                                "Extension load error: ${extPkg.packageInfo.packageName}"
                            }
                            MangaLoadResult.Error(
                                MangaExtension.Failed(
                                    name = extPkg.packageInfo.packageName,
                                    pkgName = extPkg.packageInfo.packageName,
                                    versionName = extPkg.packageInfo.versionName.orEmpty(),
                                    versionCode = PackageInfoCompat.getLongVersionCode(extPkg.packageInfo),
                                    libVersion = 0.0,
                                    failure = ExtensionLoadFailure.BROKEN,
                                    isShared = extPkg.isShared,
                                ),
                            )
                        }
                }
            }
            deferred.awaitAll()
        }
    }

    /**
     * Attempts to load an extension from the given package name. It checks if the extension
     * contains the required feature flag before trying to load it.
     */
    suspend fun loadMangaExtensionFromPkgName(context: Context, pkgName: String): MangaLoadResult {
        // Total like the batch loader: the install receiver and
        // the trust flow reach the same throw sites through here,
        // and a malformed extension must degrade to a load error
        // instead of crashing the receiver or the trust tap.
        val extensionPackage = runCatching { getMangaExtensionInfoFromPkgName(context, pkgName) }
            .getOrElse { e ->
                if (e is CancellationException) throw e
                logcat(LogPriority.ERROR, e) { "Extension load error: $pkgName" }
                null
            }
        if (extensionPackage == null) {
            logcat(LogPriority.ERROR) { "Extension package is not found ($pkgName)" }
            return MangaLoadResult.Error()
        }
        return runCatching { loadMangaExtension(context, extensionPackage) }
            .getOrElse { e ->
                if (e is CancellationException) throw e
                logcat(LogPriority.ERROR, e) { "Extension load error: $pkgName" }
                MangaLoadResult.Error(
                    MangaExtension.Failed(
                        name = pkgName,
                        pkgName = pkgName,
                        versionName = extensionPackage.packageInfo.versionName.orEmpty(),
                        versionCode = PackageInfoCompat.getLongVersionCode(extensionPackage.packageInfo),
                        libVersion = 0.0,
                        failure = ExtensionLoadFailure.BROKEN,
                        isShared = extensionPackage.isShared,
                    ),
                )
            }
    }

    fun getMangaExtensionPackageInfoFromPkgName(context: Context, pkgName: String): PackageInfo? {
        return getMangaExtensionInfoFromPkgName(context, pkgName)?.packageInfo
    }

    private fun getMangaExtensionInfoFromPkgName(context: Context, pkgName: String): MangaExtensionInfo? {
        val privateExtensionFile = File(
            getPrivateExtensionDir(context),
            "$pkgName.$PRIVATE_EXTENSION_EXTENSION",
        )
        val privatePkg = if (privateExtensionFile.isFile) {
            context.packageManager.getPackageArchiveInfo(
                privateExtensionFile.absolutePath,
                PACKAGE_FLAGS,
            )
                ?.takeIf { isPackageAnExtension(it) }
                ?.let {
                    it.applicationInfo?.fixBasePaths(privateExtensionFile.absolutePath)
                    MangaExtensionInfo(
                        packageInfo = it,
                        isShared = false,
                    )
                }
        } else {
            null
        }

        val sharedPkg = try {
            context.packageManager.getPackageInfo(pkgName, PACKAGE_FLAGS)
                .takeIf { isPackageAnExtension(it) }
                ?.let {
                    MangaExtensionInfo(
                        packageInfo = it,
                        isShared = true,
                    )
                }
        } catch (error: PackageManager.NameNotFoundException) {
            null
        }

        return selectExtensionPackage(sharedPkg, privatePkg)
    }

    /**
     * Loads an extension
     *
     * @param context The application context.
     * @param extensionInfo The extension to load.
     */
    private suspend fun loadMangaExtension(context: Context, extensionInfo: MangaExtensionInfo): MangaLoadResult {
        val pkgManager = context.packageManager
        val pkgInfo = extensionInfo.packageInfo
        val pkgName = pkgInfo.packageName
        val appInfo = pkgInfo.applicationInfo ?: run {
            logcat(LogPriority.WARN) { "Extension $pkgName has no application info" }
            return MangaLoadResult.Error(
                MangaExtension.Failed(
                    name = pkgName,
                    pkgName = pkgName,
                    versionName = pkgInfo.versionName.orEmpty(),
                    versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo),
                    libVersion = 0.0,
                    failure = ExtensionLoadFailure.BROKEN,
                    isShared = extensionInfo.isShared,
                ),
            )
        }

        // A package without metadata, or without a declared source
        // class, can never load. Reject it here, before any
        // metadata dereference, so one malformed extension fails
        // as a load error instead of crashing the whole load.
        val metaData = appInfo.metaData
        if (metaData == null) {
            logcat(LogPriority.WARN) { "Extension $pkgName has no metadata" }
            return MangaLoadResult.Error(
                MangaExtension.Failed(
                    name = pkgName,
                    pkgName = pkgName,
                    versionName = pkgInfo.versionName.orEmpty(),
                    versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo),
                    libVersion = 0.0,
                    failure = ExtensionLoadFailure.BROKEN,
                    isShared = extensionInfo.isShared,
                ),
            )
        }
        val sourceClasses = metaData.getString(METADATA_SOURCE_CLASS)
        if (sourceClasses.isNullOrBlank()) {
            logcat(LogPriority.WARN) { "Extension $pkgName declares no source class" }
            return MangaLoadResult.Error(
                MangaExtension.Failed(
                    name = pkgName,
                    pkgName = pkgName,
                    versionName = pkgInfo.versionName.orEmpty(),
                    versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo),
                    libVersion = 0.0,
                    failure = ExtensionLoadFailure.BROKEN,
                    isShared = extensionInfo.isShared,
                ),
            )
        }

        val extName = metaData.getString(METADATA_NAME)
            ?: pkgManager.getApplicationLabel(appInfo).toString().substringAfter(
                "Tachiyomi: ",
            )
        val versionName = pkgInfo.versionName
        val versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo)

        // Every rejection below keeps the extension visible as
        // Failed (name + plain reason + uninstall) instead of
        // silently vanishing from the installed list.
        fun fail(failure: ExtensionLoadFailure, lib: Double = 0.0) = MangaLoadResult.Error(
            MangaExtension.Failed(
                name = extName,
                pkgName = pkgName,
                versionName = versionName.orEmpty(),
                versionCode = versionCode,
                libVersion = lib,
                failure = failure,
                isShared = extensionInfo.isShared,
            ),
        )

        if (versionName.isNullOrEmpty()) {
            logcat(LogPriority.WARN) { "Missing versionName for extension $extName" }
            return fail(ExtensionLoadFailure.BROKEN)
        }

        // Validate lib version: tachiyomix metadata (lib 1.6+) first, then
        // the legacy versionName-derived value for 1.4/1.5 extensions.
        val libVersion = metaData.getFloat(METADATA_EXTENSION_LIB)
            ?.takeUnless { it == 0.0f }
            ?.toString()
            ?.toDouble()
            ?: versionName.substringBeforeLast('.').toDoubleOrNull()
        if (libVersion == null || libVersion !in SUPPORTED_LIB_VERSIONS) {
            logcat(LogPriority.WARN) {
                "Lib version is $libVersion, while only version(s) " +
                    "${SUPPORTED_LIB_VERSIONS.joinToString()} are supported"
            }
            return fail(ExtensionLoadFailure.UNSUPPORTED_LIB, libVersion ?: 0.0)
        }

        val signatures = getSignatures(pkgInfo)
        if (signatures.isNullOrEmpty()) {
            logcat(LogPriority.WARN) { "Package $pkgName isn't signed" }
            return fail(ExtensionLoadFailure.UNSIGNED)
        } else if (!trustExtension.isTrusted(pkgInfo, signatures)) {
            val extension = MangaExtension.Untrusted(
                extName,
                pkgName,
                versionName,
                versionCode,
                libVersion,
                signatures.last(),
                contentWarning = contentWarning(appInfo),
            )
            logcat(LogPriority.WARN) { "Extension $pkgName isn't trusted" }
            return MangaLoadResult.Untrusted(extension)
        }

        // No NSFW block here: an installed extension is the user's own choice.
        // Discovery lists stay clean by default via the showNsfwSource preference.
        val contentWarning = contentWarning(appInfo)
        val store = trustExtension.storeFor(signatures)

        val classLoader = try {
            ChildFirstPathClassLoader(appInfo.sourceDir, null, context.classLoader)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Extension load error: $extName ($pkgName)" }
            return fail(ExtensionLoadFailure.BROKEN)
        }

        val sources = sourceClasses
            .split(";")
            .map {
                val sourceClass = it.trim()
                if (sourceClass.startsWith(".")) {
                    pkgInfo.packageName + sourceClass
                } else {
                    sourceClass
                }
            }
            .flatMap {
                try {
                    when (val obj = Class.forName(it, false, classLoader).getDeclaredConstructor().newInstance()) {
                        is MangaSource -> listOf(obj)
                        is Source -> listOf(SourceToMangaSourceAdapter(obj))
                        is SourceFactory -> obj.createSources()
                        else -> throw Exception("Unknown source class type: ${obj.javaClass}")
                    }
                } catch (e: LinkageError) {
                    try {
                        val fallBackClassLoader = PathClassLoader(appInfo.sourceDir, null, context.classLoader)
                        when (
                            val obj = Class.forName(
                                it,
                                false,
                                fallBackClassLoader,
                            ).getDeclaredConstructor().newInstance()
                        ) {
                            is MangaSource -> {
                                listOf(obj)
                            }

                            is Source -> listOf(SourceToMangaSourceAdapter(obj))

                            is SourceFactory -> obj.createSources()

                            else -> throw Exception("Unknown source class type: ${obj.javaClass}")
                        }
                    } catch (e: Throwable) {
                        // Partial load: one broken class in a
                        // multi-source extension must not take
                        // its working sources down with it.
                        logcat(LogPriority.ERROR, e) { "Extension load error: $extName ($it)" }
                        emptyList()
                    }
                } catch (e: Throwable) {
                    logcat(LogPriority.ERROR, e) { "Extension load error: $extName ($it)" }
                    emptyList()
                }
            }

        if (sources.isEmpty()) {
            logcat(LogPriority.ERROR) { "Extension $extName loaded no sources" }
            return fail(ExtensionLoadFailure.BROKEN)
        }

        // Trimmed and lowercased before the legacy mapping
        // and the distinct count: sources shipping "en"
        // and "en " are one language, not two — counting
        // them raw labelled the extension "all". A
        // genuinely multi-language set still reads "all".
        val langs = sources
            .map { legacyLangOf(it.language.trim().lowercase()) }
            .toSet()
        val lang = when (langs.size) {
            0 -> ""
            1 -> langs.first()
            else -> "all"
        }

        val extension = MangaExtension.Installed(
            name = extName,
            pkgName = pkgName,
            versionName = versionName,
            versionCode = versionCode,
            libVersion = libVersion,
            lang = lang,
            contentWarning = contentWarning,
            sources = sources,
            pkgFactory = metaData.getString(METADATA_SOURCE_FACTORY),
            icon = appInfo.loadIcon(pkgManager),
            isShared = extensionInfo.isShared,
            store = store,
        )
        return MangaLoadResult.Success(extension)
    }

    /**
     * Content warning from APK metadata: `tachiyomix.contentWarning`
     * (1 MIXED / 2 NSFW) and the legacy `tachiyomi.extension.nsfw`
     * flag (1 NSFW). The two mappings differ; see
     * [MangaContentWarning]. When both keys are present the more
     * severe signal wins — the same fail-closed OR the anime
     * loader applies — so a legacy NSFW flag is never talked down
     * by a milder content-warning value.
     */
    private fun contentWarning(appInfo: ApplicationInfo): MangaContentWarning {
        // Fail closed: an APK that declares no content warning at
        // all is treated as NSFW, never assumed safe.
        val metaData = appInfo.metaData ?: return MangaContentWarning.NSFW
        val fromContentWarning = if (metaData.containsKey(METADATA_CONTENT_WARNING)) {
            MangaContentWarning.fromApkMetadata(metaData.getInt(METADATA_CONTENT_WARNING))
        } else {
            null
        }
        val fromLegacyNsfw = if (metaData.containsKey(METADATA_NSFW)) {
            MangaContentWarning.fromLegacyNsfw(metaData.getInt(METADATA_NSFW))
        } else {
            null
        }
        // Enum order is severity order (SAFE < MIXED < NSFW).
        return listOfNotNull(fromContentWarning, fromLegacyNsfw)
            .maxByOrNull { it.ordinal } ?: MangaContentWarning.NSFW
    }

    /**
     * Choose which extension package to use based on version code
     *
     * @param shared extension installed to system
     * @param private extension installed to data directory
     */
    private fun selectExtensionPackage(shared: MangaExtensionInfo?, private: MangaExtensionInfo?): MangaExtensionInfo? {
        if (shared == null) return private
        if (private == null) return shared

        return if (PackageInfoCompat.getLongVersionCode(shared.packageInfo) >=
            PackageInfoCompat.getLongVersionCode(private.packageInfo)
        ) {
            shared
        } else {
            private
        }
    }

    /**
     * Returns true if the given package is an extension.
     *
     * @param pkgInfo The package info of the application.
     */
    private fun isPackageAnExtension(pkgInfo: PackageInfo): Boolean {
        return pkgInfo.reqFeatures.orEmpty().any { it.name == EXTENSION_FEATURE }
    }

    /**
     * Returns the signatures of the package or null if it's not signed.
     *
     * @param pkgInfo The package info of the application.
     * @return List SHA256 digest of the signatures
     */
    private fun getSignatures(pkgInfo: PackageInfo): List<String>? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // A package whose signing info is absent reads as
            // unsigned: callers fail closed on null (load error,
            // refused update) instead of crashing here.
            val signingInfo = pkgInfo.signingInfo ?: return null
            if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.signatures
        }
            ?.map { Hash.sha256(it.toByteArray()) }
            ?.toList()
    }

    /**
     * On Android 13+ the ApplicationInfo generated by getPackageArchiveInfo doesn't
     * have sourceDir which breaks assets loading (used for getting icon here).
     */
    private fun ApplicationInfo.fixBasePaths(apkPath: String) {
        if (sourceDir == null) {
            sourceDir = apkPath
        }
        if (publicSourceDir == null) {
            publicSourceDir = apkPath
        }
    }

    private data class MangaExtensionInfo(
        val packageInfo: PackageInfo,
        val isShared: Boolean,
    )
}
