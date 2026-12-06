package chimahon.novel.audiobook

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import chimahon.novel.data.BookStorage
import chimahon.novel.data.sameContent
import chimahon.novel.source.isAudiobookFile
import com.hippo.unifile.UniFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.security.MessageDigest
import java.util.UUID

internal data class AudiobookConflict(val name: String, val subtitle: Boolean, val uri: Uri, val digest: String)

private suspend fun UniFile.contentDigest(): String {
    val job = currentCoroutineContext()
    val digest = MessageDigest.getInstance("SHA-256")
    openInputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            job.ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return java.util.Base64.getEncoder().encodeToString(digest.digest())
}

internal class ConfirmAudiobookOverwrite(val files: List<AudiobookConflict>) : Exception()

private data class CopyTarget(
    val source: Uri,
    val base: String,
    val extension: String,
    val subtitle: Boolean,
    val sameFile: UniFile?,
    val existing: UniFile?,
) {
    suspend fun conflict(): AudiobookConflict? {
        val file = existing ?: return null
        if (sameFile != null) return null
        return AudiobookConflict(checkNotNull(file.name), subtitle, file.uri, file.contentDigest())
    }
}

internal class AudiobookCopy {
    val created = mutableListOf<UniFile>()
    private val backups = mutableListOf<Pair<UniFile, String>>()
    private val id = UUID.randomUUID()
    private var folder: UniFile? = null
    private var marker: UniFile? = null
    var committed = false
        private set

    fun commit() {
        if (backups.isNotEmpty()) {
            marker = checkNotNull(folder?.createFile(".chimahon-audio-$id.commit"))
        }
        committed = true
    }

    fun backUp(directory: UniFile, file: UniFile, name: String) {
        folder = directory
        check(file.renameTo(".$name.$id.backup")) { "Could not preserve $name" }
        backups += file to name
    }

    fun finish() {
        if (!committed) created.forEach { runCatching { it.delete() } }
        val cleaned = backups.map { (file, name) ->
            runCatching { if (committed) file.delete() else file.renameTo(name) }.getOrDefault(false)
        }
        if (cleaned.all { it }) marker?.delete()
    }
}

internal suspend fun UniFile.copySelection(
    context: Context,
    state: AudiobookState,
    transaction: AudiobookCopy,
    decisions: Map<AudiobookConflict, Boolean>?,
): AudiobookState {
    val files = listFiles().orEmpty()
    val pendingRenames = mutableListOf<suspend () -> Unit>()
    fun target(source: String, displayName: String?, subtitle: Boolean): CopyTarget {
        val uri = Uri.parse(source)
        val original = displayName ?: if (subtitle) "Audiobook.srt" else "Audiobook.audio"
        val base = BookStorage.sanitizeFileName(original.substringBeforeLast('.'))
        val extension = if (subtitle) {
            "srt"
        } else {
            original.substringAfterLast('.', "").lowercase()
                .takeIf { isAudiobookFile("file.$it") && it != "srt" } ?: "audio"
        }
        val documentId = if (DocumentsContract.isDocumentUri(context, uri)) DocumentsContract.getDocumentId(uri) else null
        val same = files.firstOrNull {
            it.uri == uri || (
                documentId != null && it.uri.authority == uri.authority &&
                    DocumentsContract.isDocumentUri(context, it.uri) && DocumentsContract.getDocumentId(it.uri) == documentId
                )
        }
        val existing = files.firstOrNull { it.isFile && it.name.equals("$base.$extension", true) }
        return CopyTarget(uri, base, extension, subtitle, same, existing)
    }
    val audioTarget = target(checkNotNull(state.audioUri), state.audioName, false)
    val srtTarget = target(checkNotNull(state.srtUri), state.srtName, true)
    val conflicts = listOfNotNull(audioTarget.conflict(), srtTarget.conflict())
    if (conflicts.any { decisions?.containsKey(it) != true }) throw ConfirmAudiobookOverwrite(conflicts)

    suspend fun copy(target: CopyTarget): UniFile {
        val (uri, base, extension, subtitle, sameFile, existing) = target
        if (sameFile != null) return sameFile
        val conflict = conflicts.firstOrNull { it.subtitle == subtitle }
        val job = currentCoroutineContext()
        if (existing != null) {
            val same = context.contentResolver.openInputStream(uri)?.use { source ->
                existing.openInputStream().use { local -> sameContent(source, local) { job.ensureActive() } }
            }
            if (same == true) return existing
        }
        val output = createFile(".chimahon-audio-${java.util.UUID.randomUUID()}.part") ?: error("Could not stage $base.$extension")
        transaction.created += output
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
        } ?: error("Could not read $base.$extension")
        // Both streams must finish before either new file becomes visible to discovery.
        pendingRenames += rename@{
            if (conflict != null && decisions?.get(conflict) == true) {
                val current = findFile(conflict.name)
                check(current != null && current.uri == conflict.uri && current.contentDigest() == conflict.digest) { "${conflict.name} changed. Please select the files again." }
                transaction.backUp(this, current, conflict.name)
                check(output.renameTo(conflict.name)) { "Could not replace ${conflict.name}" }
                return@rename
            }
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
    val srt = copy(srtTarget)
    val audio = copy(audioTarget)
    pendingRenames.forEach { it() }
    return state.copy(audioUri = audio.uri.toString(), audioName = audio.name, srtUri = srt.uri.toString(), srtName = srt.name)
}
