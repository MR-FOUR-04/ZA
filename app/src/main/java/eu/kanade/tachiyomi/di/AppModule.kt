package eu.kanade.tachiyomi.di

import android.app.Application
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import aniyomi.core.common.torrent.TorrentServerApi
import aniyomi.core.common.torrent.TorrentServerUtils
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import data.Chapters
import data.History
import data.Mangas
import dataanime.Animehistory
import dataanime.Animes
import dataanime.Episodes
import eu.kanade.domain.track.anime.store.DelayedAnimeTrackingStore
import eu.kanade.domain.track.manga.store.DelayedMangaTrackingStore
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.ai.VerseAiSourceIndex
import eu.kanade.tachiyomi.data.ai.VerseAiStore
import eu.kanade.tachiyomi.data.backend.NoOpVersePushTokenProvider
import eu.kanade.tachiyomi.data.backend.VerseAuthManager
import eu.kanade.tachiyomi.data.backend.VerseBackendApi
import eu.kanade.tachiyomi.data.backend.VerseBackendConfig
import eu.kanade.tachiyomi.data.backend.VerseLocalSocialStore
import eu.kanade.tachiyomi.data.backend.VersePanelApi
import eu.kanade.tachiyomi.data.backend.VersePartyApi
import eu.kanade.tachiyomi.data.backend.VersePushRegistrar
import eu.kanade.tachiyomi.data.backend.VersePushTokenProvider
import eu.kanade.tachiyomi.data.backend.VerseSocialRepository
import eu.kanade.tachiyomi.data.backend.VerseSyncManager
import eu.kanade.tachiyomi.data.backend.VerseSystemApi
import eu.kanade.tachiyomi.data.backend.VerseTokenStore
import eu.kanade.tachiyomi.data.backend.VerseUpdateChecker
import eu.kanade.tachiyomi.data.cache.AnimeBackgroundCache
import eu.kanade.tachiyomi.data.cache.AnimeCoverCache
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.cache.MangaCoverCache
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadCache
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadProvider
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadCache
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadProvider
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.data.saver.ImageSaver
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.network.JavaScriptEngine
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.anime.AndroidAnimeSourceManager
import eu.kanade.tachiyomi.source.manga.AndroidMangaSourceManager
import eu.kanade.tachiyomi.ui.party.PartyManager
import eu.kanade.tachiyomi.ui.player.ExternalIntents
import eu.kanade.tachiyomi.ui.reader.enhance.EnhanceManager
import eu.kanade.tachiyomi.ui.reader.enhance.EnhanceQueueManager
import eu.kanade.tachiyomi.ui.reader.translate.ReaderTranslateManager
import eu.kanade.tachiyomi.ui.reader.translate.TranslateQueueManager
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import nl.adaptivity.xmlutil.XmlDeclMode.Charset
import nl.adaptivity.xmlutil.core.XmlVersion
import nl.adaptivity.xmlutil.serialization.XML
import tachiyomi.core.common.storage.AndroidStorageFolderProvider
import tachiyomi.data.AnimeUpdateStrategyColumnAdapter
import tachiyomi.data.Database
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.FetchTypeColumnAdapter
import tachiyomi.data.MangaUpdateStrategyColumnAdapter
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.data.handlers.anime.AndroidAnimeDatabaseHandler
import tachiyomi.data.handlers.anime.AnimeDatabaseHandler
import tachiyomi.data.handlers.manga.AndroidMangaDatabaseHandler
import tachiyomi.data.handlers.manga.MangaDatabaseHandler
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.mi.data.AnimeDatabase
import tachiyomi.source.local.entries.anime.LocalAnimeFetchTypeManager
import tachiyomi.source.local.image.anime.LocalAnimeBackgroundManager
import tachiyomi.source.local.image.anime.LocalAnimeCoverManager
import tachiyomi.source.local.image.anime.LocalEpisodeThumbnailManager
import tachiyomi.source.local.image.manga.LocalMangaCoverManager
import tachiyomi.source.local.io.anime.LocalAnimeSourceFileSystem
import tachiyomi.source.local.io.manga.LocalMangaSourceFileSystem
import uy.kohesive.injekt.api.InjektModule
import uy.kohesive.injekt.api.InjektRegistrar
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.api.addSingletonFactory
import uy.kohesive.injekt.api.get

class AppModule(
    val app: Application,
) : InjektModule {
    override fun InjektRegistrar.registerInjectables() {
        addSingleton(app)

        val sqlDriverManga =
            AndroidSqliteDriver(
                schema = Database.Schema,
                context = app,
                name = "tachiyomi.db",
                factory =
                    if (BuildConfig.DEBUG && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        // Support database inspector in Android Studio
                        FrameworkSQLiteOpenHelperFactory()
                    } else {
                        RequerySQLiteOpenHelperFactory()
                    },
                callback =
                    object : AndroidSqliteDriver.Callback(Database.Schema) {
                        override fun onOpen(db: SupportSQLiteDatabase) {
                            super.onOpen(db)
                            setPragma(db, "foreign_keys = ON")
                            setPragma(db, "journal_mode = WAL")
                            setPragma(db, "synchronous = NORMAL")
                        }

                        private fun setPragma(
                            db: SupportSQLiteDatabase,
                            pragma: String,
                        ) {
                            val cursor = db.query("PRAGMA $pragma")
                            cursor.moveToFirst()
                            cursor.close()
                        }
                    },
            )

        val sqlDriverAnime =
            AndroidSqliteDriver(
                schema = AnimeDatabase.Schema,
                context = app,
                name = "tachiyomi.animedb",
                factory =
                    if (BuildConfig.DEBUG && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        // Support database inspector in Android Studio
                        FrameworkSQLiteOpenHelperFactory()
                    } else {
                        RequerySQLiteOpenHelperFactory()
                    },
                callback =
                    object : AndroidSqliteDriver.Callback(AnimeDatabase.Schema) {
                        override fun onOpen(db: SupportSQLiteDatabase) {
                            super.onOpen(db)
                            setPragma(db, "foreign_keys = ON")
                            setPragma(db, "journal_mode = WAL")
                            setPragma(db, "synchronous = NORMAL")
                        }

                        private fun setPragma(
                            db: SupportSQLiteDatabase,
                            pragma: String,
                        ) {
                            val cursor = db.query("PRAGMA $pragma")
                            cursor.moveToFirst()
                            cursor.close()
                        }
                    },
            )

        addSingletonFactory {
            Database(
                driver = sqlDriverManga,
                historyAdapter =
                    History.Adapter(
                        last_readAdapter = DateColumnAdapter,
                    ),
                mangasAdapter =
                    Mangas.Adapter(
                        genreAdapter = StringListColumnAdapter,
                        update_strategyAdapter = MangaUpdateStrategyColumnAdapter,
                        memoAdapter = MemoColumnAdapter,
                    ),
                chaptersAdapter =
                    Chapters.Adapter(
                        memoAdapter = MemoColumnAdapter,
                    ),
            )
        }

        addSingletonFactory {
            AnimeDatabase(
                driver = sqlDriverAnime,
                animehistoryAdapter =
                    Animehistory.Adapter(
                        last_seenAdapter = DateColumnAdapter,
                    ),
                animesAdapter =
                    Animes.Adapter(
                        genreAdapter = StringListColumnAdapter,
                        update_strategyAdapter = AnimeUpdateStrategyColumnAdapter,
                        fetch_typeAdapter = FetchTypeColumnAdapter,
                        memoAdapter = MemoColumnAdapter,
                    ),
                episodesAdapter =
                    Episodes.Adapter(
                        memoAdapter = MemoColumnAdapter,
                    ),
            )
        }

        addSingletonFactory<MangaDatabaseHandler> {
            AndroidMangaDatabaseHandler(
                get(),
                sqlDriverManga,
            )
        }

        addSingletonFactory<AnimeDatabaseHandler> {
            AndroidAnimeDatabaseHandler(
                get(),
                sqlDriverAnime,
            )
        }

        addSingletonFactory {
            Json {
                ignoreUnknownKeys = true
                explicitNulls = false
            }
        }
        addSingletonFactory {
            // xmlutil 1.0: XML.v1 starts from the recommended 1.0
            // defaults, so every knob that differs from the pre-1.0
            // compat defaults is pinned back to keep ComicInfo
            // encode/decode semantics unchanged.
            XML.v1 {
                repairNamespaces = true
                policy {
                    ignoreUnknownChildren()
                    autoPolymorphic = true
                    pedantic = false
                    typeDiscriminatorName = null
                    throwOnRepeatedElement = false
                    isStrictAttributeNames = false
                    isStrictOtherAttributes = false
                    isStrictBoolean = false
                    isXmlFloat = false
                }
                xmlDeclMode = Charset
                setIndent(2)
                xmlVersion = XmlVersion.XML10
            }
        }
        addSingletonFactory<ProtoBuf> {
            ProtoBuf
        }

        addSingletonFactory { ChapterCache(app, get()) }

        addSingletonFactory { MangaCoverCache(app) }
        addSingletonFactory { AnimeCoverCache(app) }
        addSingletonFactory { AnimeBackgroundCache(app) }

        addSingletonFactory { NetworkHelper(app, get()) }
        addSingletonFactory { WorkMetadataService(app, get(), get()) }

        // Verse Launch-2 backend (offline until verseBackendUrl is set).
        addSingletonFactory { VerseBackendConfig() }
        addSingletonFactory { VerseTokenStore(app, get()) }
        addSingletonFactory { VerseLocalSocialStore(app, get()) }
        addSingletonFactory { VerseBackendApi(get(), get(), get(), get()) }
        addSingletonFactory { VersePanelApi(app, get(), get(), get(), get(), get()) }
        addSingletonFactory { VerseSystemApi(app, get(), get(), get(), get(), get()) }
        addSingletonFactory { VersePartyApi(app, get(), get(), get(), get(), get()) }
        addSingletonFactory { PartyManager(app, get(), get(), get(), get()) }
        addSingletonFactory { ReaderTranslateManager(app, get(), get()) }
        addSingletonFactory { TranslateQueueManager(app, get()) }
        addSingletonFactory { EnhanceManager(app) }
        addSingletonFactory { EnhanceQueueManager(app, get()) }
        addSingletonFactory { VerseAiStore(app, get()) }
        addSingletonFactory { VerseAiSourceIndex(get(), get(), get(), get(), get()) }
        addSingletonFactory {
            VerseAuthManager(
                context = app,
                config = get(),
                api = get(),
                tokenStore = get(),
                onSignedIn = {
                    get<VerseSyncManager>().onSignedIn()
                    get<VersePushRegistrar>().registerIfPossible()
                },
                onSignedOut = {
                    get<VerseSyncManager>().onSignedOut()
                    get<VerseLocalSocialStore>().clearAccountData()
                },
            )
        }
        addSingletonFactory {
            VerseSyncManager(
                config = get(),
                api = get(),
                authManager = get(),
                localStore = get(),
                mangaRepository = get(),
                animeRepository = get(),
                chapterRepository = get(),
                episodeRepository = get(),
                mangaHistoryRepository = get(),
                animeHistoryRepository = get(),
            )
        }
        addSingletonFactory { VerseSocialRepository(get(), get(), get(), get()) }
        addSingletonFactory { VerseUpdateChecker(app, get(), get(), get()) }
        addSingletonFactory<VersePushTokenProvider> { NoOpVersePushTokenProvider() }
        addSingletonFactory { VersePushRegistrar(get(), get(), get(), get()) }
        addSingletonFactory { JavaScriptEngine(app) }

        addSingletonFactory<MangaSourceManager> { AndroidMangaSourceManager(app, get(), get()) }
        addSingletonFactory<AnimeSourceManager> { AndroidAnimeSourceManager(app, get(), get()) }

        addSingletonFactory { MangaExtensionManager(app) }
        addSingletonFactory { AnimeExtensionManager(app) }

        addSingletonFactory { MangaDownloadProvider(app) }
        addSingletonFactory { MangaDownloadManager(app) }
        addSingletonFactory { MangaDownloadCache(app) }

        addSingletonFactory { AnimeDownloadProvider(app) }
        addSingletonFactory { AnimeDownloadManager(app) }
        addSingletonFactory { AnimeDownloadCache(app) }

        addSingletonFactory { TrackerManager(app) }
        addSingletonFactory { DelayedAnimeTrackingStore(app) }
        addSingletonFactory { DelayedMangaTrackingStore(app) }

        addSingletonFactory { ImageSaver(app) }

        addSingletonFactory { AndroidStorageFolderProvider(app) }

        addSingletonFactory { LocalMangaSourceFileSystem(get()) }
        addSingletonFactory { LocalMangaCoverManager(app, get()) }

        addSingletonFactory { LocalAnimeSourceFileSystem(get()) }
        addSingletonFactory { LocalAnimeBackgroundManager(app, get()) }
        addSingletonFactory { LocalAnimeCoverManager(app, get()) }
        addSingletonFactory { LocalAnimeFetchTypeManager(app, get()) }
        addSingletonFactory { LocalEpisodeThumbnailManager(app, get()) }

        addSingletonFactory { StorageManager(app, get()) }

        addSingletonFactory { ExternalIntents() }

        addSingletonFactory { TorrentServerApi(get(), get()) }
        addSingletonFactory { TorrentServerUtils(get(), get()) }

        // Asynchronously init expensive components for a faster cold start
        ContextCompat.getMainExecutor(app).execute {
            get<NetworkHelper>()

            get<MangaSourceManager>()
            get<AnimeSourceManager>()

            get<Database>()
            get<AnimeDatabase>()

            get<MangaDownloadManager>()
            get<AnimeDownloadManager>()
        }
    }
}
