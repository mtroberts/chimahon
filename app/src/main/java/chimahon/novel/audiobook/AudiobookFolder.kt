package chimahon.novel.audiobook

import android.content.Context
import android.net.Uri
import chimahon.novel.data.BookStorage
import chimahon.novel.source.LocalNovelFiles
import com.hippo.unifile.UniFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

internal val audioExtensions = setOf("mp3", "m4b", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac", "mp4", "webm", "amr", "3gp")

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
    val pairs = audio.mapNotNull { track ->
        subtitles.singleOrNull { it.substringBeforeLast('.').equals(track.substringBeforeLast('.'), true) }
            ?.let { track to it }
    }
    return pairs.singleOrNull()
}

internal fun UniFile.discover(state: AudiobookState): AudiobookState? {
    val files = listFiles().orEmpty().filter { it.isFile }.associateBy { it.name }
    val (audio, srt) = matchAudiobookFiles(files.keys.filterNotNull()) ?: return null
    return state.copy(audioUri = files.getValue(audio).uri.toString(), audioName = audio, srtUri = files.getValue(srt).uri.toString(), srtName = srt)
}

internal suspend fun UniFile.copySelection(context: Context, state: AudiobookState, created: MutableList<UniFile>): AudiobookState {
    val files = listFiles().orEmpty()
    suspend fun copy(source: String, displayName: String?, fallback: String): UniFile {
        val uri = Uri.parse(source)
        files.firstOrNull { it.uri == uri }?.let { return it }
        val name = BookStorage.sanitizeFileName(displayName ?: fallback)
        val extension = name.substringAfterLast('.', "")
        val base = name.substringBeforeLast('.')
        var destination = name
        var counter = 1
        while (findFile(destination) != null) {
            destination = "$base (${counter++})" + if (extension.isEmpty()) "" else ".$extension"
        }
        val output = createFile(destination) ?: error("Could not create $destination")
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
                    if (fallback.endsWith(".srt")) {
                        size += count
                        require(size <= SrtParser.MAX_BYTES) { "Subtitle file exceeds 4 MiB" }
                    }
                    stream.write(buffer, 0, count)
                }
            } ?: error("Could not write $destination")
        } ?: error("Could not read $name")
        return output
    }
    val audio = copy(checkNotNull(state.audioUri), state.audioName, "Audiobook.mp3")
    val srt = copy(checkNotNull(state.srtUri), state.srtName, "Audiobook.srt")
    return state.copy(audioUri = audio.uri.toString(), audioName = audio.name, srtUri = srt.uri.toString(), srtName = srt.name)
}
