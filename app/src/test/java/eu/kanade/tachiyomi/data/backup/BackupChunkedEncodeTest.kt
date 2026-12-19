package eu.kanade.tachiyomi.data.backup

import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupAnime
import eu.kanade.tachiyomi.data.backup.models.BackupAnimeSource
import eu.kanade.tachiyomi.data.backup.models.BackupAnimeTracking
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupCustomButtons
import eu.kanade.tachiyomi.data.backup.models.BackupEpisode
import eu.kanade.tachiyomi.data.backup.models.BackupExtension
import eu.kanade.tachiyomi.data.backup.models.BackupExtensionRepos
import eu.kanade.tachiyomi.data.backup.models.BackupExtensionStore
import eu.kanade.tachiyomi.data.backup.models.BackupHistory
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSource
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.backup.models.BackupTracking
import eu.kanade.tachiyomi.data.backup.models.BooleanPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.IntPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import io.kotest.matchers.shouldBe
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream

/**
 * BackupCreator streams a backup as concatenated per-entry
 * [Backup] chunks instead of one whole-message encode, relying
 * on protobuf merging concatenated chunks (repeated fields
 * append in order; the singular isLegacy is written once in a
 * leading chunk and elided from the rest). This test pins that
 * equivalence: chunked bytes and whole-message bytes must
 * decode to the same backup.
 *
 * Uses the plain [ProtoBuf] object, which is exactly what
 * AppModule provides to BackupCreator and BackupDecoder.
 */
class BackupChunkedEncodeTest {

    @Test
    fun `chunked encode decodes to the same backup as whole encode`() {
        val original = sampleBackup()

        val wholeBytes = ProtoBuf.encodeToByteArray(Backup.serializer(), original)
        val chunkedBytes = encodeChunked(original)

        val decodedWhole = ProtoBuf.decodeFromByteArray(Backup.serializer(), wholeBytes)
        val decodedChunked = ProtoBuf.decodeFromByteArray(Backup.serializer(), chunkedBytes)

        assertSameBackup(decodedWhole, original)
        assertSameBackup(decodedChunked, original)
        assertSameBackup(decodedChunked, decodedWhole)
    }

    @Test
    fun `chunked encode of an empty backup keeps isLegacy false`() {
        val original = Backup(isLegacy = false)

        val decodedChunked = ProtoBuf.decodeFromByteArray(
            Backup.serializer(),
            encodeChunked(original),
        )
        val decodedWhole = ProtoBuf.decodeFromByteArray(
            Backup.serializer(),
            ProtoBuf.encodeToByteArray(Backup.serializer(), original),
        )

        decodedChunked.isLegacy shouldBe false
        assertSameBackup(decodedChunked, decodedWhole)
        assertSameBackup(decodedChunked, original)
    }

    /**
     * Mirrors BackupCreator.backup's chunking exactly: a leading
     * isLegacy chunk, then one single-entry chunk per list entry,
     * in the same field order.
     */
    private fun encodeChunked(backup: Backup): ByteArray {
        val out = ByteArrayOutputStream()
        fun writeChunk(chunk: Backup) {
            out.write(ProtoBuf.encodeToByteArray(Backup.serializer(), chunk))
        }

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
        return out.toByteArray()
    }

    /**
     * Field-by-field equality over every [Backup] field. The
     * data-class entries compare directly; the plain-class
     * entries (anime, categories, stores, repos, custom
     * buttons) have no equals, so they compare through
     * projections of all their serialized fields.
     */
    private fun assertSameBackup(actual: Backup, expected: Backup) {
        actual.isLegacy shouldBe expected.isLegacy
        actual.backupManga shouldBe expected.backupManga
        actual.backupCategories.map(::categoryKey) shouldBe
            expected.backupCategories.map(::categoryKey)
        actual.backupSources shouldBe expected.backupSources
        actual.backupPreferences shouldBe expected.backupPreferences
        actual.backupSourcePreferences shouldBe expected.backupSourcePreferences
        actual.backupMangaExtensionRepo.map(::repoKey) shouldBe
            expected.backupMangaExtensionRepo.map(::repoKey)
        actual.backupAnime.map(::animeKey) shouldBe expected.backupAnime.map(::animeKey)
        actual.backupAnimeCategories.map(::categoryKey) shouldBe
            expected.backupAnimeCategories.map(::categoryKey)
        actual.backupAnimeSources shouldBe expected.backupAnimeSources
        actual.backupExtensions shouldBe expected.backupExtensions
        actual.backupAnimeExtensionStores.map(::storeKey) shouldBe
            expected.backupAnimeExtensionStores.map(::storeKey)
        actual.backupCustomButton.map(::customButtonKey) shouldBe
            expected.backupCustomButton.map(::customButtonKey)
        actual.backupMangaExtensionStores.map(::storeKey) shouldBe
            expected.backupMangaExtensionStores.map(::storeKey)
    }

    private fun categoryKey(category: BackupCategory): List<Any?> = listOf(
        category.name,
        category.order,
        category.id,
        category.flags,
    )

    private fun repoKey(repo: BackupExtensionRepos): List<Any?> = listOf(
        repo.baseUrl,
        repo.name,
        repo.shortName,
        repo.website,
        repo.signingKeyFingerprint,
    )

    private fun storeKey(store: BackupExtensionStore): List<Any?> = listOf(
        store.indexUrl,
        store.name,
        store.badgeLabel,
        store.signingKey,
        store.contactWebsite,
        store.contactDiscord,
        store.isLegacy,
        store.extensionListUrl,
    )

    private fun customButtonKey(button: BackupCustomButtons): List<Any?> = listOf(
        button.name,
        button.isFavorite,
        button.sortIndex,
        button.content,
        button.longPressContent,
        button.onStartup,
    )

    private fun animeKey(anime: BackupAnime): List<Any?> = listOf(
        anime.source,
        anime.url,
        anime.title,
        anime.artist,
        anime.author,
        anime.description,
        anime.genre,
        anime.status,
        anime.thumbnailUrl,
        anime.dateAdded,
        anime.episodes.map(::episodeKey),
        anime.categories,
        anime.tracking,
        anime.favorite,
        anime.episodeFlags,
        anime.viewer_flags,
        anime.history,
        anime.updateStrategy,
        anime.lastModifiedAt,
        anime.favoriteModifiedAt,
        anime.version,
        anime.memo.toList(),
        anime.backgroundUrl,
        anime.parentId,
        anime.id,
        anime.seasonFlags,
        anime.seasonNumber,
        anime.seasonSourceOrder,
        anime.fetchType,
    )

    private fun episodeKey(episode: BackupEpisode): List<Any?> = listOf(
        episode.url,
        episode.name,
        episode.scanlator,
        episode.seen,
        episode.bookmark,
        episode.lastSecondSeen,
        episode.totalSeconds,
        episode.dateFetch,
        episode.dateUpload,
        episode.episodeNumber,
        episode.sourceOrder,
        episode.lastModifiedAt,
        episode.version,
        episode.memo.toList(),
        episode.fillermark,
        episode.summary,
        episode.previewUrl,
    )

    private fun sampleBackup(): Backup = Backup(
        backupManga = listOf(
            BackupManga(
                source = 101L,
                url = "/manga/one",
                title = "Manga One",
                artist = "Artist A",
                author = "Author A",
                description = "First manga",
                genre = listOf("Action", "Romance"),
                status = 1,
                thumbnailUrl = "https://example.invalid/one.jpg",
                dateAdded = 1_700_000_000_000L,
                chapters = listOf(
                    BackupChapter(
                        url = "/manga/one/1",
                        name = "Chapter 1",
                        scanlator = "Group A",
                        read = true,
                        bookmark = true,
                        lastPageRead = 12L,
                        dateFetch = 1_700_000_100_000L,
                        dateUpload = 1_700_000_050_000L,
                        chapterNumber = 1f,
                        sourceOrder = 0L,
                        lastModifiedAt = 1_700_000_200_000L,
                        version = 3L,
                        memo = "{\"k\":1}",
                    ),
                    BackupChapter(
                        url = "/manga/one/2",
                        name = "Chapter 2",
                        chapterNumber = 2f,
                        sourceOrder = 1L,
                    ),
                ),
                categories = listOf(1L, 2L),
                tracking = listOf(
                    BackupTracking(
                        syncId = 1,
                        libraryId = 42L,
                        trackingUrl = "https://example.invalid/track/42",
                        title = "Manga One",
                        lastChapterRead = 2f,
                        totalChapters = 10,
                        score = 8.5f,
                        status = 1,
                        mediaId = 4242L,
                    ),
                ),
                favorite = true,
                chapterFlags = 7,
                viewer_flags = 5,
                history = listOf(
                    BackupHistory(url = "/manga/one/1", lastRead = 1_700_000_300_000L, readDuration = 600L),
                ),
                lastModifiedAt = 1_700_000_400_000L,
                favoriteModifiedAt = 1_700_000_500_000L,
                excludedScanlators = listOf("Group B"),
                version = 2L,
            ),
            BackupManga(
                source = 202L,
                url = "/manga/two",
                title = "Manga Two",
            ),
        ),
        backupCategories = listOf(
            BackupCategory(name = "Reading", order = 0L, id = 1L, flags = 3L),
            BackupCategory(name = "Done", order = 1L, id = 2L),
        ),
        backupSources = listOf(
            BackupSource(name = "Source A", sourceId = 101L),
            BackupSource(name = "Source B", sourceId = 202L),
        ),
        backupPreferences = listOf(
            BackupPreference(key = "pref_bool", value = BooleanPreferenceValue(true)),
            BackupPreference(key = "pref_int", value = IntPreferenceValue(7)),
            BackupPreference(key = "pref_string", value = StringPreferenceValue("value")),
            BackupPreference(key = "pref_set", value = StringSetPreferenceValue(setOf("a", "b"))),
        ),
        backupSourcePreferences = listOf(
            BackupSourcePreferences(
                sourceKey = "101",
                prefs = listOf(BackupPreference(key = "src_pref", value = StringPreferenceValue("x"))),
            ),
        ),
        backupMangaExtensionRepo = listOf(
            BackupExtensionRepos(
                baseUrl = "https://example.invalid/repo",
                name = "Repo",
                shortName = "R",
                website = "https://example.invalid",
                signingKeyFingerprint = "abc123",
            ),
        ),
        isLegacy = false,
        backupAnime = listOf(
            BackupAnime(
                source = 303L,
                url = "/anime/one",
                title = "Anime One",
                artist = "Studio A",
                author = "Author B",
                description = "First anime",
                genre = listOf("Drama"),
                status = 2,
                thumbnailUrl = "https://example.invalid/anime.jpg",
                dateAdded = 1_700_100_000_000L,
                episodes = listOf(
                    BackupEpisode(
                        url = "/anime/one/1",
                        name = "Episode 1",
                        scanlator = "Group C",
                        seen = true,
                        bookmark = true,
                        lastSecondSeen = 300L,
                        totalSeconds = 1440L,
                        dateFetch = 1_700_100_100_000L,
                        dateUpload = 1_700_100_050_000L,
                        episodeNumber = 1f,
                        sourceOrder = 0L,
                        lastModifiedAt = 1_700_100_200_000L,
                        version = 1L,
                        fillermark = true,
                        summary = "Pilot",
                        previewUrl = "https://example.invalid/preview.jpg",
                    ),
                ),
                categories = listOf(1L),
                tracking = listOf(
                    BackupAnimeTracking(
                        syncId = 2,
                        libraryId = 77L,
                        trackingUrl = "https://example.invalid/track/77",
                        title = "Anime One",
                        lastEpisodeSeen = 1f,
                        totalEpisodes = 12,
                        mediaId = 7777L,
                    ),
                ),
                favorite = true,
                episodeFlags = 4,
                viewer_flags = 9,
                lastModifiedAt = 1_700_100_400_000L,
                favoriteModifiedAt = 1_700_100_500_000L,
                version = 5L,
                backgroundUrl = "https://example.invalid/bg.jpg",
                parentId = 10L,
                id = 11L,
                seasonFlags = 6L,
                seasonNumber = 1.5,
                seasonSourceOrder = 2L,
            ),
            BackupAnime(
                source = 404L,
                url = "/anime/two",
                title = "Anime Two",
            ),
        ),
        backupAnimeCategories = listOf(
            BackupCategory(name = "Watching", order = 0L, id = 1L, flags = 1L),
        ),
        backupAnimeSources = listOf(
            BackupAnimeSource(name = "Anime Source A", sourceId = 303L),
            BackupAnimeSource(name = "Anime Source B", sourceId = 404L),
        ),
        backupExtensions = listOf(
            BackupExtension(pkgName = "com.example.ext", apk = byteArrayOf(1, 2, 3, 4)),
        ),
        backupAnimeExtensionStores = listOf(
            BackupExtensionStore(
                indexUrl = "https://example.invalid/anime-index",
                name = "Anime Store",
                badgeLabel = "AS",
                signingKey = "key-a",
                contactWebsite = "https://example.invalid",
                contactDiscord = "discord-a",
                isLegacy = false,
                extensionListUrl = "https://example.invalid/anime-list",
            ),
        ),
        backupCustomButton = listOf(
            BackupCustomButtons(
                name = "Skip",
                isFavorite = true,
                sortIndex = 1L,
                content = "seek 85",
                longPressContent = "seek 5",
                onStartup = "print('hi')",
            ),
        ),
        backupMangaExtensionStores = listOf(
            BackupExtensionStore(
                indexUrl = "https://example.invalid/manga-index",
                name = "Manga Store",
                badgeLabel = null,
                signingKey = "key-m",
                contactWebsite = "https://example.invalid/manga",
                contactDiscord = null,
                isLegacy = true,
                extensionListUrl = null,
            ),
        ),
    )
}
