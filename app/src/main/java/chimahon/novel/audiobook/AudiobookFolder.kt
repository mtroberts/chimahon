package chimahon.novel.audiobook

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import chimahon.novel.data.BookStorage
import chimahon.novel.source.LocalNovelFiles
import com.hippo.unifile.UniFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream

private val audioExtensions = setOf("audio", "mp3", "m4b", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac", "mp4", "webm", "amr", "3gp")

internal fun isAudiobookFile(name: String?): Boolean {
    val extension = name?.substringAfterLast('.', "")?.lowercase()
    return extension != null && (extension == "srt" || extension in audioExtensions)
}

private val abandonedCopyName = Regex("""\.chimahon-audio-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\.part""")
private const val STAGING_RETENTION_MS = 24 * 60 * 60 * 1000L

internal fun audiobookFolder(context: Context, key: String): UniFile? {
    if (key.isBlank() || key in setOf(".", "..") || File(key).name != key) return null
    val folder = LocalNovelFiles.publicRootUni(context)?.findFile(key)?.takeIf { it.isDirectory }
        ?: File(BookStorage.getBooksDirectory(context), key).takeIf { it.isDirectory }?.let(UniFile::fromFile)
    // A process kill can interrupt a large copy before its finally block runs.
    val cutoff = System.currentTimeMillis() - STAGING_RETENTION_MS
    folder?.listFiles()?.filter {
        it.isFile && abandonedCopyName.matches(it.name.orEmpty()) && it.lastModified() in 1 until cutoff
    }?.forEach { runCatching { it.delete() } }
    return folder
}

internal fun matchAudiobookFiles(
    names: Collection<String>,
    previousAudio: String? = null,
    previousSrt: String? = null,
    bookName: String? = null,
): Pair<String, String>? {
    fun String.stem() = substringBeforeLast('.').lowercase()
    val sorted = names.sortedWith(compareBy<String> { it.lowercase() }.thenBy { it })
    val audio = sorted.filter { it == previousAudio || it.substringAfterLast('.', "").lowercase() in audioExtensions }
    val subtitles = sorted.filter { it == previousSrt || it.endsWith(".srt", true) }
    if (audio.isEmpty() || subtitles.isEmpty()) return null

    val lastAudio = previousAudio?.takeIf { it in audio }
    val lastSrt = previousSrt?.takeIf { it in subtitles }
    val bookStem = bookName?.stem()
    fun List<String>.preferred(stem: String?) = firstOrNull { it.stem() == stem }
        ?: firstOrNull { it.stem() == bookStem } ?: first()
    if (lastAudio != null) return lastAudio to (lastSrt ?: subtitles.preferred(lastAudio.stem()))
    if (lastSrt != null) return audio.preferred(lastSrt.stem()) to lastSrt

    val subtitleStems = subtitles.mapTo(mutableSetOf()) { it.stem() }
    val matched = audio.filter { it.stem() in subtitleStems }
    val track = matched.ifEmpty { audio }.preferred(bookStem)
    return track to subtitles.preferred(track.stem())
}

internal fun UniFile.discover(
    state: AudiobookState,
    survivingAudio: Boolean = false,
    survivingSrt: Boolean = false,
    rejected: Set<String> = emptySet(),
): AudiobookState? {
    val files = listFiles().orEmpty().filter { it.isFile && it.uri.toString() !in rejected }
    val uris = files.sortedByDescending { it.uri.toString() }.mapNotNull { file -> file.name?.let { it to file.uri.toString() } }.toMap().toMutableMap()
    fun previous(uri: String?, name: String?, survives: Boolean): String? {
        if (uri == null || uri in rejected) return null
        if (survives && name != null) {
            uris[name] = uri
            return name
        }
        return files.firstOrNull { it.uri.toString() == uri }?.name?.also { uris[it] = uri }
    }
    val lastAudio = previous(state.audioUri, state.audioName, survivingAudio)
    val lastSrt = previous(state.srtUri, state.srtName, survivingSrt)
    val epub = files.filter { it.name?.endsWith(".epub", true) == true }.sortedBy { it.name }.maxByOrNull { it.length() }?.name
    val (audio, srt) = matchAudiobookFiles(uris.keys, lastAudio, lastSrt, epub) ?: return null
    return state.copy(audioUri = uris.getValue(audio), audioName = audio, srtUri = uris.getValue(srt), srtName = srt)
}

/** Compares across provider-specific read sizes without loading a whole recording into memory. */
internal fun sameAudiobookContent(first: InputStream, second: InputStream, checkActive: () -> Unit = {}): Boolean {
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

internal suspend fun UniFile.copySelection(context: Context, state: AudiobookState, created: MutableList<UniFile>): AudiobookState {
    val files = listFiles().orEmpty()
    val pendingRenames = mutableListOf<() -> Unit>()
    suspend fun copy(source: String, displayName: String?, fallback: String): UniFile {
        val uri = Uri.parse(source)
        // The picker and a tree listing may use different URIs for the same document.
        val documentId = if (DocumentsContract.isDocumentUri(context, uri)) DocumentsContract.getDocumentId(uri) else null
        files.firstOrNull {
            it.uri == uri || (
                documentId != null && uri.authority == it.uri.authority &&
                    DocumentsContract.isDocumentUri(context, it.uri) && DocumentsContract.getDocumentId(it.uri) == documentId
                )
        }?.let { return it }
        val subtitle = fallback.endsWith(".srt")
        val original = displayName ?: fallback
        val base = BookStorage.sanitizeFileName(original.substringBeforeLast('.'))
        val extension = if (subtitle) {
            "srt"
        } else {
            original.substringAfterLast('.', "").lowercase()
                .takeIf { it in audioExtensions } ?: "audio"
        }
        val job = currentCoroutineContext()
        val existing = files.firstOrNull { it.isFile && it.name.equals("$base.$extension", true) }
        if (existing != null) {
            val same = context.contentResolver.openInputStream(uri)?.use { source ->
                existing.openInputStream().use { local -> sameAudiobookContent(source, local) { job.ensureActive() } }
            }
            if (same == true) return existing
        }
        val output = createFile(".chimahon-audio-${java.util.UUID.randomUUID()}.part") ?: error("Could not stage $original")
        created += output
        context.contentResolver.openInputStream(uri)?.use { input ->
            output.openOutputStream().use { stream ->
                val buffer = ByteArray(64 * 1024)
                var size = 0L
                while (true) {
                    job.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (subtitle) {
                        size += count
                        require(size <= SrtParser.MAX_BYTES) { "Subtitle file exceeds 4 MiB" }
                    }
                    stream.write(buffer, 0, count)
                }
            }
        } ?: error("Could not read $original")
        // Both streams must finish before either new file becomes visible to discovery.
        pendingRenames += {
            var counter = 0
            while (true) {
                val name = if (counter == 0) "$base.$extension" else "$base ($counter).$extension"
                counter++
                if (findFile(name) != null) continue
                val reservation = if (this.uri.scheme == "file") File(checkNotNull(this.uri.path), name) else null
                if (reservation != null && !reservation.createNewFile()) continue
                try {
                    check(output.renameTo(name)) { "Could not save $name" }
                } catch (e: Exception) {
                    reservation?.delete()
                    throw e
                }
                break
            }
        }
        return output
    }
    val srt = copy(checkNotNull(state.srtUri), state.srtName, "Audiobook.srt")
    val audio = copy(checkNotNull(state.audioUri), state.audioName, "Audiobook.audio")
    pendingRenames.forEach { it() }
    return state.copy(audioUri = audio.uri.toString(), audioName = audio.name, srtUri = srt.uri.toString(), srtName = srt.name)
}
