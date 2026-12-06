package eu.kanade.tachiyomi.ui.player.mining

import eu.kanade.tachiyomi.ui.player.settings.SubtitlePreferences
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test

class SentenceAudioArgumentsTest {
    @Test
    fun `subtitle exports share configured padding and preserve invalid cues`() {
        val prefs = mockk<SubtitlePreferences>()
        every { prefs.subtitleAudioPaddingBeforeMillis().get() } returns 750
        every { prefs.subtitleAudioPaddingAfterMillis().get() } returns 250
        val cue = SentenceAudioCaptureRequest(null, 3.0, 4.0)
        cue.withSubtitlePadding(prefs) shouldBe cue.copy(startSeconds = 2.25, endSeconds = 4.25)
        cue.copy(startSeconds = 0.1).withSubtitlePadding(prefs).startSeconds shouldBe 0.0
        val invalid = cue.copy(endSeconds = 2.0)
        invalid.withSubtitlePadding(prefs) shouldBe invalid
    }

    @Test
    fun `local audiobook names never enable HLS and cards use stereo ADTS`() {
        val path = "/novels/series.m3u8/voice.mp3"
        val input = SentenceAudioInputSpec(path, SentenceAudioInputKind.LOCAL_FILE, emptyList(), origin = SentenceAudioInputOrigin.AUDIOBOOK)
        val args = SentenceAudioFfmpegArguments.sentenceAudio(input, path, 0.0, 1.0, "clip.aac").toList()
        ("-allowed_extensions" in args) shouldBe false
        args.windowed(4).contains(listOf("-ac", "2", "-f", "adts")) shouldBe true
    }
}
