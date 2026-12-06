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
    fun `matching editions then alphabetical names win regardless of listing order`() {
        val files = listOf("first.mp3", "second.mp3", "Second.srt")
        matchAudiobookFiles(files) shouldBe ("second.mp3" to "Second.srt")
        matchAudiobookFiles(files + "first.srt") shouldBe ("first.mp3" to "first.srt")
        matchAudiobookFiles(listOf("02.mp3", "01.mp3", "whole.srt")) shouldBe ("01.mp3" to "whole.srt")
    }

    @Test
    fun `last pair outranks the book name and missing selections recover independently`() {
        val files = listOf("A.m4b", "A.srt", "Book.mp3", "Book.srt", "Z.mp3", "Z.srt")
        matchAudiobookFiles(files, "Z.mp3", "A.srt", "Book.epub") shouldBe ("Z.mp3" to "A.srt")
        matchAudiobookFiles(files, "lost.mp3", "Z.srt", "Book.epub") shouldBe ("Z.mp3" to "Z.srt")
        matchAudiobookFiles(files, "A.m4b", "lost.srt", "Book.epub") shouldBe ("A.m4b" to "A.srt")
        matchAudiobookFiles(files, "lost.mp3", "lost.srt", "Book.epub") shouldBe ("Book.mp3" to "Book.srt")
        matchAudiobookFiles(listOf("book.epub", "A.srt")) shouldBe null
    }
}
