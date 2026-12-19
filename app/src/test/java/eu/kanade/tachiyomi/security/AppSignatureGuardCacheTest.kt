package eu.kanade.tachiyomi.security

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class AppSignatureGuardCacheTest {

    @Test
    fun `inconclusive is recomputed on the next call`() {
        val cache = SignatureStatusCache()
        var computations = 0
        val compute = {
            computations++
            AppSignatureGuard.Status.INCONCLUSIVE
        }
        cache.get(compute) shouldBe AppSignatureGuard.Status.INCONCLUSIVE
        cache.get(compute) shouldBe AppSignatureGuard.Status.INCONCLUSIVE
        computations shouldBe 2
    }

    @Test
    fun `match is cached once computed`() {
        val cache = SignatureStatusCache()
        val results = ArrayDeque(
            listOf(
                AppSignatureGuard.Status.INCONCLUSIVE,
                AppSignatureGuard.Status.MATCH,
            ),
        )
        var computations = 0
        val compute = {
            computations++
            results.removeFirst()
        }
        cache.get(compute) shouldBe AppSignatureGuard.Status.INCONCLUSIVE
        cache.get(compute) shouldBe AppSignatureGuard.Status.MATCH
        cache.get(compute) shouldBe AppSignatureGuard.Status.MATCH
        computations shouldBe 2
    }

    @Test
    fun `mismatch is cached immediately`() {
        val cache = SignatureStatusCache()
        var computations = 0
        val compute = {
            computations++
            AppSignatureGuard.Status.MISMATCH
        }
        cache.get(compute) shouldBe AppSignatureGuard.Status.MISMATCH
        cache.get(compute) shouldBe AppSignatureGuard.Status.MISMATCH
        computations shouldBe 1
    }
}
