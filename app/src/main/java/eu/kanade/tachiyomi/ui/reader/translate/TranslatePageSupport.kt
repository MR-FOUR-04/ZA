package eu.kanade.tachiyomi.ui.reader.translate

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.TextView
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_translate_progress
import tachiyomi.i18n.verse_translate_progress_no_eta
import tachiyomi.i18n.verse_translate_translating

// No page-name/URL cache identity here on purpose: the translation cache
// key is the SHA-256 of the exact image bytes (see TranslateLogic.cacheKey),
// so identical names/sizes can never serve another image's bubbles.

fun ReaderPage.translateChapterKey(): String {
    return runCatching {
        val chapter = chapter.chapter
        "${chapter.manga_id}/${chapter.id}/${chapter.url}"
    }.getOrDefault("unknown-chapter")
}

/** Small "Translating…" chip shown over a page while its bubbles load. */
fun createTranslateChip(context: Context): TextView {
    val density = context.resources.displayMetrics.density
    return TextView(context).apply {
        text = context.stringResource(MR.strings.verse_translate_translating)
        setTextColor(Color.WHITE)
        textSize = 12f
        val padH = (10 * density).toInt()
        val padV = (5 * density).toInt()
        setPadding(padH, padV, padH, padV)
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f
            setColor(Color.argb(200, 20, 20, 24))
        }
        visibility = View.GONE
        elevation = 8 * density
    }
}

/**
 * Ticks a page chip once a second with chapter progress + ETA, e.g.
 * "Translating… 12/80 • ~40s left". Falls back to the plain label until
 * the chapter total / a timing sample is known.
 */
class TranslateChipTicker(
    private val chip: TextView,
    private val manager: ReaderTranslateManager,
) {
    private var job: Job? = null

    fun start(scope: CoroutineScope, chapterKey: String) {
        stop()
        job = scope.launch {
            while (isActive) {
                val progress = manager.chapterProgress.value[chapterKey]
                val total = progress?.totalPages ?: 0
                chip.text = if (total > 0) {
                    val done = progress?.done ?: 0
                    val eta = TranslateEtaTracker.stats.value
                        .etaSeconds((total - done).coerceAtLeast(0))
                    if (eta != null && eta > 0) {
                        chip.context.stringResource(
                            MR.strings.verse_translate_progress,
                            done,
                            total,
                            TranslateLogic.formatEta(eta),
                        )
                    } else {
                        chip.context.stringResource(
                            MR.strings.verse_translate_progress_no_eta,
                            done,
                            total,
                        )
                    }
                } else {
                    chip.context.stringResource(MR.strings.verse_translate_translating)
                }
                delay(1_000L)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }
}
