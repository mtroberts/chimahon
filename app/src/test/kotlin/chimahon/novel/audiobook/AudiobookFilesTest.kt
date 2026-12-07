package chimahon.novel.audiobook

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

class AudiobookFilesTest {
    @Test
    fun `book deletion invalidates stale readers and a reimport can save fresh state`(@TempDir dir: File): Unit = runBlocking {
        val context = mockk<Context>()
        every { context.applicationContext } returns context
        every { context.filesDir } returns dir
        val previous = AudiobookStore.open("book")
        AudiobookStore.open("book") shouldBe previous
        val state = AudiobookState(lineIndex = 12, readAlong = true)
        AudiobookStore.save(context, previous, state)
        AudiobookStore.save(context, AudiobookStore.open("other"), state)
        AudiobookStore.delete(context, setOf("book"))
        AudiobookStore.save(context, previous, state)
        AudiobookStore.load(context, "book") shouldBe AudiobookState()
        AudiobookStore.load(context, "other") shouldBe state

        val fresh = AudiobookState(lineIndex = 2)
        AudiobookStore.save(context, AudiobookStore.open("book"), fresh)
        AudiobookStore.save(context, previous, state)
        AudiobookStore.load(context, "book") shouldBe fresh
    }

    @Test
    fun `cancelling a replacement preserves both files and the saved cue on reopen`(@TempDir dir: File): Unit = runBlocking {
        val context = mockk<Context>(relaxed = true)
        every { context.applicationContext } returns context
        every { context.filesDir } returns dir
        val saved = AudiobookState(audioUri = "content://audio", srtUri = "content://original", lineIndex = 12)
        AudiobookStore.save(context, AudiobookStore.open("book"), saved)

        val controller = AudiobookController(context, "book", isLocalBook = true, scope = this)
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

        AudiobookStore.load(context, "book") shouldBe saved
    }
}
