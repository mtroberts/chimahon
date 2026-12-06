package chimahon.novel.audiobook

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chimahon.anki.AnkiSentenceAudioFailure
import chimahon.anki.AnkiSentenceAudioPreparation
import chimahon.anki.AnkiSentenceAudioSource
import chimahon.anki.LazyAnkiSentenceAudioProvider
import com.arthenica.ffmpegkit.FFmpegKitConfig
import eu.kanade.tachiyomi.ui.player.mining.FfmpegCommandResult
import eu.kanade.tachiyomi.ui.player.mining.FfmpegRunner
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Holds everything the audiobook dial needs: subtitle lines, the audio player,
 * the active line, and the per-book saved state.
 *
 * The dial drives the audio, never the other way around: the audio plays one line
 * (seek to its start, pause at its end) and then waits for the user to move.
 *
 * Must be created and used on the main thread ([scope] should be a main-thread scope,
 * e.g. the one from rememberCoroutineScope()).
 */
class AudiobookController(
    private val context: Context,
    private val bookKey: String,
    private val scope: CoroutineScope,
) {
    var state by mutableStateOf(AudiobookState())
        private set
    var lines by mutableStateOf<List<SrtLine>>(emptyList())
        private set
    var activeIndex by mutableIntStateOf(0)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var ready by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    val mode: PlayMode
        get() = runCatching { PlayMode.valueOf(state.mode) }.getOrDefault(PlayMode.ALL)

    val hasFiles: Boolean
        get() = state.audioUri != null && state.srtUri != null

    private var player: MediaPlayer? = null
    private var loadJob: Job? = null
    private var pollJob: Job? = null
    private var watchdogJob: Job? = null
    private var currentEndMs = 0L
    private var pendingPlay = false
    private var seeking = false
    private var appliedSpeed = 1f

    init {
        state = AudiobookStore.load(context, bookKey)
        activeIndex = state.lineIndex.coerceAtLeast(0)
        if (hasFiles) load()
    }

    // ---------------------------------------------------------------- files

    fun setAudio(uri: Uri) {
        keepAccess(uri)
        state = state.copy(audioUri = uri.toString(), audioName = displayName(uri))
        persist()
        if (hasFiles) load()
    }

    fun setSrt(uri: Uri) {
        keepAccess(uri)
        val changed = state.srtUri != uri.toString()
        state = state.copy(
            srtUri = uri.toString(),
            srtName = displayName(uri),
            lineIndex = if (changed) 0 else state.lineIndex,
        )
        if (changed) activeIndex = 0
        persist()
        if (hasFiles) load()
    }

    /** Back to the file picker (keeps nothing playing). */
    fun changeFiles() {
        loadJob?.cancel()
        pause()
        releasePlayer()
        ready = false
        error = null
        lines = emptyList()
        state = state.copy(audioUri = null, srtUri = null, audioName = null, srtName = null)
        persist()
    }

    private fun keepAccess(uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull() ?: uri.lastPathSegment

    // ---------------------------------------------------------------- loading

    private fun load() {
        val audio = state.audioUri?.let { Uri.parse(it) } ?: return
        val srt = state.srtUri?.let { Uri.parse(it) } ?: return
        loading = true
        ready = false
        error = null
        loadJob?.cancel()
        releasePlayer()
        loadJob = scope.launch {
            try {
                val parsed = withContext(Dispatchers.IO) { SrtParser.parse(readText(srt)) }
                if (parsed.isEmpty()) {
                    error = "No timed cues found in this SRT."
                    return@launch
                }
                releasePlayer()
                val mp = createPlayer(audio)
                mp.setOnCompletionListener {
                    isPlaying = false
                    pollJob?.cancel()
                }
                mp.setOnErrorListener { _, what, extra ->
                    error = "Audio error ($what/$extra)"
                    isPlaying = false
                    pollJob?.cancel()
                    true
                }
                player = mp
                appliedSpeed = 1f
                lines = parsed
                activeIndex = activeIndex.coerceIn(0, parsed.lastIndex)
                ready = true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Could not open these files. Choose the audio and SRT again. (${e.message ?: e.javaClass.simpleName})"
            } finally {
                loading = false
            }
        }
    }

    private fun readText(uri: Uri): String {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Could not read subtitles")
        return when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> String(bytes, Charsets.UTF_8)
        }
    }

    private suspend fun createPlayer(uri: Uri): MediaPlayer = suspendCancellableCoroutine { cont ->
        val mp = MediaPlayer()
        cont.invokeOnCancellation { runCatching { mp.release() } }
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build(),
            )
            mp.setDataSource(context, uri)
            mp.setOnPreparedListener { if (cont.isActive) cont.resume(mp) }
            mp.setOnErrorListener { _, what, extra ->
                if (cont.isActive) {
                    runCatching { mp.release() }
                    cont.resumeWithException(IllegalStateException("MediaPlayer $what/$extra"))
                }
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            runCatching { mp.release() }
            if (cont.isActive) cont.resumeWithException(e)
        }
    }

    // ---------------------------------------------------------------- playback

    /** Seek to the start of [index], play until its end, then pause. */
    fun playLine(index: Int) {
        val mp = player
        val line = lines.getOrNull(index)
        if (mp == null || line == null) {
            return
        }
        pause()
        currentEndMs = line.endMs + TAIL_MS
        pendingPlay = true
        seeking = true
        mp.setOnSeekCompleteListener {
            seeking = false
            watchdogJob?.cancel()
            if (pendingPlay) startPlayer(mp)
        }
        // Long files can take a while to seek, and some devices never report completion
        // when the target equals the current position: start anyway after a wait.
        watchdogJob?.cancel()
        watchdogJob = scope.launch {
            delay(SEEK_TIMEOUT_MS)
            if (pendingPlay && seeking) {
                seeking = false
                startPlayer(mp)
            }
        }
        runCatching { mp.seekTo(line.startMs, MediaPlayer.SEEK_CLOSEST) }
            .onFailure {
                seeking = false
                startPlayer(mp)
            }
    }

    private fun startPlayer(mp: MediaPlayer) {
        pendingPlay = false
        runCatching {
            // Changing the speed on a prepared MediaPlayer also starts it, so it is only
            // touched when the speed really changed; start() below is then harmless.
            if (appliedSpeed != state.speed) {
                mp.playbackParams = mp.playbackParams.setSpeed(state.speed)
                appliedSpeed = state.speed
            }
            mp.start()
            isPlaying = true
            startPolling(mp)
        }.onFailure {
            isPlaying = false
            error = "Playback failed (${it.message ?: it.javaClass.simpleName})"
        }
    }

    private fun startPolling(mp: MediaPlayer) {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                if (!seeking) {
                    val position = runCatching { mp.currentPosition }.getOrDefault(Int.MAX_VALUE)
                    if (mode == PlayMode.CONTINUOUS) {
                        var next = activeIndex
                        while (next < lines.lastIndex && lines[next + 1].startMs <= position) next++
                        if (next != activeIndex) {
                            activeIndex = next
                            persist()
                        }
                    } else if (position >= currentEndMs) {
                        pause()
                        break
                    }
                }
                delay(if (mode == PlayMode.CONTINUOUS) 80L else POLL_MS)
            }
        }
    }

    fun pause() {
        pendingPlay = false
        seeking = false
        watchdogJob?.cancel()
        pollJob?.cancel()
        runCatching { if (player?.isPlaying == true) player?.pause() }
        isPlaying = false
    }

    /** Reload the files after an error (or after permission was lost and re-granted). */
    fun retry() {
        if (hasFiles) load()
    }

    /** Previous/next buttons: move the dial by [delta] lines, obeying the play mode. */
    fun step(delta: Int) {
        val target = (activeIndex + delta).coerceIn(0, (lines.size - 1).coerceAtLeast(0))
        if (target != activeIndex) jumpTo(target, forcePlay = false)
    }

    /** Play/pause button: replays the active line from its start. */
    fun togglePlay() {
        if (isPlaying) pause() else playLine(activeIndex)
    }

    // ---------------------------------------------------------------- dial events

    /** The dial stopped on [index]. Plays it if the mode says so and it is a new line. */
    fun onSettled(index: Int) {
        if (index !in lines.indices) return
        val changed = index != activeIndex
        if (!changed) return
        activeIndex = index
        persist()
        pause()
        if (shouldAutoPlay(lines[index])) playLine(index)
    }

    /** Explicit jump (tap on a line, previous/next). [forcePlay] ignores the mode. */
    fun jumpTo(index: Int, forcePlay: Boolean) {
        if (index !in lines.indices) return
        activeIndex = index
        persist()
        pause()
        if (forcePlay || shouldAutoPlay(lines[index])) playLine(index)
    }

    private fun shouldAutoPlay(line: SrtLine): Boolean = when (mode) {
        PlayMode.CONTINUOUS, PlayMode.ALL -> true
        PlayMode.QUOTES -> line.isQuote
        PlayMode.MANUAL -> false
    }

    fun selectSentence(sentence: String): SrtLine? {
        pause()
        val text = sentence.audiobookMatchText()
        if (text.isEmpty()) return null
        val cue = lines.asSequence().filter {
            val candidate = it.text.audiobookMatchText()
            candidate.isNotEmpty() && (candidate.contains(text) || text.contains(candidate))
        }.minByOrNull { kotlin.math.abs(it.index - activeIndex) } ?: return null
        activeIndex = cue.index
        persist()
        return cue
    }

    // ---------------------------------------------------------------- settings

    fun cycleMode() {
        val next = PlayMode.entries[(mode.ordinal + 1) % PlayMode.entries.size]
        pause()
        state = state.copy(mode = next.name)
        persist()
    }

    fun cycleSpeed() {
        val index = SPEEDS.indexOfFirst { it == state.speed }
        val next = SPEEDS[(index + 1) % SPEEDS.size]
        state = state.copy(speed = next)
        persist()
        if (isPlaying) {
            runCatching {
                player?.let {
                    it.playbackParams = it.playbackParams.setSpeed(next)
                    appliedSpeed = next
                }
            }
        }
    }

    // ---------------------------------------------------------------- anki

    /** Cuts the audio of [line] (with a little padding) for the Anki sentence-audio field. */
    fun sentenceAudioProvider(line: SrtLine): LazyAnkiSentenceAudioProvider? {
        val audio = state.audioUri?.let(Uri::parse) ?: return null
        val appContext = context.applicationContext
        return LazyAnkiSentenceAudioProvider {
            withContext<AnkiSentenceAudioPreparation>(Dispatchers.IO) {
                val stamp = java.util.UUID.randomUUID()
                val outM4a = File(appContext.cacheDir, "chimahon_dial_$stamp.m4a")
                val outMp3 = File(appContext.cacheDir, "chimahon_dial_$stamp.mp3")
                val copy = File(appContext.cacheDir, "chimahon_dial_src_$stamp")
                try {
                    val safInput = FFmpegKitConfig.getSafParameterForRead(appContext, audio)
                        ?: return@withContext AnkiSentenceAudioPreparation.Unavailable(
                            AnkiSentenceAudioFailure.SOURCE_UNAVAILABLE,
                        )
                    val start = (line.startMs - CLIP_PAD_MS).coerceAtLeast(0L)
                    val end = line.endMs + CLIP_PAD_MS
                    val ss = "%.3f".format(java.util.Locale.US, start / 1000.0)
                    val t = "%.3f".format(java.util.Locale.US, (end - start) / 1000.0)

                    suspend fun cut(input: String, codec: Array<String>, out: File): Boolean {
                        out.delete()
                        val args = arrayOf("-ss", ss, "-i", input, "-t", t, "-map", "0:a:0", "-vn", "-sn", "-dn") +
                            codec + arrayOf("-ac", "2", "-y", out.absolutePath)
                        val result = FfmpegRunner.ffmpeg(args)
                        return result is FfmpegCommandResult.Success && out.isFile && out.length() > 0L
                    }

                    val aac = arrayOf("-c:a", "aac", "-b:a", "128k")
                    val mp3 = arrayOf("-c:a", "libmp3lame", "-b:a", "128k")

                    // 1) straight from the SAF stream; songs (mp3/flac with cover art) sometimes fail here
                    if (cut(safInput, aac, outM4a)) {
                        return@withContext AnkiSentenceAudioPreparation.Ready(
                            AnkiSentenceAudioSource.fromBytes(outM4a.readBytes(), "m4a"),
                        )
                    }
                    // 2) same on a real file (seekable), AAC then MP3
                    val copied = runCatching {
                        appContext.contentResolver.openInputStream(audio)?.use { input ->
                            copy.outputStream().use { input.copyTo(it) }
                        } != null
                    }.getOrDefault(false)
                    if (copied && copy.length() > 0L) {
                        if (cut(copy.absolutePath, aac, outM4a)) {
                            return@withContext AnkiSentenceAudioPreparation.Ready(
                                AnkiSentenceAudioSource.fromBytes(outM4a.readBytes(), "m4a"),
                            )
                        }
                        if (cut(copy.absolutePath, mp3, outMp3)) {
                            return@withContext AnkiSentenceAudioPreparation.Ready(
                                AnkiSentenceAudioSource.fromBytes(outMp3.readBytes(), "mp3"),
                            )
                        }
                    }
                    AnkiSentenceAudioPreparation.Unavailable(AnkiSentenceAudioFailure.EXTRACTION_FAILED)
                } finally {
                    outM4a.delete()
                    outMp3.delete()
                    copy.delete()
                }
            }
        }
    }

    // ---------------------------------------------------------------- lifecycle

    private fun persist() {
        state = state.copy(lineIndex = activeIndex)
        AudiobookStore.save(context, bookKey, state)
    }

    private fun releasePlayer() {
        pollJob?.cancel()
        watchdogJob?.cancel()
        runCatching { player?.release() }
        player = null
        isPlaying = false
    }

    /** Call when the dial is closed. Saves position and frees the player. */
    fun release() {
        loadJob?.cancel()
        pause()
        persist()
        releasePlayer()
    }

    companion object {
        private const val TAIL_MS = 120L
        private const val CLIP_PAD_MS = 100L
        private const val POLL_MS = 20L
        private const val SEEK_TIMEOUT_MS = 2000L
        val SPEEDS = listOf(0.75f, 0.9f, 1f, 1.1f, 1.25f, 1.5f)
    }
}
