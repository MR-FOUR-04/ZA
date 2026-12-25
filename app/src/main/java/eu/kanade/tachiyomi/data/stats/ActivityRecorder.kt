package eu.kanade.tachiyomi.data.stats

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tachiyomi.domain.stats.VerseActivityKind
import tachiyomi.domain.stats.VerseActivitySession
import tachiyomi.domain.stats.VerseStatsLogic
import java.time.LocalDate
import java.time.ZoneId

/** Identity snapshot for a recording segment. */
data class ActivityTemplate(
    val kind: VerseActivityKind,
    val entryId: Long,
    val itemId: Long,
    val workKey: String,
    val title: String,
    val genres: List<String> = emptyList(),
    val isAdult: Boolean = false,
    val workCompleted: Boolean = false,
)

/**
 * Immutable write captured synchronously under the recorder lock. A later
 * start() can never contaminate an in-flight flush: everything the write
 * needs (session values, segment identity, delete epoch) is frozen here.
 */
private data class PendingWrite(
    val segmentSeq: Int,
    val deleteEpoch: Long,
    val session: VerseActivitySession,
    /** Last write for its segment; its row-id entry is pruned after. */
    val final: Boolean = false,
)

/**
 * Reader session recorder: distinct-page dwell (>=800ms counts), monotonic
 * active time from real page interactions only (heartbeat flushes never
 * append an interaction, so leaving the reader open accrues at most the
 * 60s idle cap after the last page change), 60s heartbeat upsert so
 * process death loses at most a minute. Incognito is the caller's gate:
 * never start. All mutable segment state is guarded by one lock and every
 * flush/finish snapshots synchronously on the caller thread into an
 * immutable [PendingWrite]; writes run serialized on an independent IO
 * scope so onCleared cannot cancel them.
 */
class ReaderActivityRecorder(
    private val repository: ActivityRepository = ActivityRepository(),
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val lock = Any()
    private var heartbeatJob: Job? = null

    private class Segment(
        val seq: Int,
        val template: ActivityTemplate,
        val deleteEpoch: Long,
        val startedAtWall: Long,
        val localDate: LocalDate,
        var pagesTotal: Int,
        var currentPage: Int,
        var currentPageSinceMono: Long,
        var maxPageReached: Int,
    ) {
        val dwellMsByPage = mutableMapOf<Int, Long>()
        val interactionsMono = mutableListOf<Long>()
        var finished = false
    }

    private var segment: Segment? = null
    private var segmentSeq: Int = 0
    private val rowIdsBySegment = mutableMapOf<Int, Long>()

    val activeItemId: Long?
        get() = synchronized(lock) { segment?.takeIf { !it.finished }?.template?.itemId }

    fun start(template: ActivityTemplate, initialPage: Int, pagesTotal: Int) {
        val nowMono = SystemClock.elapsedRealtime()
        val pendingOld: PendingWrite?
        val newSeq: Int
        synchronized(lock) {
            pendingOld = segment?.takeIf { !it.finished }?.let { old ->
                old.finished = true
                snapshotLocked(old, completed = false, nowMono, final = true)
            }
            segmentSeq++
            newSeq = segmentSeq
            segment = Segment(
                seq = newSeq,
                template = template,
                deleteEpoch = ActivityRepository.currentDeleteEpoch(),
                startedAtWall = System.currentTimeMillis(),
                localDate = LocalDate.now(),
                pagesTotal = pagesTotal,
                currentPage = initialPage,
                currentPageSinceMono = nowMono,
                maxPageReached = initialPage,
            ).also { it.interactionsMono += nowMono }
            heartbeatJob?.cancel()
            heartbeatJob = scope.launch {
                while (isActive) {
                    delay(HEARTBEAT_MS)
                    flushSegment(newSeq, completed = false)
                }
            }
            // Enqueue under the lock so snapshot order == write order.
            pendingOld?.let { enqueue(it) }
        }
    }

    fun onPageSelected(pageIndex: Int, pagesTotal: Int) {
        val now = SystemClock.elapsedRealtime()
        synchronized(lock) {
            val current = segment?.takeIf { !it.finished } ?: return
            creditDwellLocked(current, now)
            current.currentPage = pageIndex
            current.currentPageSinceMono = now
            if (pagesTotal > 0) current.pagesTotal = pagesTotal
            if (pageIndex > current.maxPageReached) current.maxPageReached = pageIndex
            current.interactionsMono += now
        }
    }

    /** Flush without ending the segment (pause). Always writes. */
    fun flush(completed: Boolean) {
        synchronized(lock) {
            segment?.takeIf { !it.finished }?.let {
                enqueue(snapshotLocked(it, completed, SystemClock.elapsedRealtime()))
            }
        }
    }

    /** Heartbeat flush: skipped when idle, so no upsert churn. */
    private fun flushSegment(seq: Int, completed: Boolean) {
        synchronized(lock) {
            val current = segment?.takeIf { !it.finished && it.seq == seq } ?: return
            val nowMono = SystemClock.elapsedRealtime()
            val lastInteraction = current.interactionsMono.lastOrNull() ?: return
            if (nowMono - lastInteraction > HEARTBEAT_IDLE_SKIP_MS) return
            enqueue(snapshotLocked(current, completed, nowMono))
        }
    }

    fun finish(completed: Boolean) {
        synchronized(lock) {
            val current = segment?.takeIf { !it.finished } ?: return
            current.finished = true
            segment = null
            heartbeatJob?.cancel()
            heartbeatJob = null
            enqueue(
                snapshotLocked(
                    current,
                    completed,
                    SystemClock.elapsedRealtime(),
                    final = true,
                ),
            )
        }
    }

    /** Caller must hold [lock]: enqueue order must match snapshot order. */
    private fun enqueue(pending: PendingWrite) {
        scope.launch {
            try {
                val rowId = synchronized(lock) { rowIdsBySegment[pending.segmentSeq] ?: 0L }
                val id = repository.upsertLiveSession(
                    pending.session.copy(id = rowId),
                    deleteEpoch = pending.deleteEpoch,
                )
                if (id != 0L && !pending.final) {
                    synchronized(lock) { rowIdsBySegment[pending.segmentSeq] = id }
                }
            } finally {
                if (pending.final) {
                    synchronized(lock) { rowIdsBySegment.remove(pending.segmentSeq) }
                }
            }
        }
    }

    private fun creditDwellLocked(segment: Segment, nowMono: Long) {
        if (segment.currentPage >= 0) {
            val dwell = nowMono - segment.currentPageSinceMono
            if (dwell > 0) {
                segment.dwellMsByPage[segment.currentPage] =
                    (segment.dwellMsByPage[segment.currentPage] ?: 0L) + dwell
            }
        }
    }

    /**
     * Caller must hold [lock]. Builds the immutable session from segment
     * state copies; active time comes from real interactions plus a
     * virtual end capped at the idle limit after the last interaction.
     */
    private fun snapshotLocked(
        segment: Segment,
        completed: Boolean,
        nowMono: Long,
        final: Boolean = false,
    ): PendingWrite {
        creditDwellLocked(segment, nowMono)
        segment.currentPageSinceMono = nowMono
        val active = VerseStatsLogic.capChapterActiveSeconds(
            VerseStatsLogic.activeSecondsFromInteractions(
                segment.interactionsMono.toList(),
                endMs = nowMono,
            ),
            segment.pagesTotal,
        )
        val countedPages = segment.dwellMsByPage
            .filterValues { it >= VerseStatsLogic.PAGE_DWELL_MS }
            .keys
            .sorted()
        val reachedLast = segment.pagesTotal > 0 &&
            segment.maxPageReached >= segment.pagesTotal - 1
        val template = segment.template
        return PendingWrite(
            segmentSeq = segment.seq,
            deleteEpoch = segment.deleteEpoch,
            final = final,
            session = VerseActivitySession(
                kind = VerseActivityKind.MANGA,
                entryId = template.entryId,
                itemId = template.itemId,
                workKey = template.workKey,
                title = template.title,
                genres = template.genres,
                isAdult = template.isAdult,
                startedAt = segment.startedAtWall,
                endedAt = System.currentTimeMillis(),
                localDate = segment.localDate,
                tzId = ZoneId.systemDefault().id,
                activeSeconds = active,
                pagesViewed = countedPages.size,
                pagesTotal = segment.pagesTotal,
                viewedPages = countedPages,
                progressFrom = 0.0,
                progressTo = if (segment.pagesTotal > 0) {
                    (segment.maxPageReached + 1).toDouble() / segment.pagesTotal
                } else {
                    0.0
                },
                completed = completed || reachedLast,
                workCompleted = template.workCompleted && (completed || reachedLast),
            ),
        )
    }

    companion object {
        const val HEARTBEAT_MS = 60_000L

        /** Heartbeat upserts stop after this long without interaction. */
        const val HEARTBEAT_IDLE_SKIP_MS = 5 * 60_000L
    }
}

/**
 * Player session recorder: unique watched content seconds from merged
 * position intervals (seeks excluded, replay of the same segment credits
 * nothing twice, speed capped at 2x by
 * [VerseStatsLogic.watchedDeltaSeconds]), wall active time = credited
 * content / speed, 60s heartbeat upsert. Same lock + immutable snapshot
 * discipline as [ReaderActivityRecorder].
 */
class PlayerActivityRecorder(
    private val repository: ActivityRepository = ActivityRepository(),
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val lock = Any()
    private var heartbeatJob: Job? = null

    private class Segment(
        val seq: Int,
        val template: ActivityTemplate,
        val deleteEpoch: Long,
        val startedAtWall: Long,
        val localDate: LocalDate,
        var lastPosition: Int,
        var durationSeconds: Int,
        val progressFrom: Double,
        var lastPositionChangeMono: Long,
    ) {
        /** Raw credited content intervals; merged on snapshot. */
        val watchedIntervals = mutableListOf<Pair<Double, Double>>()
        var activeWallSeconds: Double = 0.0
        var progressTo: Double = progressFrom
        var finished = false
    }

    private var segment: Segment? = null
    private var segmentSeq: Int = 0
    private val rowIdsBySegment = mutableMapOf<Int, Long>()

    val activeItemId: Long?
        get() = synchronized(lock) { segment?.takeIf { !it.finished }?.template?.itemId }

    fun start(template: ActivityTemplate, initialPosition: Int, duration: Int) {
        val pendingOld: PendingWrite?
        val newSeq: Int
        synchronized(lock) {
            pendingOld = segment?.takeIf { !it.finished }?.let { old ->
                old.finished = true
                snapshotLocked(old, completed = false, final = true)
            }
            segmentSeq++
            newSeq = segmentSeq
            segment = Segment(
                seq = newSeq,
                template = template,
                deleteEpoch = ActivityRepository.currentDeleteEpoch(),
                startedAtWall = System.currentTimeMillis(),
                localDate = LocalDate.now(),
                lastPosition = initialPosition,
                durationSeconds = duration.coerceAtLeast(0),
                progressFrom = if (duration > 0) {
                    initialPosition.toDouble() / duration
                } else {
                    0.0
                },
                lastPositionChangeMono = SystemClock.elapsedRealtime(),
            )
            heartbeatJob?.cancel()
            heartbeatJob = scope.launch {
                while (isActive) {
                    delay(ReaderActivityRecorder.HEARTBEAT_MS)
                    flushSegment(newSeq, completed = false)
                }
            }
            // Enqueue under the lock so snapshot order == write order.
            pendingOld?.let { enqueue(it) }
        }
    }

    fun onSecond(position: Int, duration: Int, speed: Float) {
        synchronized(lock) {
            val current = segment?.takeIf { !it.finished } ?: return
            if (position != current.lastPosition) {
                current.lastPositionChangeMono = SystemClock.elapsedRealtime()
            }
            if (current.lastPosition >= 0) {
                val delta = VerseStatsLogic.watchedDeltaSeconds(
                    current.lastPosition,
                    position,
                    speed,
                )
                if (delta > 0) {
                    current.watchedIntervals +=
                        current.lastPosition.toDouble() to
                        (current.lastPosition + delta)
                    current.activeWallSeconds += delta / speed.coerceIn(0.25f, 2f)
                }
            }
            current.lastPosition = position
            if (duration > 0) current.durationSeconds = duration
            if (duration > 0) {
                val progress = position.toDouble() / duration
                if (progress > current.progressTo) current.progressTo = progress
            }
        }
    }

    /** Flush without ending the segment (pause). Always writes. */
    fun flush(completed: Boolean) {
        synchronized(lock) {
            segment?.takeIf { !it.finished }?.let {
                enqueue(snapshotLocked(it, completed))
            }
        }
    }

    /** Heartbeat flush: skipped when position is stale, no upsert churn. */
    private fun flushSegment(seq: Int, completed: Boolean) {
        synchronized(lock) {
            val current = segment?.takeIf { !it.finished && it.seq == seq } ?: return
            val idleMs = SystemClock.elapsedRealtime() - current.lastPositionChangeMono
            if (idleMs > ReaderActivityRecorder.HEARTBEAT_IDLE_SKIP_MS) return
            enqueue(snapshotLocked(current, completed))
        }
    }

    fun finish(completed: Boolean) {
        synchronized(lock) {
            val current = segment?.takeIf { !it.finished } ?: return
            current.finished = true
            segment = null
            heartbeatJob?.cancel()
            heartbeatJob = null
            enqueue(snapshotLocked(current, completed, final = true))
        }
    }

    /** Caller must hold [lock]: enqueue order must match snapshot order. */
    private fun enqueue(pending: PendingWrite) {
        scope.launch {
            try {
                val rowId = synchronized(lock) { rowIdsBySegment[pending.segmentSeq] ?: 0L }
                val id = repository.upsertLiveSession(
                    pending.session.copy(id = rowId),
                    deleteEpoch = pending.deleteEpoch,
                )
                if (id != 0L && !pending.final) {
                    synchronized(lock) { rowIdsBySegment[pending.segmentSeq] = id }
                }
            } finally {
                if (pending.final) {
                    synchronized(lock) { rowIdsBySegment.remove(pending.segmentSeq) }
                }
            }
        }
    }

    /** Caller must hold [lock]. */
    private fun snapshotLocked(
        segment: Segment,
        completed: Boolean,
        final: Boolean = false,
    ): PendingWrite {
        // Unique coverage only: replayed ranges merge away.
        val watched = VerseStatsLogic.uniqueWatchedSeconds(
            segment.watchedIntervals.toList(),
        ).toLong()
        val qualified = VerseStatsLogic.episodeQualified(
            progressTo = segment.progressTo,
            watchedSeconds = watched,
            durationSeconds = segment.durationSeconds.toLong(),
            seenTransition = completed,
        )
        // Seek-to-end never completes: completion needs qualified watched
        // coverage plus actually reaching the end / seen transition.
        val episodeCompleted = qualified &&
            (completed || segment.progressTo >= VerseStatsLogic.EPISODE_MIN_RATIO)
        val template = segment.template
        return PendingWrite(
            segmentSeq = segment.seq,
            deleteEpoch = segment.deleteEpoch,
            final = final,
            session = VerseActivitySession(
                kind = VerseActivityKind.ANIME,
                entryId = template.entryId,
                itemId = template.itemId,
                workKey = template.workKey,
                title = template.title,
                genres = template.genres,
                isAdult = template.isAdult,
                startedAt = segment.startedAtWall,
                endedAt = System.currentTimeMillis(),
                localDate = segment.localDate,
                tzId = ZoneId.systemDefault().id,
                activeSeconds = segment.activeWallSeconds.toLong(),
                progressFrom = segment.progressFrom,
                progressTo = segment.progressTo,
                completed = episodeCompleted,
                qualifiedCompletion = qualified && episodeCompleted,
                watchedSeconds = watched,
                durationSeconds = segment.durationSeconds.toLong(),
                workCompleted = template.workCompleted && episodeCompleted,
            ),
        )
    }
}
