package chimahon.novel.audiobook

import android.content.Context
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** How lines react when the dial lands on them. */
enum class PlayMode(val label: String, val description: String) {
    CONTINUOUS("Continuous", "Keep playing through the following cues."),
    ALL("Each cue", "Play the selected cue, then pause."),
    QUOTES("Dialogue", "Automatically play selected cues that start with a quotation mark."),
    MANUAL("Manual", "Browse silently. Press Play to hear the selected cue."),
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
    val positionMs: Long? = null,
)

object AudiobookStore {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun fileFor(context: Context, bookKey: String): File {
        val dir = File(context.filesDir, "audiobook").apply { mkdirs() }
        val safe = java.util.UUID.nameUUIDFromBytes(bookKey.toByteArray()).toString()
        return File(dir, "$safe.json")
    }

    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val pending = mutableMapOf<String, AudiobookState>()

    suspend fun load(context: Context, bookKey: String): AudiobookState = withContext(writer) {
        val file = fileFor(context, bookKey)
        if (!file.exists()) return@withContext AudiobookState()
        runCatching { json.decodeFromString<AudiobookState>(file.readText()) }
            .getOrDefault(AudiobookState())
    }

    @Synchronized
    fun save(context: Context, bookKey: String, state: AudiobookState) {
        val app = context.applicationContext
        if (pending.put(bookKey, state) != null) return
        writer.executor.execute {
            val latest = synchronized(this) { pending.remove(bookKey)!! }
            write(app, bookKey, latest)
        }
    }

    private fun write(context: Context, bookKey: String, state: AudiobookState) {
        runCatching {
            val file = fileFor(context, bookKey)
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(state))
            if (!tmp.renameTo(file)) {
                file.writeText(tmp.readText())
                tmp.delete()
            }
        }
    }
}
