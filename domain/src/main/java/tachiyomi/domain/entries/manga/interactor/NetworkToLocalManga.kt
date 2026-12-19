package tachiyomi.domain.entries.manga.interactor

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.repository.MangaRepository

class NetworkToLocalManga(
    private val mangaRepository: MangaRepository,
) {

    suspend fun await(manga: Manga): Manga {
        // Fast path: the row already exists, so this is a
        // plain read and needs no lock.
        getManga(manga.url, manga.source)?.let { return it.withSourceTitle(manga) }

        // Get-or-insert runs under a process-wide lock: two
        // overlapping presentations of one entry (a grid row
        // and a search row landing together) must not both
        // miss the get and mint two rows for one
        // (source, url). The get repeats inside the lock so
        // the loser of the race reads the winner's row.
        return getOrInsertMutex.withLock {
            val localManga = getManga(manga.url, manga.source)
            if (localManga == null) {
                val id = insertManga(manga)
                manga.copy(id = id!!)
            } else {
                localManga.withSourceTitle(manga)
            }
        }
    }

    private fun Manga.withSourceTitle(networkManga: Manga): Manga {
        // if the manga isn't a favorite, set its display title from source
        // if it later becomes a favorite, updated title will go to db
        return if (!favorite) copy(title = networkManga.title) else this
    }

    private suspend fun getManga(url: String, sourceId: Long): Manga? {
        return mangaRepository.getMangaByUrlAndSourceId(url, sourceId)
    }

    private suspend fun insertManga(manga: Manga): Long? {
        return mangaRepository.insertManga(manga)
    }

    private companion object {
        /**
         * Serializes get-or-insert across every instance in
         * the process. A UNIQUE(source, url) index would
         * close the same race at the schema level; that
         * migration is future work, out of scope here.
         */
        val getOrInsertMutex = Mutex()
    }
}
