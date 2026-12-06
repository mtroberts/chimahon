package chimahon.novel.audiobook

import chimahon.novel.data.BookImporter
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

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

    @Test
    fun `a conflicting reimport preserves the original book and recording`(@TempDir root: File) {
        val book = File(root, "Novel").apply { mkdir() }
        File(book, "Novel.epub").writeText("original book")
        File(book, "voice.mp3").writeText("recording one")
        fun incoming(audio: String) = File(root, "extracted").apply {
            mkdir()
            File(this, "page.xhtml").writeText("<p>New text</p>")
            File(this, "voice.mp3").writeText(audio)
        }
        val epub = File(root, "replacement.epub").apply { writeText("replacement book") }
        assertThrows<IllegalStateException> { BookImporter.replaceLocalBook(book, incoming("recording two"), epub) }
        File(book, "Novel.epub").readText() shouldBe "original book"
        File(book, "voice.mp3").readText() shouldBe "recording one"
        BookImporter.replaceLocalBook(book, incoming("recording one"), epub)
        File(book, "Novel.epub").readText() shouldBe "replacement book"
        File(book, "voice.mp3").readText() shouldBe "recording one"
    }
}
