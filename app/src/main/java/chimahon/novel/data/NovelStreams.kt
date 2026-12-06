package chimahon.novel.data

import com.hippo.unifile.UniFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream

internal suspend fun InputStream.readLimited(limit: Int, overflowMessage: String): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = read(buffer)
        if (count < 0) return output.toByteArray()
        require(count <= limit - output.size()) { overflowMessage }
        output.write(buffer, 0, count)
    }
}

/** Compares across provider-specific read sizes without loading a whole recording into memory. */
internal fun sameContent(first: InputStream, second: InputStream, checkActive: () -> Unit = {}): Boolean {
    val other = DataInputStream(second)
    val left = ByteArray(64 * 1024)
    val right = ByteArray(left.size)
    while (true) {
        checkActive()
        val count = first.read(left)
        if (count < 0) return other.read() == -1
        try {
            other.readFully(right, 0, count)
        } catch (_: EOFException) {
            return false
        }
        for (i in 0 until count) if (left[i] != right[i]) return false
    }
}

internal fun File.writeVerifiedTo(document: UniFile) {
    inputStream().use { input -> document.openOutputStream().use { output -> input.copyTo(output) } }
    val complete = inputStream().use { input -> document.openInputStream().use { sameContent(input, it) } }
    check(complete) { "Incomplete EPUB copy" }
}
