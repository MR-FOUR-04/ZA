package tachiyomi.domain.items.episode.service

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

@Execution(ExecutionMode.CONCURRENT)
class EpisodeRecognitionTest {

    @Test
    fun `Arabic marker with Arabic-Indic digits`() {
        EpisodeRecognition.parseEpisodeNumber("Solo Leveling", "Solo Leveling الحلقة ١٢") shouldBe 12.0
    }

    @Test
    fun `Arabic marker wins over year`() {
        EpisodeRecognition.parseEpisodeNumber("Anime", "Anime 2025 - حلقة 7") shouldBe 7.0
    }

    @Test
    fun `Eastern Arabic digits without marker`() {
        EpisodeRecognition.parseEpisodeNumber("Anime", "Anime ۰۵") shouldBe 5.0
    }

    @Test
    fun `Season episode pattern still works`() {
        EpisodeRecognition.parseEpisodeNumber(
            "Kaguya-sama wa Kokurasetai",
            "[flugel] Kaguya-sama wa Kokurasetai - S01E01v2 (BD 1080p HEVC)",
        ) shouldBe 1.0
    }

    @Test
    fun `Explicit episode marker wins over year`() {
        EpisodeRecognition.parseEpisodeNumber("Anime", "Anime (2024) Episode 3") shouldBe 3.0
    }
}
