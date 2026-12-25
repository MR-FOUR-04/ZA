package eu.kanade.tachiyomi.data.backup.restore

import android.content.Context
import android.net.Uri
import eu.kanade.tachiyomi.data.backup.BackupDecoder
import eu.kanade.tachiyomi.data.backup.BackupNotifier
import eu.kanade.tachiyomi.data.backup.importer.LibraryImportLogic
import eu.kanade.tachiyomi.data.backup.importer.SeasonEntryRef
import eu.kanade.tachiyomi.data.backup.models.BackupAnime
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupCustomButtons
import eu.kanade.tachiyomi.data.backup.models.BackupExtension
import eu.kanade.tachiyomi.data.backup.models.BackupExtensionRepos
import eu.kanade.tachiyomi.data.backup.models.BackupExtensionStore
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.backup.restore.restorers.AnimeCategoriesRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.AnimeExtensionStoreRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.AnimeRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.CustomButtonRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.ExtensionsRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.MangaCategoriesRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.MangaExtensionStoreRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.MangaRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import eu.kanade.tachiyomi.data.stats.ActivityRepository
import eu.kanade.tachiyomi.util.system.createFileInCacheDir
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.custom_button_settings
import tachiyomi.i18n.app_settings
import tachiyomi.i18n.categories
import tachiyomi.i18n.extensionStores
import tachiyomi.i18n.source_settings
import java.io.File
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.IdentityHashMap
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

class BackupRestorer(
    private val context: Context,
    private val notifier: BackupNotifier,
    private val isSync: Boolean,

    private val animeCategoriesRestorer: AnimeCategoriesRestorer = AnimeCategoriesRestorer(),
    private val mangaCategoriesRestorer: MangaCategoriesRestorer = MangaCategoriesRestorer(),
    private val preferenceRestorer: PreferenceRestorer = PreferenceRestorer(context),
    private val animeExtensionStoreRestorer: AnimeExtensionStoreRestorer = AnimeExtensionStoreRestorer(),
    private val mangaExtensionStoreRestorer: MangaExtensionStoreRestorer = MangaExtensionStoreRestorer(),
    private val customButtonRestorer: CustomButtonRestorer = CustomButtonRestorer(),
    private val animeRestorer: AnimeRestorer = AnimeRestorer(),
    private val mangaRestorer: MangaRestorer = MangaRestorer(),
    private val extensionsRestorer: ExtensionsRestorer = ExtensionsRestorer(context),
) {

    private var restoreAmount = 0

    // Incremented from parallel restore launches.
    private val restoreProgress = AtomicInteger(0)

    /** The clamped content-tier write failed; tier unchanged. */
    @Volatile
    private var tierWriteFailed = false

    // Appended from parallel restore launches: anime, manga and
    // extension-store entries fail concurrently (e.g. full
    // storage), and a corrupted list would abort the whole restore.
    private val errors = Collections.synchronizedList(mutableListOf<Pair<Date, String>>())

    /**
     * Mapping of source ID to source name from backup data
     */
    private var animeSourceMapping: Map<Long, String> = emptyMap()
    private var mangaSourceMapping: Map<Long, String> = emptyMap()

    /**
     * Restores the backup. Returns true when the clamped
     * content-tier write failed (the tier stayed as it
     * was): the restore succeeded otherwise, and the
     * caller surfaces the partial note instead of a
     * clean Done.
     */
    suspend fun restore(uri: Uri, options: RestoreOptions): Boolean {
        val startTime = System.currentTimeMillis()

        restoreFromFile(uri, options)

        val time = System.currentTimeMillis() - startTime

        val logFile = writeErrorLog()

        notifier.showRestoreComplete(
            time,
            errors.size,
            logFile.parent,
            logFile.name,
            isSync,
        )
        return tierWriteFailed
    }

    private suspend fun restoreFromFile(uri: Uri, options: RestoreOptions) {
        // Same decompressed bound as validation: the file
        // can change between validate and restore (or
        // arrive via sync), and a gzip bomb must fail as
        // an invalid backup, not OOM the restore worker.
        val backup = BackupDecoder(context).decode(uri, MAX_BACKUP_BYTES)

        // Store source mapping for error messages
        val backupAnimeMaps = backup.backupAnimeSources
        animeSourceMapping = backupAnimeMaps.associate { it.sourceId to it.name }
        val backupMangaMaps = backup.backupSources
        mangaSourceMapping = backupMangaMaps.associate { it.sourceId to it.name }

        if (options.libraryEntries) {
            restoreAmount += backup.backupManga.size + backup.backupAnime.size
        }
        if (options.categories) {
            restoreAmount += 1 // one progress tick for both category sets
        }
        if (options.appSettings) {
            restoreAmount += 1
        }
        if (options.extensionStores) {
            restoreAmount += backup.backupAnimeExtensionStores.size +
                backup.backupMangaExtensionRepo.size +
                backup.backupMangaExtensionStores.size
        }
        if (options.customButtons) {
            restoreAmount += 1
        }
        if (options.sourceSettings) {
            restoreAmount += 1
        }
        if (options.extensions) {
            restoreAmount += 1
        }

        coroutineScope {
            if (options.categories) {
                restoreCategories(
                    backupAnimeCategories = backup.backupAnimeCategories,
                    backupMangaCategories = backup.backupCategories,
                )
            }
            if (options.appSettings) {
                restoreAppPreferences(backup.backupPreferences, backup.backupCategories.takeIf { options.categories })
            }
            if (options.sourceSettings) {
                restoreSourcePreferences(backup.backupSourcePreferences)
            }
            if (options.libraryEntries) {
                restoreAnime(backup.backupAnime, if (options.categories) backup.backupAnimeCategories else emptyList())
                restoreManga(backup.backupManga, if (options.categories) backup.backupCategories else emptyList())
            }
            if (options.extensionStores) {
                restoreExtensionStores(
                    backup.backupAnimeExtensionStores,
                    backup.backupMangaExtensionStores,
                    backup.backupMangaExtensionRepo,
                )
            }
            if (options.customButtons) {
                restoreCustomButtons(backup.backupCustomButton)
            }
            if (options.extensions) {
                restoreExtensions(backup.backupExtensions)
            }
            // No dedicated stats restore flag; stats restore only with
            // the library they describe.
            if (options.libraryEntries && backup.backupVerseStats.isNotEmpty()) {
                restoreSection("Verse stats") {
                    ActivityRepository().importBackupJson(backup.backupVerseStats)
                }
            }

            // TODO: optionally trigger online library + tracker update
        }
    }

    /**
     * Runs one restore section in isolation: a failure
     * (corrupt prefs, full storage, bad store entry) is
     * recorded in the error log and the remaining
     * sections still restore, instead of cancelling the
     * whole coroutineScope mid-restore and leaving a
     * silently half-restored library. Cancellation
     * still propagates.
     */
    private suspend fun restoreSection(name: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errors.add(Date() to "$name: ${e.message}")
        }
    }

    private fun CoroutineScope.restoreCategories(
        backupAnimeCategories: List<BackupCategory>,
        backupMangaCategories: List<BackupCategory>,
    ) = launch {
        ensureActive()
        restoreSection("Categories") {
            animeCategoriesRestorer(backupAnimeCategories)
            mangaCategoriesRestorer(backupMangaCategories)
        }

        val progress = restoreProgress.incrementAndGet()
        notifier.showRestoreProgress(
            context.stringResource(MR.strings.categories),
            progress,
            restoreAmount,
            isSync,
        )
    }

    private fun CoroutineScope.restoreAnime(
        backupAnimes: List<BackupAnime>,
        backupAnimeCategories: List<BackupCategory>,
    ) = launch {
        val backupAnimeIds = backupAnimes.mapNotNull { it.id }.toSet()
        // Same season classification as the importer: a season
        // attaches only to a root parent. Self-parent, nested and
        // cyclic seasons cannot attach anywhere; report them in
        // the error log instead of vanishing them silently.
        // Orphans (parent missing from the file) keep the
        // long-standing standalone restore below.
        val classification = LibraryImportLogic.classifySeasons(
            backupAnimes.mapIndexed { index, anime ->
                SeasonEntryRef(index, anime.id, anime.parentId)
            },
        )
        val invalidSeasonIndexes = classification.invalidSeasonIndexes.toSet()
        val indexByEntry = IdentityHashMap<BackupAnime, Int>()
        backupAnimes.forEachIndexed { index, anime -> indexByEntry[anime] = index }
        animeRestorer.sortByNew(backupAnimes)
            .forEach {
                ensureActive()

                val parentId = it.parentId
                if (parentId != null && parentId in backupAnimeIds) {
                    if (indexByEntry[it] in invalidSeasonIndexes) {
                        // Self-parent / nested / cyclic season: no
                        // root parent exists to attach it to.
                        errors.add(
                            Date() to "${it.title}: season without a root " +
                                "parent work in the backup; skipped",
                        )
                    }
                    // Valid season: restored (with episodes/
                    // categories/tracking) under its parent below.
                    // Restoring it again standalone would re-apply
                    // the backup's foreign parent id over the
                    // corrected one.
                    val progress = restoreProgress.incrementAndGet()
                    notifier.showRestoreProgress(it.title, progress, restoreAmount, isSync)
                    return@forEach
                }
                if (parentId != null) {
                    // Orphan season: parent missing from the file.
                    // Restore it as a standalone work rather than
                    // pointing it at a foreign database id.
                    it.parentId = null
                }
                // A null id must match no seasons: parentId == null
                // entries are roots, not this entry's seasons.
                val seasons = if (it.id == null) {
                    emptyList()
                } else {
                    classification.validSeasonsByParentIndex[indexByEntry[it]]
                        .orEmpty()
                        .map { seasonIndex -> backupAnimes[seasonIndex] }
                }
                try {
                    animeRestorer.restore(it, backupAnimeCategories, seasons)
                } catch (e: Exception) {
                    val sourceName = animeSourceMapping[it.source] ?: it.source.toString()
                    errors.add(Date() to "${it.title} [$sourceName]: ${e.message}")
                }

                val progress = restoreProgress.incrementAndGet()
                notifier.showRestoreProgress(it.title, progress, restoreAmount, isSync)
            }
    }

    private fun CoroutineScope.restoreManga(
        backupMangas: List<BackupManga>,
        backupMangaCategories: List<BackupCategory>,
    ) = launch {
        mangaRestorer.sortByNew(backupMangas)
            .forEach {
                ensureActive()

                try {
                    mangaRestorer.restore(it, backupMangaCategories)
                } catch (e: Exception) {
                    val sourceName = mangaSourceMapping[it.source] ?: it.source.toString()
                    errors.add(Date() to "${it.title} [$sourceName]: ${e.message}")
                }

                val progress = restoreProgress.incrementAndGet()
                notifier.showRestoreProgress(it.title, progress, restoreAmount, isSync)
            }
    }

    private fun CoroutineScope.restoreAppPreferences(
        preferences: List<BackupPreference>,
        categories: List<BackupCategory>?,
    ) = launch {
        ensureActive()
        restoreSection("App settings") {
            if (preferenceRestorer.restoreApp(preferences, categories)) {
                tierWriteFailed = true
            }
        }

        val progress = restoreProgress.incrementAndGet()
        notifier.showRestoreProgress(
            context.stringResource(MR.strings.app_settings),
            progress,
            restoreAmount,
            isSync,
        )
    }

    private fun CoroutineScope.restoreSourcePreferences(preferences: List<BackupSourcePreferences>) = launch {
        ensureActive()
        restoreSection("Source settings") {
            preferenceRestorer.restoreSource(preferences)
        }

        val progress = restoreProgress.incrementAndGet()
        notifier.showRestoreProgress(
            context.stringResource(MR.strings.source_settings),
            progress,
            restoreAmount,
            isSync,
        )
    }

    private fun CoroutineScope.restoreExtensionStores(
        backupAnimeExtensionStores: List<BackupExtensionStore>,
        backupMangaExtensionStores: List<BackupExtensionStore>,
        backupMangaExtensionRepo: List<BackupExtensionRepos>,
    ) = launch {
        backupAnimeExtensionStores
            .forEach {
                ensureActive()

                try {
                    animeExtensionStoreRestorer(it)
                } catch (e: Exception) {
                    errors.add(Date() to "Error Adding Anime Repo: ${it.name} : ${e.message}")
                }

                val progress = restoreProgress.incrementAndGet()
                notifier.showRestoreProgress(
                    context.stringResource(MR.strings.extensionStores),
                    progress,
                    restoreAmount,
                    isSync,
                )
            }

        backupMangaExtensionStores
            .forEach {
                ensureActive()

                try {
                    mangaExtensionStoreRestorer(it)
                } catch (e: Exception) {
                    errors.add(Date() to "Error Adding Manga Repo: ${it.name} : ${e.message}")
                }

                val progress = restoreProgress.incrementAndGet()
                notifier.showRestoreProgress(
                    context.stringResource(MR.strings.extensionStores),
                    progress,
                    restoreAmount,
                    isSync,
                )
            }

        // Pre-upgrade backups: legacy repos convert to legacy stores.
        backupMangaExtensionRepo
            .forEach {
                ensureActive()

                try {
                    mangaExtensionStoreRestorer.restoreLegacyRepo(it)
                } catch (e: Exception) {
                    errors.add(Date() to "Error Adding Manga Repo: ${it.name} : ${e.message}")
                }

                val progress = restoreProgress.incrementAndGet()
                notifier.showRestoreProgress(
                    context.stringResource(MR.strings.extensionStores),
                    progress,
                    restoreAmount,
                    isSync,
                )
            }
    }

    private fun CoroutineScope.restoreCustomButtons(customButtons: List<BackupCustomButtons>) = launch {
        ensureActive()
        restoreSection("Custom buttons") {
            customButtonRestorer(customButtons)
        }

        val progress = restoreProgress.incrementAndGet()
        notifier.showRestoreProgress(
            context.stringResource(AYMR.strings.custom_button_settings),
            progress,
            restoreAmount,
            isSync,
        )
    }

    private fun CoroutineScope.restoreExtensions(extensions: List<BackupExtension>) = launch {
        ensureActive()
        restoreSection("Extensions") {
            extensionsRestorer.restoreExtensions(extensions)
        }

        val progress = restoreProgress.incrementAndGet()
        notifier.showRestoreProgress(
            context.stringResource(MR.strings.source_settings),
            progress,
            restoreAmount,
            isSync,
        )
    }

    private fun writeErrorLog(): File {
        try {
            if (errors.isNotEmpty()) {
                val file = context.createFileInCacheDir("aniyomi_restore_error.txt")
                val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())

                file.bufferedWriter().use { out ->
                    errors.forEach { (date, message) ->
                        out.write("[${sdf.format(date)}] $message\n")
                    }
                }
                return file
            }
        } catch (e: Exception) {
            // Empty
        }
        return File("")
    }

    private companion object {
        const val MAX_BACKUP_BYTES = 128L * 1024 * 1024
    }
}
