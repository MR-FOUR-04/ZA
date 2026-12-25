package eu.kanade.tachiyomi.ui.reader.translate

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tachiyomi.domain.ai.VerseOcrBlock
import java.util.concurrent.ConcurrentHashMap

/**
 * On-device OCR (ML Kit bundled models, offline) giving exact text blocks
 * and boxes for a page. The blocks are sent with the page image to the
 * vision translator, which echoes each block id back per bubble; rendering
 * then prefers this exact geometry over the vision model's estimated box.
 *
 * Script choice: a known source language picks its recognizer first
 * (ko/ja/zh); otherwise Latin runs first and the CJK recognizers run only
 * when Latin found little text, keeping the common English-source path to
 * a single fast pass. Any failure returns an empty list and the caller
 * falls back to vision-only translation.
 */
object TranslateOcrEngine {

    private const val MIN_USEFUL_CHARS = 20
    private const val MAX_BLOCKS = 80

    // ML Kit recognizers are shared singletons and not safe for concurrent
    // process() calls on the same script; serialize per recognizer while
    // still allowing different scripts to run in parallel.
    private val recognizerMutexes = ConcurrentHashMap<TextRecognizer, Mutex>()

    private val latin: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    private val korean: TextRecognizer by lazy {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }
    private val japanese: TextRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }
    private val chinese: TextRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }
    private val devanagari: TextRecognizer by lazy {
        TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
    }

    suspend fun recognize(bitmap: Bitmap, sourceLangHint: String?): List<VerseOcrBlock> {
        return try {
            val hint = TranslateLogic.normalizeLang(sourceLangHint.orEmpty())
            val order = when (hint) {
                "ko" -> listOf(korean, latin)

                "ja" -> listOf(japanese, latin)

                "zh" -> listOf(chinese, latin)

                "hi", "mr", "ne" -> listOf(devanagari, latin)

                // Arabic/Thai/other scripts have no ML Kit recognizer:
                // Latin probe only, then Luna vision reads the page alone.
                "ar", "th", "ur", "fa", "he" -> listOf(latin)

                else -> listOf(latin, korean, japanese, chinese, devanagari)
            }
            var best: List<VerseOcrBlock> = emptyList()
            var bestChars = -1
            for ((index, recognizer) in order.withIndex()) {
                val blocks = runRecognizer(recognizer, bitmap)
                val chars = blocks.sumOf { it.text.length }
                if (chars > bestChars) {
                    best = blocks
                    bestChars = chars
                }
                // First recognizer already read the page well; extra passes
                // would only add latency. CJK fallbacks run solely when the
                // page is probably not in the first script.
                if (index == 0 && chars >= MIN_USEFUL_CHARS) break
                if (bestChars >= MIN_USEFUL_CHARS && index >= 1) break
            }
            best
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun runRecognizer(
        recognizer: TextRecognizer,
        bitmap: Bitmap,
    ): List<VerseOcrBlock> {
        val mutex = recognizerMutexes.computeIfAbsent(recognizer) { Mutex() }
        val text = mutex.withLock {
            val task = CompletableDeferred<Text>()
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { task.complete(it) }
                .addOnFailureListener { task.completeExceptionally(it) }
            try {
                task.await()
            } catch (e: CancellationException) {
                // The ML Kit task keeps reading [bitmap] after coroutine
                // cancellation; the caller recycles it as soon as we throw,
                // so wait for the task itself to finish (in NonCancellable)
                // before rethrowing. Only then is recycling safe.
                withContext(NonCancellable) { runCatching { task.await() } }
                throw e
            }
        }
        val width = bitmap.width.coerceAtLeast(1)
        val height = bitmap.height.coerceAtLeast(1)
        return text.textBlocks
            .mapNotNull { block ->
                val box = block.boundingBox ?: return@mapNotNull null
                val content = block.text.trim()
                if (content.isEmpty() || box.width() <= 0 || box.height() <= 0) {
                    return@mapNotNull null
                }
                VerseOcrBlock(
                    id = 0, // renumbered below in reading order
                    x = (box.left * 1000 / width).coerceIn(0, 1000),
                    y = (box.top * 1000 / height).coerceIn(0, 1000),
                    w = (box.width() * 1000 / width).coerceIn(1, 1000),
                    h = (box.height() * 1000 / height).coerceIn(1, 1000),
                    text = content.take(600),
                )
            }
            .sortedWith(compareBy({ it.y }, { it.x }))
            .take(MAX_BLOCKS)
            .mapIndexed { index, block -> block.copy(id = index + 1) }
    }
}
