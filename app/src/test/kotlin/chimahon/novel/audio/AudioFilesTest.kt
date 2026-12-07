package chimahon.novel.audio

import android.content.Context
import android.net.Uri
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class AudioFilesTest {
    @Test
    fun `book deletion invalidates stale readers and a reimport can save fresh state`(@TempDir dir: File): Unit = runBlocking {
        val context = mockk<Context>()
        every { context.applicationContext } returns context
        every { context.filesDir } returns dir
        val previous = AudioStore.open("book")
        AudioStore.open("book") shouldBe previous
        val state = AudioState(lineIndex = 12, readAlong = true)
        AudioStore.save(context, previous, state)
        AudioStore.save(context, AudioStore.open("other"), state)
        AudioStore.delete(context, setOf("book"))
        AudioStore.save(context, previous, state)
        AudioStore.load(context, "book") shouldBe AudioState()
        AudioStore.load(context, "other") shouldBe state

        val fresh = AudioState(lineIndex = 2)
        AudioStore.save(context, AudioStore.open("book"), fresh)
        AudioStore.save(context, previous, state)
        AudioStore.load(context, "book") shouldBe fresh
    }

    @Test
    fun `cancelling a replacement preserves both files and the saved cue on reopen`(@TempDir dir: File): Unit = runBlocking {
        val context = mockk<Context>(relaxed = true)
        every { context.applicationContext } returns context
        every { context.filesDir } returns dir
        val saved = AudioState(audioUri = "content://audio", srtUri = "content://original", lineIndex = 12)
        AudioStore.save(context, AudioStore.open("book"), saved)

        val controller = AudioController(context, "book", isLocalBook = true, scope = this)
        withTimeout(5000) {
            while (controller.state != saved) delay(5)
        }
        controller.changeFiles()
        val replacement = mockk<Uri>(relaxed = true)
        every { replacement.toString() } returns "content://replacement"
        controller.setSrt(replacement)
        controller.draft?.srtUri shouldBe "content://replacement"
        controller.cancelChanges()
        controller.release()

        AudioStore.load(context, "book") shouldBe saved
    }
}
