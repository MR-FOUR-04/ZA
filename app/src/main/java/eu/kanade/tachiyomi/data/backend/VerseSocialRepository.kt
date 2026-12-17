package eu.kanade.tachiyomi.data.backend

import tachiyomi.domain.backend.model.AddListItemRequest
import tachiyomi.domain.backend.model.AnilistStats
import tachiyomi.domain.backend.model.CreateListRequest
import tachiyomi.domain.backend.model.PublicProfileResponse
import tachiyomi.domain.backend.model.RatingRequest
import tachiyomi.domain.backend.model.SyncLibraryEntry
import tachiyomi.domain.backend.model.VerseListResponse
import tachiyomi.domain.backend.model.VerseUser
import tachiyomi.domain.backend.model.VerseWorkKey
import tachiyomi.domain.backend.model.WorkAggregate

/** Aggregate shown on details: Verse ratings first, AniList stats as fallback. */
data class VerseWorkRatingState(
    val aggregate: WorkAggregate? = null,
    val anilistStats: AnilistStats? = null,
    val myScore: Int? = null,
    val myReaction: String? = null,
) {
    /** Verse average when Verse users rated the work, else AniList (0–100 → 0–10). */
    val displayAverage: Double?
        get() = aggregate?.average
            ?: anilistStats?.averageScore?.let { it / 10.0 }

    val hasVerseRatings: Boolean
        get() = (aggregate?.count ?: 0) > 0
}

/**
 * Social operations against the Verse backend: public profiles, follows,
 * lists, and ratings. Every call is a no-op or empty result when the
 * backend is not configured, so callers never branch on configuration.
 */
class VerseSocialRepository(
    private val config: VerseBackendConfig,
    private val api: VerseBackendApi,
    private val authManager: VerseAuthManager,
    private val localStore: VerseLocalSocialStore,
) {

    suspend fun publicProfile(username: String): PublicProfileResponse? {
        if (!config.isConfigured) return null
        return try {
            api.getPublicProfile(username)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun isFollowing(userId: String): Boolean {
        val me = authManager.currentUser ?: return false
        if (!config.isConfigured) return false
        return try {
            api.getFollowers(userId).users.any { it.id == me.id }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun setFollowing(userId: String, follow: Boolean): Boolean {
        if (!config.isConfigured || !authManager.isSignedIn) return false
        return try {
            if (follow) api.follow(userId) else api.unfollow(userId)
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun followers(userId: String): List<VerseUser> {
        if (!config.isConfigured) return emptyList()
        return try {
            api.getFollowers(userId).users
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun following(userId: String): List<VerseUser> {
        if (!config.isConfigured) return emptyList()
        return try {
            api.getFollowing(userId).users
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Lists this device created (the API has no "my lists" endpoint). */
    suspend fun myLists(): List<VerseListResponse> {
        if (!config.isConfigured || !authManager.isSignedIn) return emptyList()
        return localStore.knownListIds().mapNotNull { listId ->
            try {
                api.getList(listId)
            } catch (_: Exception) {
                null
            }
        }
    }

    suspend fun createList(title: String, visibility: String): String? {
        if (!config.isConfigured || !authManager.isSignedIn) return null
        return try {
            val id = api.createList(
                CreateListRequest(title = title, visibility = visibility),
            ).id
            localStore.rememberListId(id)
            id
        } catch (_: Exception) {
            null
        }
    }

    suspend fun addToList(
        listId: String,
        title: String,
        isAnime: Boolean,
        anilistId: Long?,
    ): Boolean {
        if (!config.isConfigured || !authManager.isSignedIn) return false
        return try {
            api.addListItem(
                listId,
                AddListItemRequest(
                    title = title,
                    type = if (isAnime) SyncLibraryEntry.TYPE_ANIME else SyncLibraryEntry.TYPE_MANGA,
                    anilistId = anilistId,
                ),
            )
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Loads the rating state for a work: Verse aggregate first; when Verse
     * has no ratings yet (or the call fails), AniList stats from the
     * backend proxy fill the gap so details never look empty.
     */
    suspend fun ratingState(
        title: String,
        isAnime: Boolean,
        anilistId: Long?,
    ): VerseWorkRatingState {
        if (!config.isConfigured) return VerseWorkRatingState()
        val type = if (isAnime) SyncLibraryEntry.TYPE_ANIME else SyncLibraryEntry.TYPE_MANGA
        val workKey = VerseWorkKey.forWork(anilistId, title, type)
        val aggregate = try {
            api.getAggregate(workKey)
        } catch (_: Exception) {
            null
        }
        val stats = if (aggregate == null || aggregate.count == 0) {
            anilistId?.let {
                try {
                    api.getAnilistStats(it).stats
                } catch (_: Exception) {
                    null
                }
            }
        } else {
            null
        }
        val mine = localStore.myRating(workKey)
        return VerseWorkRatingState(
            aggregate = aggregate,
            anilistStats = stats,
            myScore = mine?.score,
            myReaction = mine?.reaction,
        )
    }

    suspend fun rate(
        title: String,
        isAnime: Boolean,
        anilistId: Long?,
        score: Int?,
        reaction: String?,
    ): VerseWorkRatingState? {
        if (!config.isConfigured || !authManager.isSignedIn) return null
        val type = if (isAnime) SyncLibraryEntry.TYPE_ANIME else SyncLibraryEntry.TYPE_MANGA
        return try {
            val response = api.putRating(
                RatingRequest(
                    title = title,
                    type = type,
                    anilistId = anilistId,
                    score = score,
                    reaction = reaction,
                ),
            )
            localStore.saveMyRating(
                response.workKey,
                VerseMyRating(score = score, reaction = reaction),
            )
            ratingState(title, isAnime, anilistId)
        } catch (_: Exception) {
            null
        }
    }
}
