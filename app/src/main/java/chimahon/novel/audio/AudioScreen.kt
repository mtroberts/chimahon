package chimahon.novel.audio

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import chimahon.novel.ui.reader.ReaderLookup
import chimahon.novel.ui.reader.ReaderSettings
import chimahon.novel.ui.reader.ReaderSettingsChoice
import chimahon.novel.ui.reader.ReaderSettingsDisclosure
import chimahon.novel.ui.reader.ReaderSettingsSheet
import eu.kanade.presentation.components.glyphAt
import eu.kanade.presentation.more.settings.widget.TextPreferenceWidget
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.LabeledCheckbox
import tachiyomi.presentation.core.i18n.stringResource
import java.io.File
import kotlin.math.abs

/**
 * Bookkeeping for the list alignment, kept out of Compose state on purpose.
 * [count] is how many alignment animations are running (a counter, not a boolean, so an
 * old cancelled animation cannot switch the flag off while a newer one is still running).
 */
private class AlignGuard {
    var count = 0
    var job: Job? = null
    val active: Boolean get() = count > 0
}

@Composable
internal fun AudioFilesSheet(controller: AudioController, onDismiss: () -> Unit) {
    if (controller.conflicts.isNotEmpty()) {
        var overwrite by remember(controller.conflicts) { mutableStateOf(emptySet<AudioConflict>()) }
        AlertDialog(
            onDismissRequest = controller::dismissOverwrite,
            title = { Text("Overwrite existing files?") },
            text = {
                Column {
                    Text("Select the files to replace. For unchecked files, different versions are kept under separate names.")
                    controller.conflicts.forEach { file ->
                        val checked = file in overwrite
                        LabeledCheckbox(
                            label = "${if (file.subtitle) "SRT" else "Audio"}: ${file.name}",
                            checked = checked,
                            onCheckedChange = { overwrite = if (it) overwrite + file else overwrite - file },
                            modifier = Modifier.semantics { toggleableState = ToggleableState(checked) },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { controller.confirmOverwrite(overwrite) }) {
                    Text(if (overwrite.isEmpty()) "Keep existing files" else "Overwrite selected")
                }
            },
            dismissButton = { TextButton(onClick = controller::dismissOverwrite) { Text(stringResource(MR.strings.action_cancel)) } },
        )
    }
    if (controller.conflicts.isEmpty()) {
        ReaderSettingsSheet("Audio files", onDismiss) {
            if (controller.loading) {
                CircularProgressIndicator()
            } else {
                SetupPane(controller, onDismiss)
                TextButton(onClick = controller::useFolder) { Text("Use files in book folder") }
            }
        }
    }
}

@Composable
internal fun AudioDial(
    controller: AudioController,
    settings: ReaderSettings,
    isPopupActive: Boolean,
    onLookup: (ReaderLookup) -> Unit,
    onDismissPopup: () -> Unit,
    onToggleHud: () -> Unit,
) {
    val fontName = settings.selectedFont
    val fontUrl = settings.fontUrl
    val fontFamily: FontFamily? = remember(fontName, fontUrl) {
        when {
            fontUrl != null -> runCatching {
                FontFamily(Font(File(Uri.parse(fontUrl).path.orEmpty())))
            }.getOrNull()
            fontName.contains("Sans", ignoreCase = true) -> FontFamily.SansSerif
            fontName.contains("Serif", ignoreCase = true) -> FontFamily.Serif
            else -> null
        }
    }

    val backgroundTap = if (isPopupActive) onDismissPopup else onToggleHud
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LineByLineView(
            controller = controller,
            fontFamily = fontFamily,
            fontSize = settings.fontSize.toFloat(),
            lineHeight = settings.lineHeight.toFloat(),
            characterSpacing = settings.characterSpacing.toFloat(),
            isPopupActive = isPopupActive,
            onLookup = onLookup,
            onDismissPopup = onDismissPopup,
            onBackgroundTap = backgroundTap,
            modifier = Modifier
                .windowInsetsPadding(
                    WindowInsets.displayCutout.union(WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Horizontal)),
                )
                .clickable(
                    interactionSource = null,
                    indication = null,
                    onClickLabel = stringResource(if (isPopupActive) MR.strings.action_close else MR.strings.toggle_reader_controls),
                    onClick = backgroundTap,
                ),
        )
    }
}

// ------------------------------------------------------------------ setup

@Composable
private fun SetupPane(controller: AudioController, onDismiss: () -> Unit) {
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) controller.setAudio(uri)
    }
    val srtPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) controller.setSrt(uri)
    }

    val files = controller.draft ?: controller.state
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TextPreferenceWidget(
            title = "Choose audio",
            subtitle = files.audioName,
            icon = Icons.Outlined.AudioFile,
            onLongClickLabel = "Remove audio",
            onLongClick = if (files.audioUri != null) ({ controller.removeFile(false) }) else null,
            onPreferenceClick = { audioPicker.launch(arrayOf("audio/*", "application/octet-stream")) },
        )
        TextPreferenceWidget(
            title = "Choose SRT",
            subtitle = files.srtName,
            icon = Icons.Outlined.Subtitles,
            onLongClickLabel = "Remove SRT",
            onLongClick = if (files.srtUri != null) ({ controller.removeFile(true) }) else null,
            onPreferenceClick = { srtPicker.launch(arrayOf("*/*")) },
        )
        if (files.audioUri != null || files.srtUri != null) {
            Text("Hold a selected file to remove it.", style = MaterialTheme.typography.bodySmall)
        }
        controller.error?.let {
            Text(
                it,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (controller.ready) {
                TextButton(onClick = onDismiss) { Text(stringResource(MR.strings.action_cancel)) }
            }
            Button(
                enabled = files.filesUnlinked || (files.audioUri != null && files.srtUri != null),
                onClick = controller::applyFiles,
            ) { Text(if (files.filesUnlinked && (files.audioUri == null || files.srtUri == null)) "Save" else "Open audio") }
        }
    }
}

// ------------------------------------------------------------------ line-by-line view

@Composable
private fun LineByLineView(
    controller: AudioController,
    fontFamily: FontFamily?,
    fontSize: Float,
    lineHeight: Float,
    characterSpacing: Float,
    isPopupActive: Boolean,
    onLookup: (ReaderLookup) -> Unit,
    onDismissPopup: () -> Unit,
    onBackgroundTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = controller.activeIndex)
    val programmatic = remember { AlignGuard() }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val heightPx = with(density) { maxHeight.toPx() }
        // The viewer strip is fixed at ~1/3 of the list area. The list gets matching
        // padding above and below so the first and last lines can also reach the strip.
        val topPadPx = heightPx * 0.32f
        val minLinePx = with(density) { 56.dp.toPx() }
        val bottomPadPx = (heightPx - topPadPx - minLinePx).coerceAtLeast(0f)
        val topPad = with(density) { topPadPx.toDp() }
        val bottomPad = with(density) { bottomPadPx.toDp() }

        /** Line whose top edge is closest to the viewer strip. */
        fun nearestIndex(): Int? {
            val info = listState.layoutInfo
            val viewportStart = info.viewportStartOffset
            return info.visibleItemsInfo
                .minByOrNull { abs((it.offset - viewportStart) - topPadPx) }
                ?.index
        }

        /** How far [index] is from the viewer strip, in pixels (null if not on screen). */
        fun misalignment(index: Int): Float? {
            val info = listState.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return null
            return (item.offset - info.viewportStartOffset) - topPadPx
        }

        suspend fun alignTo(index: Int) {
            programmatic.count++
            try {
                listState.animateScrollToItem(index)
            } finally {
                programmatic.count--
            }
        }

        // Alignment runs in its own coroutine. If the user touches the list mid-animation,
        // Android cancels the animation; that cancellation must stay inside this job and
        // never reach the effects below, or they would stop listening for good.
        fun launchAlign(index: Int) {
            programmatic.job?.cancel()
            programmatic.job = scope.launch { alignTo(index) }
        }

        // When the user stops scrolling: take the line on the strip, play it, snap to it.
        LaunchedEffect(listState, topPadPx) {
            snapshotFlow { listState.isScrollInProgress }
                .distinctUntilChanged()
                .collect { scrolling ->
                    if (!scrolling && !programmatic.active) {
                        val index = nearestIndex() ?: return@collect
                        controller.onSettled(index)
                        // Aligning always flips "scrolling" on and off, which would trigger
                        // this very block again: only move the list if it is really off.
                        val off = misalignment(index)
                        if (off == null || abs(off) >= 1.5f) launchAlign(index)
                    }
                }
        }

        // Moving the list closes an open dictionary popup.
        LaunchedEffect(listState, isPopupActive) {
            snapshotFlow { listState.isScrollInProgress }
                .distinctUntilChanged()
                .collect { scrolling ->
                    // Only the user's own scrolling closes the popup, not the automatic snap.
                    if (scrolling && isPopupActive && !programmatic.active) onDismissPopup()
                }
        }

        // The viewer strip. Its height follows the line that is currently under it, so long
        // lines (several rows) are always fully covered and short ones do not get extra space.
        val stripHeightPx by remember(topPadPx) {
            derivedStateOf {
                val info = listState.layoutInfo
                val viewportStart = info.viewportStartOffset
                info.visibleItemsInfo
                    .minByOrNull { abs((it.offset - viewportStart) - topPadPx) }
                    ?.size ?: 0
            }
        }
        val stripHeight by animateDpAsState(
            targetValue = maxOf(with(density) { stripHeightPx.toDp() }, 56.dp),
            label = "strip",
        )
        Box(
            modifier = Modifier
                .offset(y = topPad)
                .fillMaxWidth()
                .height(stripHeight)
                .padding(horizontal = 10.dp)
                .background(
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                    RoundedCornerShape(16.dp),
                ),
        )

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = topPad, bottom = bottomPad),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(count = controller.lines.size, key = { it }) { index ->
                val line = controller.lines[index]
                val active = index == controller.activeIndex
                val target = when (abs(index - controller.activeIndex)) {
                    0 -> 1f
                    1 -> 0.55f
                    2 -> 0.35f
                    else -> 0.18f
                }
                val fog by animateFloatAsState(target, label = "fog")

                val displayText = controller.readingLines[index].text
                LineByLineItem(
                    text = displayText,
                    fontFamily = fontFamily,
                    fontSize = fontSize,
                    lineHeight = lineHeight,
                    characterSpacing = characterSpacing,
                    active = active,
                    fog = fog,
                    onJump = {
                        if (isPopupActive) onDismissPopup()
                        controller.jumpTo(index)
                    },
                    onBackgroundTap = onBackgroundTap,
                    onLookupAt = { offset, anchor ->
                        val word = wordFrom(displayText, offset)
                        if (word.isNotBlank()) {
                            controller.pause()
                            onLookup(
                                ReaderLookup(
                                    word,
                                    displayText,
                                    offset,
                                    anchor.left,
                                    anchor.top,
                                    anchor.width,
                                    anchor.height,
                                    audio = controller.sentenceAudioProvider(line),
                                ),
                            )
                        }
                    },
                )
            }
        }

        LaunchedEffect(controller.activeIndex, controller.revealRequest) {
            // Taps and the previous/next buttons change the active line without touching the
            // list: move the list so that line lands on the viewer strip.
            val index = controller.activeIndex
            val visible = listState.layoutInfo.visibleItemsInfo
            val aligned = visible.firstOrNull { it.index == index }
                ?.let { abs((it.offset - listState.layoutInfo.viewportStartOffset) - topPadPx) < 2f } == true
            if (!aligned && !listState.isScrollInProgress && !programmatic.active) launchAlign(index)
        }
    }
}

/** Text from [offset] to the end of the sentence, as the reader sends it to the dictionary. */
private fun wordFrom(text: String, offset: Int): String {
    if (offset !in text.indices) return ""
    val tail = text.substring(offset)
    val end = tail.indexOfFirst { it == '。' || it == '！' || it == '？' || it == '!' || it == '?' || it == '\n' }
    val sentence = if (end >= 0) tail.substring(0, end) else tail
    return sentence.trim().take(40)
}

@Composable
private fun LineByLineItem(
    text: String,
    fontFamily: FontFamily?,
    fontSize: Float,
    lineHeight: Float,
    characterSpacing: Float,
    active: Boolean,
    fog: Float,
    onJump: () -> Unit,
    onBackgroundTap: () -> Unit,
    onLookupAt: (Int, androidx.compose.ui.geometry.Rect) -> Unit,
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = fog },
    ) {
        Text(
            text = text,
            fontSize = fontSize.sp,
            fontFamily = fontFamily,
            lineHeight = (fontSize * lineHeight).sp,
            letterSpacing = characterSpacing.em,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground,
            onTextLayout = { layout = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 26.dp, vertical = 14.dp)
                .onGloballyPositioned { origin = it.positionInWindow() }
                .pointerInput(active, text, onBackgroundTap) {
                    detectTapGestures { position ->
                        val hit = layout?.let { result ->
                            result.glyphAt(position, origin) { caret ->
                                when {
                                    result.getBoundingBox(caret).contains(position) -> caret
                                    caret > 0 && result.getBoundingBox(caret - 1).contains(position) -> caret - 1
                                    else -> null
                                }
                            }
                        }
                        when {
                            hit == null -> onBackgroundTap()
                            active -> onLookupAt(hit.offset, hit.bounds)
                            else -> onJump()
                        }
                    }
                },
        )
    }
}

// ------------------------------------------------------------------ controls

@Composable
internal fun AudioSettings(
    controller: AudioController,
    active: Boolean,
    onViewChange: (Boolean) -> Unit,
    onChooseFiles: () -> Unit,
) {
    var expanded by remember(active) { mutableStateOf(active) }
    ReaderSettingsDisclosure(stringResource(MR.strings.pref_listening), expanded) { expanded = !expanded }
    if (!expanded) return
    if (controller.filesAvailable) {
        ReaderSettingsChoice("View", listOf("Reader", "Dial"), if (controller.state.lineByLine) 1 else 0) {
            if (controller.state.lineByLine != (it == 1)) onViewChange(it == 1)
        }
        ReaderSettingsChoice("Playback mode", PlayMode.entries.map { it.label }, controller.mode.ordinal, controller.mode.description) {
            controller.setMode(PlayMode.entries[it])
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Playback speed", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            AudioSpeedControl(controller.state.speed, controller::setSpeed)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(MR.strings.pref_novel_audio), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        OutlinedButton(onClick = onChooseFiles, enabled = !controller.loading, modifier = Modifier.fillMaxWidth()) {
            Text(if (controller.filesAvailable) "Change audio files" else "Choose audio files")
        }
    }
}

@Composable
internal fun AudioPlaybackPill(controller: AudioController, onPlayPause: () -> Unit) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.84f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row {
            IconButton(enabled = controller.ready, onClick = {
                controller.revealLine()
                controller.step(-1)
            }) {
                Icon(Icons.Filled.SkipPrevious, "Previous line", Modifier.size(20.dp))
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .combinedClickable(
                        enabled = controller.ready,
                        role = Role.Button,
                        onClick = onPlayPause,
                        onLongClickLabel = "Show current audio line",
                        onLongClick = controller::revealLine,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                val playing = controller.isPlaying
                Icon(
                    if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    if (playing) stringResource(MR.strings.action_pause) else "Play line",
                    Modifier.size(20.dp),
                )
            }
            IconButton(enabled = controller.ready, onClick = {
                controller.revealLine()
                controller.step(1)
            }) {
                Icon(Icons.Filled.SkipNext, "Next line", Modifier.size(20.dp))
            }
        }
    }
}
