package chimahon.novel.audiobook

import android.content.Context
import android.net.Uri
import chimahon.anki.AnkiSentenceAudioFailure
import chimahon.anki.AnkiSentenceAudioPreparation
import chimahon.anki.AnkiSentenceAudioSource
import chimahon.anki.LazyAnkiSentenceAudioProvider
import com.arthenica.ffmpegkit.FFmpegKitConfig
import eu.kanade.tachiyomi.ui.player.mining.FfmpegCommandResult
import eu.kanade.tachiyomi.ui.player.mining.FfmpegRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private const val CLIP_PAD_MS = 100L

internal fun audiobookSentenceAudioProvider(context: Context, audio: Uri, line: SrtLine) =
    LazyAnkiSentenceAudioProvider {
        withContext(Dispatchers.IO) {
            // AnkiDroid picks the extension from Android's MIME map. ADTS keeps the
            // imported .aac filename consistent with the encoded audio.
            val clip = File.createTempFile("chimahon_cue_", ".aac", context.cacheDir)
            try {
                val start = (line.startMs - CLIP_PAD_MS).coerceAtLeast(0)
                val duration = line.endMs + CLIP_PAD_MS - start
                suspend fun extract(input: String): Boolean {
                    val args = arrayOf(
                        "-ss", "%.3f".format(Locale.US, start / 1000.0), "-i", input,
                        "-t", "%.3f".format(Locale.US, duration / 1000.0), "-map", "0:a:0",
                        "-c:a", "aac", "-b:a", "128k", "-ac", "2", "-f", "adts", "-y", clip.absolutePath,
                    )
                    return FfmpegRunner.ffmpeg(args) is FfmpegCommandResult.Success && clip.length() > 0
                }

                val saf = if (audio.scheme == "file") audio.path else runCatching { FFmpegKitConfig.getSafParameterForRead(context, audio) }.getOrNull()
                if (saf.isNullOrBlank() || !extract(saf)) {
                    // Some document providers expose a pipe. Retry with a seekable file.
                    val copy = File.createTempFile("chimahon_source_", null, context.cacheDir)
                    try {
                        val input = context.contentResolver.openInputStream(audio)
                            ?: return@withContext AnkiSentenceAudioPreparation.Unavailable(AnkiSentenceAudioFailure.SOURCE_UNAVAILABLE)
                        input.use { source -> copy.outputStream().use(source::copyTo) }
                        if (!extract(copy.absolutePath)) {
                            return@withContext AnkiSentenceAudioPreparation.Unavailable(AnkiSentenceAudioFailure.EXTRACTION_FAILED)
                        }
                    } finally {
                        copy.delete()
                    }
                }
                AnkiSentenceAudioPreparation.Ready(AnkiSentenceAudioSource.fromBytes(clip.readBytes(), "aac"))
            } finally {
                clip.delete()
            }
        }
    }
