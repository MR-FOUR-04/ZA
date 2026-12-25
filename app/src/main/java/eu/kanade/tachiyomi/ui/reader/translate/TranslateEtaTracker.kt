package eu.kanade.tachiyomi.ui.reader.translate

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TranslateStats(
    val activePages: Int = 0,
    val completedPages: Int = 0,
    val avgSecondsPerPage: Double? = null,
) {
    fun etaSeconds(
        remainingPages: Int,
        concurrency: Int = TranslateEtaTracker.EFFECTIVE_CONCURRENCY,
    ): Long? = TranslateLogic.etaSeconds(remainingPages, avgSecondsPerPage, concurrency)
}

/**
 * Rolling per-page timing shared by the reader and the translation queue,
 * so ETAs shown anywhere reflect the real current speed (network + model).
 * Average covers the last [WINDOW] network-translated pages; cache hits
 * are not timed because they are instant.
 */
object TranslateEtaTracker {

    /**
     * Pages translated in parallel; must match the network semaphore
     * permits in ReaderTranslateManager so ETAs divide by real parallelism.
     */
    const val EFFECTIVE_CONCURRENCY = 3

    private const val WINDOW = 20
    private val samplesMs = ArrayDeque<Long>()

    private val _stats = MutableStateFlow(TranslateStats())
    val stats: StateFlow<TranslateStats> = _stats.asStateFlow()

    @Synchronized
    fun pageStarted() {
        _stats.value = _stats.value.copy(activePages = _stats.value.activePages + 1)
    }

    @Synchronized
    fun pageFinished(durationMs: Long?, counted: Boolean = true) {
        if (durationMs != null && durationMs > 0) {
            samplesMs.addLast(durationMs)
            while (samplesMs.size > WINDOW) samplesMs.removeFirst()
        }
        val avg = if (samplesMs.isEmpty()) {
            null
        } else {
            samplesMs.average() / 1000.0
        }
        _stats.value = _stats.value.copy(
            activePages = (_stats.value.activePages - 1).coerceAtLeast(0),
            completedPages = _stats.value.completedPages + if (counted) 1 else 0,
            avgSecondsPerPage = avg,
        )
    }

    /** Test/seed hook: prefill the rolling average. */
    @Synchronized
    fun seed(samplesSeconds: List<Double>) {
        samplesMs.clear()
        samplesSeconds.takeLast(WINDOW).forEach { samplesMs.addLast((it * 1000).toLong()) }
        _stats.value = _stats.value.copy(
            avgSecondsPerPage = if (samplesMs.isEmpty()) null else samplesMs.average() / 1000.0,
        )
    }
}
