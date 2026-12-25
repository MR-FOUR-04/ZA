package eu.kanade.tachiyomi.ui.reader.translate

import tachiyomi.domain.ai.VerseOcrBlock
import tachiyomi.domain.ai.VerseTranslateBubble
import java.security.MessageDigest

/** Pure helpers for reader chapter translation; unit-tested without Android. */
object TranslateLogic {

    /** Top global manga/manhwa audiences; native names shown in picker. */
    val offeredLanguages = listOf(
        "ar", "en", "es", "pt", "id", "fr", "ru", "de",
        "it", "tr", "vi", "th", "hi", "ja", "ko", "zh",
    )

    private val rtlLanguages = setOf("ar", "ur", "he", "fa", "ps", "ckb", "sd", "yi")

    fun normalizeLang(code: String): String {
        val base = code.lowercase().substringBefore('-').substringBefore('_').trim()
        return when (base) {
            "in" -> "id"
            "iw" -> "he"
            "zh" -> "zh"
            else -> base.ifBlank { "en" }
        }
    }

    fun isRtlLanguage(code: String): Boolean = normalizeLang(code) in rtlLanguages

    fun sha256Hex(input: String): String = sha256HexBytes(input.toByteArray(Charsets.UTF_8))

    fun sha256HexBytes(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Cache identity of one translated page rendering: the exact image
     * bytes (not a page name/URL or byte size, either of which can collide
     * across different images) plus target language and style.
     */
    fun cacheKey(imageBytes: ByteArray, targetLang: String, style: String): String {
        return sha256HexBytes(imageBytes) + "|" + normalizeLang(targetLang) + "|" + style
    }

    /** Longest a daily-limit park may last, whatever the server claims. */
    const val MAX_LIMIT_PARK_MS = 25L * 60L * 60L * 1000L

    /**
     * Reset instant to surface for a daily limit: the server value when it
     * is still in the future, otherwise the next UTC midnight after
     * [nowMs] (the daily quota window), so a missing/stale server value
     * never leaves the queue paused forever or resuming immediately. An
     * absurd far-future server value is clamped to at most
     * [MAX_LIMIT_PARK_MS] out, so a bad clock/epoch on either side can
     * never park the queue for days.
     */
    fun effectiveResetAt(resetAtMs: Long, nowMs: Long): Long {
        if (resetAtMs > nowMs) return minOf(resetAtMs, nowMs + MAX_LIMIT_PARK_MS)
        val dayMs = 86_400_000L
        return Math.floorDiv(nowMs, dayMs) * dayMs + dayMs
    }

    /**
     * Vertical slices [top, bottomExclusive) for uploading a tall page:
     * one segment up to [maxSegment]px tall, otherwise segments of at most
     * [maxSegment]px overlapping by [overlap]px so lettering straddling a
     * cut is whole in at least one segment. Covers [0, height) with no gaps.
     * Every uploaded segment is therefore at most [maxSegment]px tall,
     * including pages only slightly taller than that.
     */
    fun sliceSegments(
        height: Int,
        maxSegment: Int = 3072,
        overlap: Int = 128,
    ): List<Pair<Int, Int>> {
        if (height <= 0) return emptyList()
        val segment = maxSegment.coerceAtLeast(1)
        if (height <= segment) return listOf(0 to height)
        val stepOverlap = overlap.coerceIn(0, segment - 1)
        val segments = mutableListOf<Pair<Int, Int>>()
        var top = 0
        while (top < height) {
            val bottom = minOf(height, top + segment)
            segments += top to bottom
            if (bottom >= height) break
            top = bottom - stepOverlap
        }
        return segments
    }

    /**
     * Maps a 0..1000 relative bubble box to pixel bounds [left, top, right,
     * bottom] in an image of [imageWidth]x[imageHeight], expanding the box
     * by [expandFraction] of its own size in total (half per side) so the
     * patch fully covers the original lettering, clamped to the image.
     */
    fun mapBox(
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        imageWidth: Int,
        imageHeight: Int,
        expandFraction: Float = 0.18f,
    ): FloatArray {
        val left = x / 1000f * imageWidth
        val top = y / 1000f * imageHeight
        val width = w / 1000f * imageWidth
        val height = h / 1000f * imageHeight
        val padX = width * expandFraction / 2f
        val padY = height * expandFraction / 2f
        return floatArrayOf(
            (left - padX).coerceIn(0f, imageWidth.toFloat()),
            (top - padY).coerceIn(0f, imageHeight.toFloat()),
            (left + width + padX).coerceIn(0f, imageWidth.toFloat()),
            (top + height + padY).coerceIn(0f, imageHeight.toFloat()),
        )
    }

    /**
     * Largest text size in [[minSize], [maxSize]] whose laid-out height
     * (via [heightFor]) fits [boxHeight]. Returns [minSize] when even the
     * floor overflows, so text shrinks instead of being ellipsized away.
     */
    fun fitTextSize(
        minSize: Float,
        maxSize: Float,
        boxHeight: Float,
        heightFor: (Float) -> Float,
    ): Float {
        if (maxSize <= minSize) return minSize
        if (heightFor(maxSize) <= boxHeight) return maxSize
        if (heightFor(minSize) > boxHeight) return minSize
        var low = minSize
        var high = maxSize
        repeat(14) {
            val mid = (low + high) / 2f
            if (heightFor(mid) <= boxHeight) low = mid else high = mid
        }
        return low
    }

    /**
     * Last [limit] original->translation pairs from pages before
     * [beforeIndex], in reading order, for translation context.
     */
    fun contextPairs(
        pairsByPageIndex: Map<Int, List<Pair<String, String>>>,
        beforeIndex: Int,
        limit: Int = 12,
    ): List<Pair<String, String>> {
        return pairsByPageIndex.entries
            .filter { it.key < beforeIndex }
            .sortedBy { it.key }
            .flatMap { it.value }
            .takeLast(limit)
    }

    /**
     * Prefers exact on-device OCR geometry: when a bubble echoes an OCR
     * block id, its box becomes the union of the vision box and the OCR
     * box (vision boxes hug the bubble, OCR boxes hug the lettering; the
     * union covers both). Unmatched bubbles keep their vision box.
     */
    fun mergeOcrGeometry(
        bubbles: List<VerseTranslateBubble>,
        ocrBlocks: List<VerseOcrBlock>,
    ): List<VerseTranslateBubble> {
        if (ocrBlocks.isEmpty()) return bubbles
        val byId = ocrBlocks.associateBy { it.id }
        return bubbles.map { bubble ->
            val ocr = bubble.id?.let { byId[it] } ?: return@map bubble
            val left = minOf(bubble.x, ocr.x).coerceIn(0, 1000)
            val top = minOf(bubble.y, ocr.y).coerceIn(0, 1000)
            val right = maxOf(bubble.x + bubble.w, ocr.x + ocr.w).coerceIn(0, 1000)
            val bottom = maxOf(bubble.y + bubble.h, ocr.y + ocr.h).coerceIn(0, 1000)
            bubble.copy(
                x = left,
                y = top,
                w = (right - left).coerceAtLeast(1),
                h = (bottom - top).coerceAtLeast(1),
                original = bubble.original.ifBlank { ocr.text },
            )
        }
    }

    /** Registry identity of one translated chapter in one language/style. */
    fun registryKey(mangaId: Long, chapterId: Long, targetLang: String, style: String): String {
        return "$mangaId/$chapterId/${normalizeLang(targetLang)}/$style"
    }

    /** Work identity shared by queue jobs and the translated registry. */
    fun workKey(sourceId: Long, mangaId: Long): String = "$sourceId/$mangaId"

    /**
     * Human remaining-time estimate from a rolling per-page average.
     * Returns null until at least one page has been timed.
     */
    fun etaSeconds(
        remainingPages: Int,
        avgSecondsPerPage: Double?,
        concurrency: Int = 1,
    ): Long? {
        if (remainingPages <= 0) return 0L
        val avg = avgSecondsPerPage ?: return null
        if (avg <= 0.0) return null
        // Pages translate in parallel, so wall-clock remaining time is the
        // serial estimate divided by how many run at once.
        return (remainingPages * avg / concurrency.coerceAtLeast(1)).toLong().coerceAtLeast(1L)
    }

    /** "45s" / "3m 20s" / "1h 5m" with Western digits. */
    fun formatEta(totalSeconds: Long): String {
        val s = totalSeconds.coerceAtLeast(0L)
        return when {
            s < 60 -> "${s}s"
            s < 3600 -> "${s / 60}m ${s % 60}s"
            else -> "${s / 3600}h ${(s % 3600) / 60}m"
        }
    }
}
