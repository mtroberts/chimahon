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
    fun `cancelling a replacement preserves both files and the saved cue on reopen`(@TempDir dir: File): Unit = runBlocking {
        val context = mockk<Context>(relaxed = true)
        every { context.applicationContext } returns context
        every { context.filesDir } returns dir
        val saved = AudiobookState(audioUri = "content://audio", srtUri = "content://original", lineIndex = 12)
        AudiobookStore.save(context, "book", saved)

        val controller = AudiobookController(context, "book", this)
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
