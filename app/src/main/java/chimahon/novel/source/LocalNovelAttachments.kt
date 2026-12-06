package chimahon.novel.source

import com.hippo.unifile.UniFile

internal val audioExtensions = setOf("audio", "mp3", "m4b", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac", "mp4", "webm", "amr", "3gp")

internal fun isAudiobookFile(name: String?): Boolean {
    val extension = name?.substringAfterLast('.', "")?.lowercase()
    return extension != null && (extension == "srt" || extension in audioExtensions)
}

private val abandonedCopyName = Regex("""\.chimahon-audio-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\.part""")
private const val STAGING_RETENTION_MS = 24 * 60 * 60 * 1000L

private const val TRANSACTION_ID = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"
private val backupName = Regex("""\.(.+)\.($TRANSACTION_ID)\.backup""")
private val commitName = Regex("""\.chimahon-audio-($TRANSACTION_ID)\.commit""")

// A committed pair keeps its replacements. An interrupted overwrite restores its originals.
internal fun UniFile.recoverOverwrites() {
    val files = checkNotNull(listFiles()) { "Could not inspect novel files for interrupted overwrites" }
    val markers = files.mapNotNull { file ->
        commitName.matchEntire(file.name.orEmpty())?.let { it.groupValues[1] to file }
    }.toMap()
    for (file in files) {
        val match = backupName.matchEntire(file.name.orEmpty()) ?: continue
        val (name, id) = match.destructured
        if (!isAudiobookFile(name) || !file.isFile) continue
        if (id in markers) {
            check(file.delete()) { "Could not clean up the backup of $name" }
        } else {
            findFile(name)?.let { check(it.delete()) { "Could not restore $name" } }
            check(file.renameTo(name)) { "Could not restore $name" }
        }
    }
    markers.values.forEach { it.delete() }
    // A process kill can interrupt a large copy before its finally block runs.
    val cutoff = System.currentTimeMillis() - STAGING_RETENTION_MS
    files.filter {
        it.isFile && abandonedCopyName.matches(it.name.orEmpty()) && it.lastModified() in 1 until cutoff
    }.forEach { runCatching { it.delete() } }
}
