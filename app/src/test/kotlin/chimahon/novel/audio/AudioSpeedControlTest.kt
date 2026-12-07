package chimahon.novel.audio

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class AudioSpeedControlTest {
    @Test
    fun `custom presets retain valid removable speeds in playback order`() {
        val saved = setOf("300", "50", "105", "100", "0105", "30", "305", "invalid")

        customSpeedPercents(saved) shouldBe listOf(50, 105, 300)
    }

    @Test
    fun `restored presets respect the limit regardless of storage order`() {
        val saved = (55..120 step 5).reversed().map { it.toString() }.toSet()

        customSpeedPercents(saved) shouldBe listOf(55, 60, 65, 70, 80, 85, 90, 95)
    }
}
