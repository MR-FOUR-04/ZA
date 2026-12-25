package eu.kanade.tachiyomi.ui.recap

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import tachiyomi.domain.ai.VerseRecapDialogue
import tachiyomi.domain.ai.VerseRecapLogic
import tachiyomi.domain.ai.VerseTranslateBubble
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Tier A evidence: dialogue from chapters the user already translated.
 *
 * Reads only the translate feature's on-disk artifacts — the queue
 * snapshot (`translate-queue.json`: registry rows for fully translated
 * chapters plus job rows, whose persisted page cache keys also cover
 * PARTIAL/parked translations) and the bubble cache files under
 * `translate-cache/` — through minimal mirror DTOs, so recap never
 * touches translate package internals.
 *
 * Known gap, by construction: reader on-demand translations write only
 * content-addressed cache files (`<sha256(imageBytes)>|<lang>|<style>.json`
 * containing a bare bubble list). Nothing on disk maps those files back
 * to a work/chapter, so they cannot be indexed here without a
 * translate-package change that persists a page->chapter index. Queue
 * translations (including partial jobs) ARE indexed via the snapshot.
 *
 * Chapters past [boundary] are dropped here (exact <=, no epsilon) and
 * again in [VerseRecapLogic.capDialogue]; a corrupt/missing cache
 * simply means less evidence, never a crash or a guessed line.
 */
class RecapDialogueSource(context: Context) {

    private val filesDir = context.applicationContext.filesDir
    private val json = Json { ignoreUnknownKeys = true }
    private val bubblesSerializer = ListSerializer(VerseTranslateBubble.serializer())

    @Serializable
    private data class RegistryRecordDto(
        val workKey: String = "",
        val chapterNumber: Double = -1.0,
        val targetLang: String = "",
        val translatedAt: Long = 0L,
        val pageCacheKeys: List<String> = emptyList(),
    )

    @Serializable
    private data class JobRecordDto(
        val workKey: String = "",
        val chapterNumber: Double = -1.0,
        val targetLang: String = "",
        val updatedAt: Long = 0L,
        val state: String = "",
        val pageCacheKeys: List<String> = emptyList(),
    )

    @Serializable
    private data class SnapshotDto(
        val registry: List<RegistryRecordDto> = emptyList(),
        val jobs: List<JobRecordDto> = emptyList(),
    )

    /** One indexed translated chapter, from registry or a queue job. */
    private data class IndexedChapter(
        val workKey: String,
        val chapterNumber: Double,
        val targetLang: String,
        val updatedAt: Long,
        val pageCacheKeys: List<String>,
        /** Registry rows are complete; job rows may be partial. */
        val complete: Boolean,
    )

    /**
     * Dialogue for [workKey] at or below [boundary], capped by
     * [VerseRecapLogic.capDialogue]. When a chapter was translated into
     * several languages the [answerLang] version wins, else the newest;
     * a complete registry row beats a partial job row. Bubble text
     * prefers the translation, falling back to the original.
     *
     * Only the newest [VerseRecapLogic.MAX_DIALOGUE_CHAPTERS] chapters
     * are preselected BEFORE any cache file is read, pages keep their
     * stored order (bubbles sort y/x within a page only), and reading
     * streams under a character cap so a huge library never loads
     * unbounded text into memory.
     */
    suspend fun dialogueFor(
        workKey: String,
        boundary: Double,
        answerLang: String,
    ): List<VerseRecapDialogue> = withContext(Dispatchers.IO) {
        val normalizedBoundary = VerseRecapLogic.normalizeNumber(boundary)
        val indexed = readIndex()
            .filter { it.workKey == workKey }
            .filter {
                it.chapterNumber >= 0.0 &&
                    VerseRecapLogic.normalizeNumber(it.chapterNumber) <= normalizedBoundary
            }
            .filter { record -> record.pageCacheKeys.any { it.isNotBlank() } }
        if (indexed.isEmpty()) return@withContext emptyList()

        val bestPerChapter = indexed
            .groupBy { VerseRecapLogic.normalizeNumber(it.chapterNumber) }
            .values
            .map { candidates ->
                candidates.maxWithOrNull(
                    compareBy<IndexedChapter> {
                        if (it.targetLang.equals(answerLang, ignoreCase = true)) 1 else 0
                    }.thenBy { if (it.complete) 1 else 0 }
                        .thenBy { it.pageCacheKeys.count { key -> key.isNotBlank() } }
                        .thenBy { it.updatedAt },
                )!!
            }
            // Preselect the newest chapters before touching cache files:
            // older dialogue is what the caps would drop anyway.
            .sortedByDescending { it.chapterNumber }
            .take(VerseRecapLogic.MAX_DIALOGUE_CHAPTERS)

        val entries = mutableListOf<VerseRecapDialogue>()
        var totalChars = 0
        for (record in bestPerChapter) {
            coroutineContext.ensureActive()
            if (totalChars >= VerseRecapLogic.MAX_DIALOGUE_CHARS_TOTAL) break
            val text = readChapterText(record.pageCacheKeys)
            if (text.isBlank()) continue
            entries += VerseRecapDialogue(chapter = record.chapterNumber, text = text)
            totalChars += text.length
        }
        VerseRecapLogic.capDialogue(entries, boundary)
    }

    /**
     * Streams one chapter's pages in stored page order, sorting bubbles
     * by y then x WITHIN each page only (a global sort would interleave
     * pages). Keeps a head and a rolling tail under the per-chapter cap
     * so memory stays bounded however many pages the chapter has.
     */
    private suspend fun readChapterText(pageCacheKeys: List<String>): String {
        val headCap = VerseRecapLogic.MAX_DIALOGUE_CHARS_PER_CHAPTER * 3 / 5
        val tailCap = VerseRecapLogic.MAX_DIALOGUE_CHARS_PER_CHAPTER - headCap
        val head = StringBuilder()
        var tail = ""
        var truncated = false
        for (key in pageCacheKeys) {
            if (key.isBlank()) continue
            coroutineContext.ensureActive()
            val pageText = readBubbles(key)
                .sortedWith(compareBy({ it.y }, { it.x }))
                .map { bubble -> bubble.translation.ifBlank { bubble.original }.trim() }
                .filter { it.isNotBlank() }
                .joinToString("\n")
            if (pageText.isBlank()) continue
            if (head.length < headCap) {
                if (head.isNotEmpty()) head.append('\n')
                val room = headCap - head.length
                head.append(pageText.take(room))
                if (pageText.length > room) truncated = true
            } else {
                truncated = true
            }
            tail = (if (tail.isEmpty()) pageText else "$tail\n$pageText").takeLast(tailCap)
        }
        if (head.isEmpty()) return tail.trim()
        // Whole chapter fit in the head: tail duplicates it, drop tail.
        if (!truncated) return head.toString().trim()
        return VerseRecapLogic.truncateHeadTail(
            head.toString() + "\n" + tail,
            VerseRecapLogic.MAX_DIALOGUE_CHARS_PER_CHAPTER,
        ).trim()
    }

    private fun readIndex(): List<IndexedChapter> {
        val snapshot = try {
            val file = File(filesDir, "translate-queue.json")
            if (!file.isFile) return emptyList()
            json.decodeFromString(SnapshotDto.serializer(), file.readText())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return emptyList()
        }
        val registryIndexed = snapshot.registry.map { record ->
            IndexedChapter(
                workKey = record.workKey,
                chapterNumber = record.chapterNumber,
                targetLang = record.targetLang,
                updatedAt = record.translatedAt,
                pageCacheKeys = record.pageCacheKeys,
                complete = true,
            )
        }
        val jobIndexed = snapshot.jobs
            // Cancelled/failed jobs may hold stale keys for pages that
            // were never finished; partial/done/parked jobs are honest
            // evidence for the pages they did translate.
            .filter { it.state != "CANCELLED" && it.state != "FAILED" }
            .map { job ->
                IndexedChapter(
                    workKey = job.workKey,
                    chapterNumber = job.chapterNumber,
                    targetLang = job.targetLang,
                    updatedAt = job.updatedAt,
                    pageCacheKeys = job.pageCacheKeys,
                    complete = job.state == "DONE",
                )
            }
        return registryIndexed + jobIndexed
    }

    private fun readBubbles(cacheKey: String): List<VerseTranslateBubble> {
        // Cache keys are "<sha256>|<lang>|<style>"; anything that could
        // escape the cache directory is refused, mirroring the writer.
        if (cacheKey.isBlank() || cacheKey.contains('/') || cacheKey.contains('\\')) {
            return emptyList()
        }
        return try {
            val file = File(File(filesDir, "translate-cache"), "$cacheKey.json")
            if (!file.isFile) {
                emptyList()
            } else {
                json.decodeFromString(bubblesSerializer, file.readText())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
}
