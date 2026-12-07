package chimahon.novel.audiobook

import android.content.Context
import androidx.core.util.AtomicFile
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.WeakHashMap

/** How lines react when the dial lands on them. */
enum class PlayMode(val label: String, val description: String) {
    CONTINUOUS("Continuous", "Keep playing through the following lines."),
    ALL("Each line", "Play the selected line, then pause."),
    MANUAL("Manual", "Browse silently. Press Play to hear the selected line."),
}

/** Everything remembered about a book's audiobook. Stored as one small JSON file. */
@Serializable
data class AudiobookState(
    val audioUri: String? = null,
    val srtUri: String? = null,
    val audioName: String? = null,
    val srtName: String? = null,
    val lineIndex: Int = 0,
    val mode: String = PlayMode.CONTINUOUS.name,
    val speed: Float = 1f,
    val readAlong: Boolean = false,
    val optionsExpanded: Boolean = false,
    val positionMs: Long? = null,
)

object AudiobookStore {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun fileFor(context: Context, bookKey: String): File {
        val dir = File(context.filesDir, "audiobook")
        val safe = java.util.UUID.nameUUIDFromBytes(bookKey.toByteArray()).toString()
        return File(dir, "$safe.json")
    }

    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    // Deleting a book invalidates its open readers, including late saves from release().
    internal class Session(val bookKey: String)
    private val pending = WeakHashMap<Session, AudiobookState?>()

    @Synchronized
    internal fun open(bookKey: String): Session =
        pending.keys.firstOrNull { it.bookKey == bookKey } ?: Session(bookKey).also { pending[it] = null }

    suspend fun load(context: Context, bookKey: String, defaultSpeed: Float = 1f): AudiobookState = withContext(writer) {
        val file = fileFor(context, bookKey)
        runCatching { json.decodeFromString<AudiobookState>(AtomicFile(file).readFully().decodeToString()) }
            .getOrElse { AudiobookState(speed = defaultSpeed) }
            .let { if (it.mode == "QUOTES") it.copy(mode = PlayMode.MANUAL.name) else it }
    }

    @Synchronized
    internal fun save(context: Context, session: Session, state: AudiobookState) {
        if (session !in pending) return
        val app = context.applicationContext
        if (pending.put(session, state) != null) return
        writer.executor.execute {
            val latest = synchronized(this) {
                pending[session]?.also { pending[session] = null }
            } ?: return@execute
            write(app, session.bookKey, latest)
        }
    }

    suspend fun delete(context: Context, bookKeys: Set<String>) {
        if (bookKeys.isEmpty()) return
        withContext(writer + NonCancellable) {
            synchronized(this@AudiobookStore) { pending.keys.removeAll { it.bookKey in bookKeys } }
            for (key in bookKeys) AtomicFile(fileFor(context, key)).delete()
        }
    }

    private fun write(context: Context, bookKey: String, state: AudiobookState) {
        runCatching {
            val bytes = json.encodeToString(state).encodeToByteArray()
            val file = AtomicFile(fileFor(context, bookKey))
            val stream = file.startWrite()
            try {
                stream.write(bytes)
                file.finishWrite(stream)
            } catch (error: Throwable) {
                file.failWrite(stream)
                throw error
            }
        }
    }
}
