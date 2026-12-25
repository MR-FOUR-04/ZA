package eu.kanade.tachiyomi.ui.reader.translate

import io.kotest.matchers.floats.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.ai.VerseOcrBlock
import tachiyomi.domain.ai.VerseTranslateBubble

class TranslateLogicTest {

    @Test
    fun `cache key depends on exact bytes and separates language and style`() {
        val bytes = byteArrayOf(1, 2, 3, 4)
        val base = TranslateLogic.cacheKey(bytes, "ar", "formal")
        // Same bytes (a different array instance / page name) = same key.
        base shouldBe TranslateLogic.cacheKey(byteArrayOf(1, 2, 3, 4), "ar", "formal")
        // Same byte size but different content must not collide: identity is
        // the content hash, not size or name.
        base shouldNotBe TranslateLogic.cacheKey(byteArrayOf(1, 2, 3, 5), "ar", "formal")
        base shouldNotBe TranslateLogic.cacheKey(byteArrayOf(4, 3, 2, 1), "ar", "formal")
        // Language (normalized) and style separate entries.
        base shouldBe TranslateLogic.cacheKey(bytes, "ar-EG", "formal")
        base shouldNotBe TranslateLogic.cacheKey(bytes, "fr", "formal")
        base shouldNotBe TranslateLogic.cacheKey(bytes, "ar", "dialect")
        // Format: sha256hex|lang|style.
        base shouldBe TranslateLogic.sha256HexBytes(bytes) + "|ar|formal"
        TranslateLogic.sha256HexBytes(ByteArray(0)) shouldBe
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    }

    @Test
    fun `effective reset falls back to next UTC midnight`() {
        // 2023-11-14T22:13:20Z; next UTC midnight is 1700006400000.
        val now = 1_700_000_000_000L
        TranslateLogic.effectiveResetAt(0L, now) shouldBe 1_700_006_400_000L
        TranslateLogic.effectiveResetAt(now - 1L, now) shouldBe 1_700_006_400_000L
        TranslateLogic.effectiveResetAt(now, now) shouldBe 1_700_006_400_000L
        // A future server value passes through untouched.
        TranslateLogic.effectiveResetAt(now + 60_000L, now) shouldBe now + 60_000L
        // An absurd far-future value clamps to a 25h park at most.
        TranslateLogic.effectiveResetAt(now + 30L * 86_400_000L, now) shouldBe
            now + TranslateLogic.MAX_LIMIT_PARK_MS
        TranslateLogic.effectiveResetAt(Long.MAX_VALUE, now) shouldBe
            now + TranslateLogic.MAX_LIMIT_PARK_MS
        // Exactly midnight rolls to the following midnight.
        TranslateLogic.effectiveResetAt(0L, 86_400_000L) shouldBe 172_800_000L
    }

    @Test
    fun `slice segments cover tall pages with overlap`() {
        TranslateLogic.sliceSegments(3000) shouldBe listOf(0 to 3000)
        TranslateLogic.sliceSegments(3072) shouldBe listOf(0 to 3072)
        // Anything taller than one segment slices, even just above 3072
        // (and at the old 4096 single-segment ceiling).
        TranslateLogic.sliceSegments(3073) shouldBe listOf(0 to 3072, 2944 to 3073)
        TranslateLogic.sliceSegments(4096) shouldBe listOf(0 to 3072, 2944 to 4096)
        TranslateLogic.sliceSegments(4097) shouldBe listOf(0 to 3072, 2944 to 4097)
        TranslateLogic.sliceSegments(10_000) shouldBe listOf(
            0 to 3072,
            2944 to 6016,
            5888 to 8960,
            8832 to 10_000,
        )
        val segments = TranslateLogic.sliceSegments(25_000)
        segments.first().first shouldBe 0
        segments.last().second shouldBe 25_000
        segments.forEach { (top, bottom) ->
            ((bottom - top) <= 3072) shouldBe true
            (bottom > top) shouldBe true
        }
        segments.zipWithNext().forEach { (previous, next) ->
            // 128px overlap and no coverage gap between neighbours.
            (previous.second - next.first) shouldBe 128
        }
        TranslateLogic.sliceSegments(0) shouldBe emptyList()
    }

    @Test
    fun `language normalization and rtl detection`() {
        TranslateLogic.normalizeLang("ar-EG") shouldBe "ar"
        TranslateLogic.normalizeLang("in") shouldBe "id"
        TranslateLogic.normalizeLang("") shouldBe "en"
        TranslateLogic.isRtlLanguage("ar") shouldBe true
        TranslateLogic.isRtlLanguage("ur-PK") shouldBe true
        TranslateLogic.isRtlLanguage("fr") shouldBe false
    }

    @Test
    fun `box mapping expands and clamps to image bounds`() {
        // Centered box: 100..300 x, 200..400 y in a 1000x1000 image.
        val rect = TranslateLogic.mapBox(100, 200, 200, 200, 1000, 1000)
        // 18% total expansion = 18px per side on a 200px box.
        rect[0] shouldBe 82f
        rect[1] shouldBe 182f
        rect[2] shouldBe 318f
        rect[3] shouldBe 418f

        // Box touching the corner clamps instead of going negative.
        val corner = TranslateLogic.mapBox(0, 0, 100, 100, 800, 1200)
        corner[0] shouldBe 0f
        corner[1] shouldBe 0f
        corner[2] shouldBeLessThanOrEqual 800f
        corner[3] shouldBeLessThanOrEqual 1200f
    }

    @Test
    fun `font fit picks largest size that fits and floors instead of ellipsizing`() {
        // Height grows linearly with size: height = size * 2.
        val fitted = TranslateLogic.fitTextSize(
            minSize = 8f,
            maxSize = 40f,
            boxHeight = 50f,
            heightFor = { it * 2f },
        )
        fitted shouldBeLessThanOrEqual 25f
        (fitted > 24f) shouldBe true

        // Even the floor overflows: return the floor.
        TranslateLogic.fitTextSize(8f, 40f, 10f) { it * 2f } shouldBe 8f
        // Everything fits: return the max.
        TranslateLogic.fitTextSize(8f, 40f, 500f) { it * 2f } shouldBe 40f
    }

    @Test
    fun `context pairs come from earlier pages only, last 12 in order`() {
        val byIndex = mapOf(
            0 to listOf("a" to "1", "b" to "2"),
            2 to listOf("c" to "3"),
            5 to listOf("future" to "x"),
        )
        TranslateLogic.contextPairs(byIndex, beforeIndex = 3) shouldBe
            listOf("a" to "1", "b" to "2", "c" to "3")
        TranslateLogic.contextPairs(byIndex, beforeIndex = 0) shouldBe emptyList()

        val many = (0..20).associateWith { listOf("o$it" to "t$it") }
        val last = TranslateLogic.contextPairs(many, beforeIndex = 21)
        last.size shouldBe 12
        last.first() shouldBe ("o9" to "t9")
        last.last() shouldBe ("o20" to "t20")
    }

    @Test
    fun `ocr geometry merge unions matched boxes and leaves unmatched alone`() {
        val ocr = listOf(
            VerseOcrBlock(id = 1, x = 100, y = 100, w = 200, h = 80, text = "Hello"),
            VerseOcrBlock(id = 2, x = 500, y = 600, w = 150, h = 60, text = "World"),
        )
        val bubbles = listOf(
            // Vision box slightly offset from OCR box: union covers both.
            VerseTranslateBubble(
                id = 1,
                x = 90,
                y = 95,
                w = 220,
                h = 100,
                original = "",
                translation = "مرحبا",
            ),
            // No id: vision-only bubble (SFX/sign) keeps its box.
            VerseTranslateBubble(
                id = null,
                x = 10,
                y = 900,
                w = 80,
                h = 40,
                original = "BOOM",
                translation = "بووم",
                kind = "sfx",
            ),
            // Unknown id: unchanged.
            VerseTranslateBubble(id = 99, x = 1, y = 2, w = 3, h = 4, translation = "x"),
        )
        val merged = TranslateLogic.mergeOcrGeometry(bubbles, ocr)
        merged[0].x shouldBe 90
        merged[0].y shouldBe 95
        merged[0].w shouldBe 220
        merged[0].h shouldBe 100
        merged[0].original shouldBe "Hello"
        merged[1] shouldBe bubbles[1]
        merged[2] shouldBe bubbles[2]
        // No OCR at all: vision-only fallback is identity.
        TranslateLogic.mergeOcrGeometry(bubbles, emptyList()) shouldBe bubbles
    }

    @Test
    fun `eta from rolling average and formatting`() {
        TranslateLogic.etaSeconds(10, null) shouldBe null
        TranslateLogic.etaSeconds(0, 3.0) shouldBe 0L
        TranslateLogic.etaSeconds(10, 2.5) shouldBe 25L
        // Parallel pages divide the serial estimate by concurrency.
        TranslateLogic.etaSeconds(12, 3.0, concurrency = 3) shouldBe 12L
        TranslateLogic.etaSeconds(12, 3.0, concurrency = 1) shouldBe 36L
        TranslateLogic.etaSeconds(12, 3.0, concurrency = 0) shouldBe 36L
        TranslateLogic.formatEta(45) shouldBe "45s"
        TranslateLogic.formatEta(200) shouldBe "3m 20s"
        TranslateLogic.formatEta(3900) shouldBe "1h 5m"

        TranslateEtaTracker.seed(listOf(2.0, 4.0))
        TranslateEtaTracker.stats.value.avgSecondsPerPage shouldBe 3.0
        // Default concurrency is the tracker's effective parallelism (3):
        // 20 pages * 3s / 3 = 20s; serial would be 60s.
        TranslateEtaTracker.EFFECTIVE_CONCURRENCY shouldBe 3
        TranslateEtaTracker.stats.value.etaSeconds(20) shouldBe 20L
        TranslateEtaTracker.stats.value.etaSeconds(20, concurrency = 1) shouldBe 60L
    }

    @Test
    fun `registry and work keys separate language style and work`() {
        val base = TranslateLogic.registryKey(7L, 42L, "ar-EG", "formal")
        base shouldBe TranslateLogic.registryKey(7L, 42L, "ar", "formal")
        base shouldNotBe TranslateLogic.registryKey(7L, 42L, "ar", "dialect")
        base shouldNotBe TranslateLogic.registryKey(7L, 42L, "fr", "formal")
        base shouldNotBe TranslateLogic.registryKey(8L, 42L, "ar", "formal")
        base shouldNotBe TranslateLogic.registryKey(7L, 43L, "ar", "formal")
        TranslateLogic.workKey(99L, 7L) shouldBe "99/7"
    }

    @Test
    fun `offered languages are the top 16 audiences`() {
        TranslateLogic.offeredLanguages shouldBe listOf(
            "ar", "en", "es", "pt", "id", "fr", "ru", "de",
            "it", "tr", "vi", "th", "hi", "ja", "ko", "zh",
        )
    }

    @Test
    fun `job active states and remaining pages`() {
        val job = TranslateQueueManager.newJob(
            mangaId = 7L,
            sourceId = 99L,
            workTitle = "Work",
            coverUrl = null,
            chapterId = 42L,
            chapterName = "Chapter 1",
            chapterNumber = 1.0,
            chapterUrl = "/ch1",
            targetLang = "ar",
            style = "formal",
            sourceLang = "en",
        )
        job.isActive shouldBe true
        job.workKey shouldBe "99/7"
        job.copy(state = TranslateJobState.WAITING_LIMIT).isActive shouldBe true
        job.copy(state = TranslateJobState.DONE).isActive shouldBe false
        job.copy(state = TranslateJobState.FAILED).isActive shouldBe false
        job.copy(pagesDone = 30, pagesTotal = 80).remainingPages shouldBe 50
        job.copy(pagesDone = 90, pagesTotal = 80).remainingPages shouldBe 0
    }

    @Test
    fun `priority gate admits visible before normal before prefetch`() = runTest {
        val gate = TranslatePriorityGate(permits = 1)
        val order = mutableListOf<String>()
        val release = CompletableDeferred<Unit>()
        val holder = async {
            gate.withPermit(TranslatePriority.NORMAL, "holder") { release.await() }
        }
        runCurrent()
        // Enqueue in reverse priority order; admission must reorder.
        val prefetch = async {
            gate.withPermit(TranslatePriority.PREFETCH, "p") { order += "prefetch" }
        }
        val normal = async {
            gate.withPermit(TranslatePriority.NORMAL, "n") { order += "normal" }
        }
        val visible = async {
            gate.withPermit(TranslatePriority.VISIBLE, "v") { order += "visible" }
        }
        runCurrent()
        release.complete(Unit)
        advanceUntilIdle()
        holder.await()
        prefetch.await()
        normal.await()
        visible.await()
        order shouldBe listOf("visible", "normal", "prefetch")
    }

    @Test
    fun `priority gate promotion raises a waiting prefetch page`() = runTest {
        val gate = TranslatePriorityGate(permits = 1)
        val order = mutableListOf<String>()
        val release = CompletableDeferred<Unit>()
        val holder = async {
            gate.withPermit(TranslatePriority.NORMAL, "holder") { release.await() }
        }
        runCurrent()
        val prefetch = async {
            gate.withPermit(TranslatePriority.PREFETCH, "page") { order += "page" }
        }
        val normal = async {
            gate.withPermit(TranslatePriority.NORMAL, "queue") { order += "queue" }
        }
        runCurrent()
        // The user opened the prefetched page: it becomes visible work.
        gate.promote("page", TranslatePriority.VISIBLE)
        // Promotion never lowers.
        gate.promote("page", TranslatePriority.PREFETCH)
        release.complete(Unit)
        advanceUntilIdle()
        holder.await()
        prefetch.await()
        normal.await()
        order shouldBe listOf("page", "queue")
    }

    @Test
    fun `priority gate cancelled waiter does not leak the permit`() = runTest {
        val gate = TranslatePriorityGate(permits = 1)
        val order = mutableListOf<String>()
        val release = CompletableDeferred<Unit>()
        val holder = async {
            gate.withPermit(TranslatePriority.NORMAL, "holder") { release.await() }
        }
        runCurrent()
        val cancelled = async {
            gate.withPermit(TranslatePriority.VISIBLE, "gone") { order += "gone" }
        }
        val next = async {
            gate.withPermit(TranslatePriority.PREFETCH, "next") { order += "next" }
        }
        runCurrent()
        cancelled.cancel()
        release.complete(Unit)
        advanceUntilIdle()
        holder.await()
        next.await()
        order shouldBe listOf("next")
    }
}
