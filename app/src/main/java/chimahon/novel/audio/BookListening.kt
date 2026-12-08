package chimahon.novel.audio

import android.content.Context
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import chimahon.novel.ui.reader.ReaderLookup
import chimahon.novel.ui.reader.ReaderSettings
import chimahon.novel.ui.reader.ReaderViewModel
import chimahon.novel.ui.reader.WebViewCommand
import tachiyomi.domain.library.service.NovelLibraryPreferences
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Only the audio session survives a reader Activity recreation. */
internal class BookListening private constructor(
    context: Context,
    key: String,
    local: Boolean,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private enum class Entry { OFF, AUTOMATIC, ON }

    private val audio = AudioController(context, key, local, viewModelScope)

    private var entry by mutableStateOf(saved.get<Entry>("entry"))
    val active get() = entry == Entry.ON || entry == Entry.AUTOMATIC

    val showingDial get() = active && audio.ready && audio.state.lineByLine
    val choosingFiles get() = audio.draft != null

    private fun updateEntry(next: Entry) {
        entry = next
        saved["entry"] = next
    }

    fun stepDial(forward: Boolean): Boolean {
        if (!showingDial) return false
        audio.step(if (forward) 1 else -1)
        return true
    }

    // The underlying WebView can consume navigation before Activity.onKeyUp is reached.
    fun handleDialKey(event: KeyEvent): Boolean {
        if (!showingDial) return false
        val forward = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_P -> false
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_N -> true
            else -> return false
        }
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) stepDial(forward)
        return true
    }

    fun withAudio(lookup: ReaderLookup): ReaderLookup {
        if (!active || !audio.ready || audio.state.lineByLine) return lookup
        val cue = audio.selectSentence(lookup.sentence, lookup.sentenceOffset) ?: return lookup
        return lookup.copy(audio = audio.sentenceAudioProvider(cue))
    }

    @Composable
    fun ListeningToggle() {
        if (!audio.restored || (!audio.filesAvailable && !active)) return
        IconToggleButton(checked = active, onCheckedChange = { enabled ->
            updateEntry(if (enabled) Entry.ON else Entry.OFF)
            if (!enabled) {
                audio.leavePlayback()
                audio.rememberListening(false)
            }
        }) {
            Icon(
                Icons.Outlined.Headphones,
                stringResource(MR.strings.listening_mode),
                tint = if (active) MaterialTheme.colorScheme.primary else LocalContentColor.current,
            )
        }
    }

    @Composable
    fun Settings(close: () -> Unit) {
        AudioSettings(audio, active, audio::setLineByLine) {
            updateEntry(if (active) Entry.ON else Entry.OFF)
            close()
            audio.changeFiles()
        }
    }

    @Composable
    fun Transport(reader: ReaderViewModel) {
        val context = LocalContext.current
        AudioPlaybackPill(audio) {
            if (audio.isPlaying || showingDial) {
                audio.togglePlay()
            } else {
                val lines = audio.readingLines
                val chapter = reader.index
                val previous = audio.activeIndex
                reader.bridge.send(WebViewCommand.FindVisibleAudioLine(lines.map { it.text }, previous) { index ->
                    if (!active || showingDial || !audio.ready || audio.isPlaying || choosingFiles ||
                        reader.index != chapter || audio.readingLines !== lines || audio.activeIndex != previous
                    ) return@FindVisibleAudioLine
                    if (index == null) {
                        Toast.makeText(context, "No matching audio on this page", Toast.LENGTH_SHORT).show()
                    } else {
                        audio.togglePlay(index)
                    }
                })
            }
        }
    }

    @Composable
    fun Content(
        reader: ReaderViewModel,
        settings: ReaderSettings,
        showHud: Boolean,
        isPopupActive: Boolean,
        onLookup: (ReaderLookup) -> Unit,
        onDismissPopup: () -> Unit,
        onToggleHud: () -> Unit,
    ) {
        LaunchedEffect(this) {
            if (entry == null) {
                val start = audio.shouldStartListening(Injekt.get<NovelLibraryPreferences>().automaticListening().get())
                if (entry == null) {
                    updateEntry(if (start) Entry.AUTOMATIC else Entry.OFF)
                }
            }
        }
        LaunchedEffect(this, showHud) { if (showHud) audio.checkFiles() }
        if (active) {
            LaunchedEffect(this) { audio.prepare() }
            LaunchedEffect(audio.ready, audio.state.filesUnlinked) {
                if (audio.ready) {
                    updateEntry(Entry.ON)
                    audio.rememberListening(true)
                } else if (audio.state.filesUnlinked) {
                    updateEntry(Entry.OFF)
                }
            }
            val matcher = remember(reader, showingDial) { ReaderAudioText(reader).apply { lastRevealRequest = audio.revealRequest } }
            val source = audio.lines
            LaunchedEffect(matcher, source) {
                if (source.isNotEmpty() && audio.readingLines === source) {
                    audio.applyBookText(source, matcher.bookCueText(source))
                }
            }
            if (showingDial) {
                AudioDial(audio, settings, isPopupActive, onLookup, onDismissPopup, onToggleHud)
            } else if (audio.following && audio.ready) {
                val lines = audio.readingLines
                val index = audio.activeIndex
                DisposableEffect(reader) {
                    onDispose { reader.bridge.send(WebViewCommand.FollowCue(null, -1, "", "")) }
                }
                LaunchedEffect(matcher, lines, index, audio.revealRequest) {
                    val navigation = when {
                        matcher.lastRevealRequest != audio.revealRequest -> WebViewCommand.CueNavigation.REVEAL
                        audio.isPlaying && audio.mode == PlayMode.CONTINUOUS -> WebViewCommand.CueNavigation.ADVANCE
                        else -> WebViewCommand.CueNavigation.HIGHLIGHT
                    }
                    matcher.lastRevealRequest = audio.revealRequest
                    lines.getOrNull(index)?.let {
                        matcher.followAudioCue(it, lines.getOrNull(index - 1)?.text.orEmpty(), lines.getOrNull(index + 1)?.text.orEmpty(), navigation)
                    }
                }
            }
        }
        if (choosingFiles) {
            if (entry == Entry.AUTOMATIC && !audio.ready) {
                LaunchedEffect(this) {
                    audio.cancelChanges()
                    updateEntry(Entry.OFF)
                }
            } else {
                AudioFilesSheet(audio) {
                    audio.cancelChanges()
                    if (!audio.ready) updateEntry(Entry.OFF)
                }
            }
        }
    }

    override fun onCleared() = audio.release()

    companion object {
        fun forBook(activity: ComponentActivity, key: String, local: Boolean): BookListening {
            val factory = viewModelFactory {
                initializer { BookListening(activity.applicationContext, key, local, createSavedStateHandle()) }
            }
            return ViewModelProvider(activity, factory)[key, BookListening::class.java]
        }
    }
}
