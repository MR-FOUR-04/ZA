package tachiyomi.domain.entries.anime.interactor

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.repository.AnimeRepository
import tachiyomi.domain.source.anime.service.AnimeSourceManager

class NetworkToLocalAnime(
    private val animeRepository: AnimeRepository,
    private val sourceManager: AnimeSourceManager,
) {

    suspend fun await(anime: Anime): Anime {
        // Fast path: the row already exists, so this is a
        // plain read and needs no lock.
        getAnime(anime.url, anime.source)?.let { return it.withSourceTitle(anime) }

        // Get-or-insert runs under a process-wide lock: two
        // overlapping presentations of one entry (a grid row
        // and a search row landing together) must not both
        // miss the get and mint two rows for one
        // (source, url). The get repeats inside the lock so
        // the loser of the race reads the winner's row.
        return getOrInsertMutex.withLock {
            val localAnime = getAnime(anime.url, anime.source)
            if (localAnime == null) {
                val id = insertAnime(anime)
                anime.copy(id = id!!)
            } else {
                localAnime.withSourceTitle(anime)
            }
        }
    }

    private fun Anime.withSourceTitle(networkAnime: Anime): Anime {
        // if the anime isn't a favorite, set its display title from source
        // if it later becomes a favorite, updated title will go to db
        return if (!favorite) copy(title = networkAnime.title) else this
    }

    private suspend fun getAnime(url: String, sourceId: Long): Anime? {
        return animeRepository.getAnimeByUrlAndSourceId(url, sourceId)
    }

    private suspend fun insertAnime(anime: Anime): Long? {
        return animeRepository.insertAnime(anime)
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
