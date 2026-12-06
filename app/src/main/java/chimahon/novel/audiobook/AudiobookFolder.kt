package chimahon.novel.audiobook

import android.content.Context
import chimahon.novel.data.BookStorage
import chimahon.novel.source.LocalNovelFiles
import chimahon.novel.source.audioExtensions
import chimahon.novel.source.recoverOverwrites
import com.hippo.unifile.UniFile
import java.io.File

internal fun audiobookFolder(context: Context, key: String): UniFile? {
    if (key.isBlank() || key in setOf(".", "..") || File(key).name != key) return null
    val publicRoot = if (BookStorage.isSourceBook(key)) null else LocalNovelFiles.publicRootUni(context)
    val folder = publicRoot?.findFile(key)?.takeIf { it.isDirectory }
        ?: File(BookStorage.getBooksDirectory(context), key).takeIf { it.isDirectory }?.let(UniFile::fromFile)
    folder?.recoverOverwrites(context)
    return folder
}

internal fun matchAudiobookFiles(
    names: Collection<String>,
    previousAudio: String? = null,
    previousSrt: String? = null,
    bookName: String? = null,
    folderName: String? = null,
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
        ?: firstOrNull { it.stem() == bookStem } ?: firstOrNull { it.stem() == folderName?.lowercase() } ?: first()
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
        if (uri == null) return null
        if (survives && uri !in rejected && name != null) {
            uris[name] = uri
            return name
        }
        return files.firstOrNull { it.uri.toString() == uri }?.name?.also { uris[it] = uri }
            ?: name?.takeIf { it in uris }
    }
    val lastAudio = previous(state.audioUri, state.audioName, survivingAudio)
    val lastSrt = previous(state.srtUri, state.srtName, survivingSrt)
    val epub = LocalNovelFiles.sourceEpub(files)?.name
    val (audio, srt) = matchAudiobookFiles(uris.keys, lastAudio, lastSrt, epub, name) ?: return null
    return state.copy(audioUri = uris.getValue(audio), audioName = audio, srtUri = uris.getValue(srt), srtName = srt)
}
