package chimahon.novel.audiobook

import android.content.Context
import android.net.Uri
import chimahon.anki.LazyAnkiSentenceAudioProvider
import eu.kanade.tachiyomi.ui.player.mining.AndroidSentenceAudioInputAcquirer
import eu.kanade.tachiyomi.ui.player.mining.SentenceAudioCaptureRequest
import eu.kanade.tachiyomi.ui.player.mining.SentenceAudioCaptureService
import eu.kanade.tachiyomi.ui.player.mining.SentenceAudioInputKind
import eu.kanade.tachiyomi.ui.player.mining.SentenceAudioInputOrigin
import eu.kanade.tachiyomi.ui.player.mining.SentenceAudioInputSpec

private const val CLIP_PAD_MS = 100L

internal fun audiobookSentenceAudioProvider(context: Context, audio: Uri, line: SrtLine) =
    LazyAnkiSentenceAudioProvider {
        val file = audio.scheme == "file"
        val input = SentenceAudioInputSpec(
            value = if (file) audio.path.orEmpty() else audio.toString(),
            kind = if (file) SentenceAudioInputKind.LOCAL_FILE else SentenceAudioInputKind.CONTENT_URI,
            headers = emptyList(),
            origin = SentenceAudioInputOrigin.AUDIOBOOK,
        )
        SentenceAudioCaptureService(context.cacheDir, AndroidSentenceAudioInputAcquirer(context)).prepare(
            SentenceAudioCaptureRequest(input, (line.startMs - CLIP_PAD_MS).coerceAtLeast(0) / 1000.0, (line.endMs + CLIP_PAD_MS) / 1000.0),
        )
    }
