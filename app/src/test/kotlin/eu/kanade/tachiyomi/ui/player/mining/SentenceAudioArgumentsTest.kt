package eu.kanade.tachiyomi.ui.player.mining

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class SentenceAudioArgumentsTest {
    @Test
    fun `local audiobook names never enable HLS and cards use stereo ADTS`() {
        val path = "/novels/series.m3u8/voice.mp3"
        val input = SentenceAudioInputSpec(path, SentenceAudioInputKind.LOCAL_FILE, emptyList(), origin = SentenceAudioInputOrigin.AUDIOBOOK)
        val args = SentenceAudioFfmpegArguments.sentenceAudio(input, path, 0.0, 1.0, "clip.aac").toList()
        ("-allowed_extensions" in args) shouldBe false
        args.windowed(4).contains(listOf("-ac", "2", "-f", "adts")) shouldBe true
    }
}
