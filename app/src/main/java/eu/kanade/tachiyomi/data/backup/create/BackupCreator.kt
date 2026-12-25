package eu.kanade.tachiyomi.data.backup.create

import android.content.Context
import android.net.Uri
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.backup.BackupFileValidator
import eu.kanade.tachiyomi.data.backup.create.creators.AnimeBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.AnimeCategoriesBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.AnimeExtensionStoresBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.AnimeSourcesBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.CustomButtonBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.ExtensionsBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.MangaBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.MangaCategoriesBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.MangaExtensionStoresBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.MangaSourcesBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.PreferenceBackupCreator
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupAnime
import eu.kanade.tachiyomi.data.backup.models.BackupAnimeSource
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupCustomButtons
import eu.kanade.tachiyomi.data.backup.models.BackupExtension
import eu.kanade.tachiyomi.data.backup.models.BackupExtensionStore
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSource
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.stats.ActivityRepository
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import okio.buffer
import okio.gzip
import okio.sink
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.backup.service.BackupPreferences
import tachiyomi.domain.entries.anime.interactor.GetAnimeFavorites
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.repository.AnimeRepository
import tachiyomi.domain.entries.manga.interactor.GetMangaFavorites
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.repository.MangaRepository
import tachiyomi.i18n.MR
import tachiyomi.i18n.create_backup_file_error
import tachiyomi.i18n.empty_backup_error
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale

class BackupCreator(
    private val context: Context,
    private val isAutoBackup: Boolean,

    private val parser: ProtoBuf = Injekt.get(),
    private val getAnimeFavorites: GetAnimeFavorites = Injekt.get(),
    private val getMangaFavorites: GetMangaFavorites = Injekt.get(),
    private val backupPreferences: BackupPreferences = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val animeRepository: AnimeRepository = Injekt.get(),

    private val animeCategoriesBackupCreator: AnimeCategoriesBackupCreator = AnimeCategoriesBackupCreator(),
    private val mangaCategoriesBackupCreator: MangaCategoriesBackupCreator = MangaCategoriesBackupCreator(),
    private val animeBackupCreator: AnimeBackupCreator = AnimeBackupCreator(),
    private val mangaBackupCreator: MangaBackupCreator = MangaBackupCreator(),
    private val preferenceBackupCreator: PreferenceBackupCreator = PreferenceBackupCreator(),
    private val animeExtensionStoresBackupCreator: AnimeExtensionStoresBackupCreator =
        AnimeExtensionStoresBackupCreator(),
    private val mangaExtensionStoresBackupCreator: MangaExtensionStoresBackupCreator =
        MangaExtensionStoresBackupCreator(),
    private val customButtonBackupCreator: CustomButtonBackupCreator = CustomButtonBackupCreator(),
    private val animeSourcesBackupCreator: AnimeSourcesBackupCreator = AnimeSourcesBackupCreator(),
    private val mangaSourcesBackupCreator: MangaSourcesBackupCreator = MangaSourcesBackupCreator(),
    private val extensionsBackupCreator: ExtensionsBackupCreator = ExtensionsBackupCreator(context),
) {

    suspend fun backup(uri: Uri, options: BackupOptions): String {
        var file: UniFile? = null
        // Only a file we actually opened/truncated may be
        // deleted on failure. A manual backup target the
        // user picked (often their previous backup) must
        // survive a failure that happens while gathering
        // data, before anything was written to it.
        var openedForWrite = false
        try {
            file = if (isAutoBackup) {
                val dir = UniFile.fromUri(context, uri)
                // Older auto-backups are pruned only after
                // the new one is written and validated
                // (below), never before it exists.
                dir?.createFile(getFilename())
            } else {
                UniFile.fromUri(context, uri)
            }

            if (file == null || !file.isFile) {
                throw IllegalStateException(context.stringResource(MR.strings.create_backup_file_error))
            }

            val nonFavoriteAnime = if (options.readEntries) {
                animeRepository.getWatchedAnimeNotInLibrary()
            } else {
                emptyList()
            }
            val backupAnime = backupAnimes(getAnimeFavorites.await() + nonFavoriteAnime, options)
            val nonFavoriteManga = if (options.readEntries) {
                mangaRepository.getReadMangaNotInLibrary()
            } else {
                emptyList()
            }
            val backupManga = backupMangas(getMangaFavorites.await() + nonFavoriteManga, options)

            val backup = Backup(
                backupManga = backupManga,
                backupCategories = backupMangaCategories(options),
                backupSources = backupMangaSources(backupManga),
                backupPreferences = backupAppPreferences(options),
                backupSourcePreferences = backupSourcePreferences(options),
                backupMangaExtensionStores = backupMangaExtensionStores(options),

                isLegacy = false,
                backupAnime = backupAnime,
                backupAnimeCategories = backupAnimeCategories(options),
                backupAnimeSources = backupAnimeSources(backupAnime),
                backupExtensions = backupExtensions(options),
                backupAnimeExtensionStores = backupAnimeExtensionStores(options),
                backupCustomButton = backupCustomButtons(options),
                // No dedicated stats backup flag exists; stats are
                // history, so they ride the history option.
                backupVerseStats = if (options.history) {
                    runCatching {
                        ActivityRepository().exportBackupJson()
                    }.getOrDefault("")
                } else {
                    ""
                },
            )

            // Nothing selected / nothing to back up: fail
            // before truncating the target file, instead
            // of overwriting a good backup with an empty
            // shell that passes validation.
            val hasContent = backup.backupManga.isNotEmpty() ||
                backup.backupAnime.isNotEmpty() ||
                backup.backupCategories.isNotEmpty() ||
                backup.backupAnimeCategories.isNotEmpty() ||
                backup.backupPreferences.isNotEmpty() ||
                backup.backupSourcePreferences.isNotEmpty() ||
                backup.backupExtensions.isNotEmpty() ||
                backup.backupCustomButton.isNotEmpty() ||
                backup.backupMangaExtensionStores.isNotEmpty() ||
                backup.backupAnimeExtensionStores.isNotEmpty() ||
                backup.backupVerseStats.isNotEmpty()
            if (!hasContent) {
                throw IllegalStateException(context.stringResource(MR.strings.empty_backup_error))
            }

            // Stream the backup into the gzip file sink entry by entry
            // instead of materializing the whole backup as one ByteArray
            // next to the full object graph (OOM on low-RAM devices with
            // large libraries). ProtoBuf has no encodeToSink, so each
            // chunk is a Backup carrying a single list entry; protobuf
            // parsing merges concatenated chunks (repeated fields
            // append in order), decoding to exactly the same Backup as
            // one whole-message encode. Peak extra memory is one
            // entry's bytes instead of the whole decompressed backup.
            var writtenBytes = 0L
            openedForWrite = true
            file.openOutputStream()
                .also {
                    // Force overwrite old file
                    (it as? FileOutputStream)?.channel?.truncate(0)
                }
                .sink().gzip().buffer().use { sink ->
                    fun writeChunk(chunk: Backup) {
                        val bytes = parser.encodeToByteArray(Backup.serializer(), chunk)
                        writtenBytes += bytes.size
                        sink.write(bytes)
                    }

                    // isLegacy is the only singular field; write it once.
                    // Chunk Backups keep its default (true), which the
                    // encoder elides, so it is never repeated.
                    writeChunk(Backup(isLegacy = false))
                    backup.backupManga.forEach { writeChunk(Backup(backupManga = listOf(it))) }
                    backup.backupCategories.forEach { writeChunk(Backup(backupCategories = listOf(it))) }
                    backup.backupSources.forEach { writeChunk(Backup(backupSources = listOf(it))) }
                    backup.backupPreferences.forEach { writeChunk(Backup(backupPreferences = listOf(it))) }
                    backup.backupSourcePreferences.forEach {
                        writeChunk(Backup(backupSourcePreferences = listOf(it)))
                    }
                    backup.backupMangaExtensionRepo.forEach {
                        writeChunk(Backup(backupMangaExtensionRepo = listOf(it)))
                    }
                    backup.backupAnime.forEach { writeChunk(Backup(backupAnime = listOf(it))) }
                    backup.backupAnimeCategories.forEach {
                        writeChunk(Backup(backupAnimeCategories = listOf(it)))
                    }
                    backup.backupAnimeSources.forEach { writeChunk(Backup(backupAnimeSources = listOf(it))) }
                    backup.backupExtensions.forEach { writeChunk(Backup(backupExtensions = listOf(it))) }
                    backup.backupAnimeExtensionStores.forEach {
                        writeChunk(Backup(backupAnimeExtensionStores = listOf(it)))
                    }
                    backup.backupCustomButton.forEach { writeChunk(Backup(backupCustomButton = listOf(it))) }
                    backup.backupMangaExtensionStores.forEach {
                        writeChunk(Backup(backupMangaExtensionStores = listOf(it)))
                    }
                    // Singular field: write once, like isLegacy.
                    if (backup.backupVerseStats.isNotEmpty()) {
                        writeChunk(Backup(backupVerseStats = backup.backupVerseStats))
                    }
                }
            if (writtenBytes == 0L) {
                throw IllegalStateException(context.stringResource(MR.strings.empty_backup_error))
            }
            val fileUri = file.uri

            // Make sure it's a valid backup file
            BackupFileValidator(context).validate(fileUri)

            if (isAutoBackup) {
                // New backup is valid: now prune older ones
                // down to the retention limit.
                UniFile.fromUri(context, uri)
                    ?.listFiles { _, filename -> FILENAME_REGEX.matches(filename) }
                    .orEmpty()
                    .sortedByDescending { it.name }
                    .drop(MAX_AUTO_BACKUPS)
                    .forEach { it.delete() }
            }

            if (isAutoBackup) {
                backupPreferences.lastAutoBackupTimestamp().set(Instant.now().toEpochMilli())
            } else {
                backupPreferences.lastManualBackupTimestamp().set(Instant.now().toEpochMilli())
            }

            return fileUri.toString()
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            if (openedForWrite || isAutoBackup) {
                file?.delete()
            }
            throw e
        }
    }

    private suspend fun backupAnimeCategories(options: BackupOptions): List<BackupCategory> {
        if (!options.categories) return emptyList()

        return animeCategoriesBackupCreator()
    }

    private suspend fun backupMangaCategories(options: BackupOptions): List<BackupCategory> {
        if (!options.categories) return emptyList()

        return mangaCategoriesBackupCreator()
    }

    private suspend fun backupMangas(mangas: List<Manga>, options: BackupOptions): List<BackupManga> {
        if (!options.libraryEntries) return emptyList()

        return mangaBackupCreator(mangas, options)
    }

    private suspend fun backupAnimes(animes: List<Anime>, options: BackupOptions): List<BackupAnime> {
        if (!options.libraryEntries) return emptyList()

        return animeBackupCreator(animes, options)
    }

    private fun backupAnimeSources(animes: List<BackupAnime>): List<BackupAnimeSource> {
        return animeSourcesBackupCreator(animes)
    }
    private fun backupMangaSources(mangas: List<BackupManga>): List<BackupSource> {
        return mangaSourcesBackupCreator(mangas)
    }

    private fun backupAppPreferences(options: BackupOptions): List<BackupPreference> {
        if (!options.appSettings) return emptyList()

        return preferenceBackupCreator.createApp(includePrivatePreferences = options.privateSettings)
    }

    private suspend fun backupAnimeExtensionStores(options: BackupOptions): List<BackupExtensionStore> {
        if (!options.extensionStores) return emptyList()

        return animeExtensionStoresBackupCreator()
    }

    private suspend fun backupMangaExtensionStores(options: BackupOptions): List<BackupExtensionStore> {
        if (!options.extensionStores) return emptyList()

        return mangaExtensionStoresBackupCreator()
    }

    private suspend fun backupCustomButtons(options: BackupOptions): List<BackupCustomButtons> {
        if (!options.customButton) return emptyList()

        return customButtonBackupCreator()
    }

    private fun backupSourcePreferences(options: BackupOptions): List<BackupSourcePreferences> {
        if (!options.sourceSettings) return emptyList()

        return preferenceBackupCreator.createSource(includePrivatePreferences = options.privateSettings)
    }

    private fun backupExtensions(options: BackupOptions): List<BackupExtension> {
        if (!options.extensions) return emptyList()

        return extensionsBackupCreator()
    }

    companion object {
        private const val MAX_AUTO_BACKUPS: Int = 4
        private val FILENAME_REGEX = """${BuildConfig.APPLICATION_ID}_\d{4}-\d{2}-\d{2}_\d{2}-\d{2}.tachibk""".toRegex()

        fun getFilename(): String {
            val date = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.ENGLISH).format(Date())
            return "${BuildConfig.APPLICATION_ID}_$date.tachibk"
        }
    }
}
