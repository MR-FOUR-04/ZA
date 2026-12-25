package eu.kanade.tachiyomi.ui.reader.translate

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

/**
 * Priority of one page translation competing for the shared network
 * permits. The page the user is looking at must never queue behind
 * speculative prefetch of pages they may never open.
 */
enum class TranslatePriority {
    /** Speculative warm-up of upcoming pages; yields to everything. */
    PREFETCH,

    /** Background queue chapters and other non-visible work. */
    NORMAL,

    /** The page currently on screen in the reader. */
    VISIBLE,
}

/**
 * Bounded-concurrency gate with priority-ordered admission, replacing a
 * plain semaphore (whose wake order cannot express "visible first").
 *
 * Waiters are admitted highest-priority first, FIFO within a priority.
 * A waiter is tagged (the page cache key) so [promote] can raise a
 * still-waiting translation when a more important caller joins the same
 * in-flight work — e.g. prefetch started a page silently and the user
 * then opens it: the shared work jumps the queue instead of staying
 * speculative. Promotion never lowers a priority.
 *
 * Cancellation is safe in both races: a cancelled waiter removes itself,
 * and a waiter granted a permit in the same instant it was cancelled
 * hands the permit on instead of leaking it.
 */
internal class TranslatePriorityGate(private val permits: Int) {

    private class Waiter(
        val tag: String,
        var priority: TranslatePriority,
        val sequence: Long,
    ) {
        val deferred = CompletableDeferred<Unit>()

        /** Set under the gate lock when a permit is transferred to us. */
        var granted = false
    }

    private val lock = Any()
    private val waiters = mutableListOf<Waiter>()
    private var inUse = 0
    private var nextSequence = 0L

    /** Raises the priority of a waiting [tag]; no-op if not waiting. */
    fun promote(tag: String, priority: TranslatePriority) {
        synchronized(lock) {
            waiters.firstOrNull { it.tag == tag }?.let { waiter ->
                if (priority.ordinal > waiter.priority.ordinal) {
                    waiter.priority = priority
                }
            }
        }
    }

    /**
     * Runs [block] holding one permit, waiting in priority order if all
     * permits are taken. The permit is always released, including when
     * the waiting coroutine is cancelled.
     */
    suspend fun <T> withPermit(
        priority: TranslatePriority,
        tag: String,
        block: suspend () -> T,
    ): T {
        acquire(priority, tag)
        try {
            return block()
        } finally {
            release()
        }
    }

    private suspend fun acquire(priority: TranslatePriority, tag: String) {
        val waiter = synchronized(lock) {
            // Fast path only when nobody is waiting: a newcomer must not
            // jump ahead of already-queued work of any priority. (A
            // visible page arriving while prefetch merely WAITS still
            // goes first, because admission picks by priority.)
            if (inUse < permits && waiters.isEmpty()) {
                inUse++
                return
            }
            Waiter(tag, priority, nextSequence++).also { waiters += it }
        }
        try {
            waiter.deferred.await()
        } catch (e: CancellationException) {
            val wasGranted = synchronized(lock) {
                waiters.remove(waiter)
                waiter.granted
            }
            // Granted and cancelled in the same instant: we own a permit
            // nobody will use, so hand it to the next waiter.
            if (wasGranted) release()
            throw e
        }
    }

    private fun release() {
        val next = synchronized(lock) {
            val candidate = waiters.maxWithOrNull(
                compareBy<Waiter> { it.priority.ordinal }
                    .thenByDescending { it.sequence },
            )
            if (candidate == null) {
                inUse--
                null
            } else {
                // Permit transfers directly: inUse is unchanged.
                waiters.remove(candidate)
                candidate.granted = true
                candidate
            }
        }
        next?.deferred?.complete(Unit)
    }
}
