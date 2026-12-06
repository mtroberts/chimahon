package chimahon.novel.audiobook

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import chimahon.novel.data.BookStorage
import chimahon.novel.source.LocalNovelFiles
import com.hippo.unifile.UniFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

private val audioExtensions = setOf("audio", "mp3", "m4b", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac", "mp4", "webm", "amr", "3gp")

internal fun isAudiobookFile(name: String?): Boolean {
    val extension = name?.substringAfterLast('.', "")?.lowercase()
    return extension != null && (extension == "srt" || extension in audioExtensions)
}

internal fun audiobookFolder(context: Context, key: String): UniFile? {
    if (key.isBlank() || key in setOf(".", "..") || File(key).name != key) return null
    return LocalNovelFiles.publicRootUni(context)?.findFile(key)?.takeIf { it.isDirectory }
        ?: File(BookStorage.getBooksDirectory(context), key).takeIf { it.isDirectory }?.let(UniFile::fromFile)
}

internal fun matchAudiobookFiles(names: List<String>): Pair<String, String>? {
    val audio = names.filter { it.substringAfterLast('.', "").lowercase() in audioExtensions }
    val subtitles = names.filter { it.endsWith(".srt", true) }
    if (audio.size == 1 && subtitles.size == 1) return audio.single() to subtitles.single()
    val byStem = subtitles.groupBy { it.substringBeforeLast('.').lowercase() }
    return audio.mapNotNull { track ->
        byStem[track.substringBeforeLast('.').lowercase()]?.singleOrNull()?.let { track to it }
    }.singleOrNull()
}

internal fun UniFile.discover(state: AudiobookState): AudiobookState? {
    val files = listFiles().orEmpty().filter { it.isFile }.associateBy { it.name }
    val (audio, srt) = matchAudiobookFiles(files.keys.filterNotNull()) ?: return null
    return state.copy(
        audioUri = files.getValue(audio).uri.toString(),
        audioName = audio,
        srtUri = files.getValue(srt).uri.toString(),
        srtName = srt,
    )
}

internal suspend fun UniFile.copySelection(context: Context, state: AudiobookState, created: MutableList<UniFile>): AudiobookState {
    val files = listFiles().orEmpty()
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
        var destination = "$base.$extension"
        var counter = 1
        while (findFile(destination) != null) {
            destination = "$base (${counter++}).$extension"
        }
        val output = createFile(".audiobook-${java.util.UUID.randomUUID()}.part") ?: error("Could not create $destination")
        created += output
        val job = currentCoroutineContext()
        context.contentResolver.openInputStream(uri)?.use { input ->
            output.openOutputStream()?.use { stream ->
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
            } ?: error("Could not write $destination")
        } ?: error("Could not read $original")
        check(output.renameTo(destination)) { "Could not save $destination" }
        return output
    }
    val srt = copy(checkNotNull(state.srtUri), state.srtName, "Audiobook.srt")
    val audio = copy(checkNotNull(state.audioUri), state.audioName, "Audiobook.audio")
    return state.copy(audioUri = audio.uri.toString(), audioName = audio.name, srtUri = srt.uri.toString(), srtName = srt.name)
}
