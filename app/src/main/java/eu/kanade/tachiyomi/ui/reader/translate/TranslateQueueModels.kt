package eu.kanade.tachiyomi.ui.reader.translate

import kotlinx.serialization.Serializable

enum class TranslateJobState {
    QUEUED,
    RUNNING,

    /** Parked until the daily quota reset ([TranslateJob.resumeAtMs]). */
    WAITING_LIMIT,

    /** Parked until the user signs in; auto-resumes on sign-in. */
    WAITING_AUTH,

    /**
     * Parked explicit-hentai job while the tier is below ALL;
     * auto-resumes when the tier rises to ALL. Mature/unknown
     * jobs never park here.
     */
    WAITING_ADULT,
    DONE,

    /** Some pages translated, some failed; see [TranslateJob.failedPages]. */
    PARTIAL,
    FAILED,
    CANCELLED,
}

@Serializable
data class TranslateJob(
    val id: String,
    val workKey: String,
    val mangaId: Long,
    val sourceId: Long,
    val workTitle: String,
    val coverUrl: String? = null,
    val chapterId: Long,
    val chapterName: String,
    val chapterNumber: Double = -1.0,
    val chapterUrl: String = "",
    val targetLang: String,
    val style: String = "formal",
    val sourceLang: String? = null,
    val state: TranslateJobState = TranslateJobState.QUEUED,
    val pagesDone: Int = 0,
    val pagesTotal: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val resumeAtMs: Long = 0L,
    val error: String? = null,

    /** Page indices that failed in the last run (PARTIAL/FAILED jobs). */
    val failedPages: List<Int> = emptyList(),

    /** Next run processes only [failedPages] instead of the whole chapter. */
    val retryOnlyFailed: Boolean = false,

    /** Also render translated pages to local files for offline reading. */
    val downloadOffline: Boolean = false,

    /**
     * Cache keys of pages already translated, aligned by page index
     * ("" = unknown/not yet). Persisted so a retry-only-failed run can
     * still register the complete key list for delete/cache checks.
     */
    val pageCacheKeys: List<String> = emptyList(),

    /**
     * Explicit-hentai verdict snapshotted at enqueue (owner
     * policy: mature/ecchi/unknown are false). Clearance is
     * rechecked against the current tier at process time.
     */
    val isAdult: Boolean = false,

    /** Entry+metadata genres at enqueue, for load re-derivation. */
    val genres: List<String> = emptyList(),

    /** True when [isAdult] was snapshotted under explicit policy. */
    val explicitPolicy: Boolean = false,
) {
    /**
     * Queued, running or parked (WAITING_LIMIT/WAITING_AUTH/
     * WAITING_ADULT) work.
     * PARTIAL is deliberately not active: it needs an explicit retry.
     */
    val isActive: Boolean
        get() = state == TranslateJobState.QUEUED ||
            state == TranslateJobState.RUNNING ||
            state == TranslateJobState.WAITING_LIMIT ||
            state == TranslateJobState.WAITING_AUTH ||
            state == TranslateJobState.WAITING_ADULT

    val isTerminal: Boolean
        get() = state == TranslateJobState.DONE ||
            state == TranslateJobState.PARTIAL ||
            state == TranslateJobState.FAILED ||
            state == TranslateJobState.CANCELLED

    val remainingPages: Int
        get() = (pagesTotal - pagesDone).coerceAtLeast(0)

    fun registryKey(): String =
        TranslateLogic.registryKey(mangaId, chapterId, targetLang, style)
}

/** A chapter fully translated into one language; survives restarts. */
@Serializable
data class TranslatedChapterRecord(
    val registryKey: String,
    val workKey: String,
    val mangaId: Long,
    val sourceId: Long,
    val workTitle: String,
    val coverUrl: String? = null,
    val chapterId: Long,
    val chapterName: String,
    val chapterNumber: Double = -1.0,
    val chapterUrl: String = "",
    val targetLang: String,
    val style: String = "formal",
    val pagesTotal: Int = 0,
    val translatedAt: Long = 0L,

    /** Bubble-cache keys of every page, for delete/cache-presence checks. */
    val pageCacheKeys: List<String> = emptyList(),

    /** True when translated pages were also rendered to local files. */
    val downloaded: Boolean = false,
    val localPath: String? = null,
    val sizeBytes: Long = 0L,

    /**
     * Explicit-hentai verdict copied from the job. Downloads UI
     * masks title/chapter and blocks opening below ALL; mature/
     * unknown records stay visible. Legacy rows default false.
     */
    val isAdult: Boolean = false,

    /** Entry+metadata genres copied from the job. */
    val genres: List<String> = emptyList(),

    /** See [TranslateJob.explicitPolicy]. */
    val explicitPolicy: Boolean = false,
)

@Serializable
data class TranslateQueueSnapshot(
    val jobs: List<TranslateJob> = emptyList(),
    val registry: List<TranslatedChapterRecord> = emptyList(),
)

/** One page image fetched for queue translation without opening the reader. */
class TranslateQueuePage(
    val index: Int,
    val loadBytes: suspend () -> ByteArray,
)
