package eu.kanade.tachiyomi.ui.reader.enhance

import kotlinx.serialization.Serializable
import tachiyomi.domain.enhance.EnhanceConfig
import tachiyomi.domain.enhance.EnhanceLogic
import tachiyomi.domain.enhance.EnhanceStyle

enum class EnhanceJobState {
    QUEUED,
    RUNNING,

    /** Parked until the on-device model pack is installed. */
    WAITING_PACK,

    /** Parked until the device is charging (charging-only job). */
    WAITING_CHARGING,
    DONE,

    /** Some pages processed, some failed; see [EnhanceJob.failedPages]. */
    PARTIAL,
    FAILED,
    CANCELLED,
}

/**
 * One chapter queued for on-device enhance/colorize/upscale. The mode
 * flags/style/intensity are a snapshot of the [EnhanceConfig] at enqueue
 * time, so later settings changes never mutate queued work. [isAdult]
 * is the explicit-hentai verdict snapshotted at enqueue (owner
 * policy: mature/ecchi/unknown are false), but clearance is NOT:
 * the engine rechecks the current content tier at process time (per
 * chapter and per page), so lowering the tier after enqueue blocks the
 * job and raising it allows it. [adultAllowed] is kept only for
 * snapshot back-compat and is ignored as a gate.
 */
@Serializable
data class EnhanceJob(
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
    val enhance: Boolean = false,
    val colorize: Boolean = false,
    val upscale: Boolean = false,

    /** [EnhanceStyle] name snapshot; unknown names fall back in [config]. */
    val style: String,
    val intensity: Float = 1f,

    /** Also write processed pages to local files for offline reading. */
    val downloadOffline: Boolean = false,

    /** Only run while charging; parks in WAITING_CHARGING otherwise. */
    val chargingOnly: Boolean = false,
    val isAdult: Boolean = false,
    val adultAllowed: Boolean = false,

    /**
     * Entry genres snapshotted at enqueue, so the explicit verdict
     * can be re-derived on load if the policy/tag list ever changes.
     * Empty on legacy jobs written before this field existed.
     */
    val genres: List<String> = emptyList(),

    /**
     * True when [isAdult] was snapshotted under the explicit-only
     * policy. Legacy jobs (false) get their broad/unknown flag
     * re-derived from [genres] on load; policy jobs keep their
     * snapshot (it may rest on metadata not stored here).
     */
    val explicitPolicy: Boolean = false,
    val state: EnhanceJobState = EnhanceJobState.QUEUED,
    val pagesDone: Int = 0,
    val pagesTotal: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val error: String? = null,

    /** Page indices that failed in the last run (PARTIAL/FAILED jobs). */
    val failedPages: List<Int> = emptyList(),

    /** Next run processes only [failedPages] instead of the whole chapter. */
    val retryOnlyFailed: Boolean = false,

    /**
     * Page indices verified complete in earlier runs (processed and,
     * for offline jobs, written). Retry runs may only count these as
     * already done; anything else must be re-attempted, never assumed.
     */
    val donePages: List<Int> = emptyList(),

    /**
     * [tachiyomi.domain.enhance.EnhanceMode] names actually applied by
     * earlier runs (union). Registry truth comes from this plus the
     * finishing run, not from the requested mode flags: an
     * already-color chapter requested COLORIZE but applied nothing.
     */
    val appliedModes: List<String> = emptyList(),
) {
    /**
     * Queued, running or parked (WAITING_PACK/WAITING_CHARGING) work.
     * PARTIAL is deliberately not active: it needs an explicit retry.
     */
    val isActive: Boolean
        get() = state == EnhanceJobState.QUEUED ||
            state == EnhanceJobState.RUNNING ||
            state == EnhanceJobState.WAITING_PACK ||
            state == EnhanceJobState.WAITING_CHARGING

    val isTerminal: Boolean
        get() = state == EnhanceJobState.DONE ||
            state == EnhanceJobState.PARTIAL ||
            state == EnhanceJobState.FAILED ||
            state == EnhanceJobState.CANCELLED

    val remainingPages: Int
        get() = (pagesTotal - pagesDone).coerceAtLeast(0)

    /**
     * The processing config snapshotted into this job. `enabled` is true
     * (a queued job is explicit user intent) and `wifiOnly` is false:
     * processing is on-device, only the page fetch uses the network and
     * that follows the normal reader/download rules.
     */
    fun config(): EnhanceConfig = EnhanceConfig(
        enabled = true,
        enhance = enhance,
        colorize = colorize,
        upscale = upscale,
        style = runCatching { EnhanceStyle.valueOf(style) }
            .getOrElse { EnhanceStyle.values().first() },
        intensity = intensity,
        wifiOnly = false,
        chargingOnly = chargingOnly,
    )

    /**
     * Registry identity under [modelVersion] + combined [modelFileHash]
     * (see [EnhanceLogic]): same version string with different model
     * bytes is a different registry row.
     */
    fun registryKey(modelVersion: String, modelFileHash: String? = null): String =
        EnhanceLogic.registryKey(
            mangaId,
            chapterId,
            config(),
            modelVersion,
            modelFileHash = modelFileHash,
        )
}

/** A chapter fully processed with one mode/style/model; survives restarts. */
@Serializable
data class ColoredChapterRecord(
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

    /** Comma-joined [tachiyomi.domain.enhance.EnhanceMode] names applied. */
    val modes: String,
    val style: String,
    val intensity: Float = 1f,
    val pagesTotal: Int = 0,
    val processedAt: Long = 0L,

    /** True when processed pages were also written to local files. */
    val downloaded: Boolean = false,
    val localPath: String? = null,
    val sizeBytes: Long = 0L,

    /** Model pack version the pages were processed with. */
    val modelVersion: String = "",

    /** Combined declared model-hash identity the pages were processed with. */
    val modelHash: String = "",

    /**
     * Explicit-hentai verdict copied from the job. Downloads UI masks
     * the title (and blocks opening) while the tier is below ALL;
     * mature/unknown records stay visible. Defaults false so
     * pre-existing registry rows decode unchanged.
     */
    val isAdult: Boolean = false,

    /** Entry genres copied from the job; see [EnhanceJob.genres]. */
    val genres: List<String> = emptyList(),

    /** See [EnhanceJob.explicitPolicy]. */
    val explicitPolicy: Boolean = false,
)

@Serializable
data class EnhanceQueueSnapshot(
    val jobs: List<EnhanceJob> = emptyList(),
    val registry: List<ColoredChapterRecord> = emptyList(),
)
