package chimahon.novel.audiobook

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class AudiobookFolderTest {
    @Test
    fun `discovers a sole pair even when the names differ`() {
        matchAudiobookFiles(listOf("book.epub", "Recording.M4B", "translation.SRT")) shouldBe
            ("Recording.M4B" to "translation.SRT")
    }

    @Test
    fun `uses a unique matching edition and leaves ambiguous editions for manual selection`() {
        val files = listOf("first.mp3", "second.mp3", "Second.srt")
        matchAudiobookFiles(files) shouldBe ("second.mp3" to "Second.srt")
        matchAudiobookFiles(files + "first.srt") shouldBe null
        matchAudiobookFiles(listOf("01.mp3", "02.mp3", "whole.srt")) shouldBe null
    }
}
