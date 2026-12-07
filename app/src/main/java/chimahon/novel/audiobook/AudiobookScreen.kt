package chimahon.novel.audiobook

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import chimahon.novel.ui.reader.ReaderLookup
import chimahon.novel.ui.reader.ReaderSettings
import eu.kanade.presentation.components.glyphAt
import eu.kanade.presentation.more.settings.widget.TextPreferenceWidget
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.HeadingItem
import tachiyomi.presentation.core.components.LabeledCheckbox
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.LoadingScreen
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

/**
 * Full-screen audiobook dial, shown on top of the EPUB reader.
 *
 * The list of subtitle lines scrolls under a fixed viewer strip. The line sitting on the
 * strip is the active one: when the list stops, the audio seeks to that line, plays it and
 * pauses. Tapping a character of the active line opens the dictionary.
 *
 * @param onLookup word (text from the tapped character to the end of the sentence), the full
 *   line, the tapped offset inside the line, and the anchor box (x, y, w, h) in window pixels.
 */
@Composable
fun AudiobookScreen(
    bookKey: String,
    title: String,
    settings: ReaderSettings,
    isPopupActive: Boolean,
    onLookup: (ReaderLookup) -> Unit,
    onDismissPopup: () -> Unit,
    onFollow: (SrtLine?, String, String) -> Unit,
    bookCueText: suspend (List<SrtLine>) -> Map<Int, String>,
    maxPanelHeight: Dp,
    onToolbarHeight: (Int) -> Unit,
    onBookController: (AudiobookController?) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember(bookKey) { AudiobookController(context, bookKey, scope) }
    val bookView = controller.state.readAlong
    var menuOpen by remember { mutableStateOf(false) }
    val playingView = controller.ready && controller.draft == null && controller.error == null && !controller.loading
    val compact = bookView && playingView
    val lines = controller.lines
    LaunchedEffect(lines) {
        if (lines.isNotEmpty()) controller.applyBookText(lines, bookCueText(lines))
    }
    val readingLines = controller.readingLines
    val activeCue = readingLines.getOrNull(controller.activeIndex)
    LaunchedEffect(compact, activeCue, readingLines) {
        val index = controller.activeIndex
        onFollow(
            activeCue.takeIf { compact },
            readingLines.getOrNull(index - 1)?.text.orEmpty(),
            readingLines.getOrNull(index + 1)?.text.orEmpty(),
        )
    }
    DisposableEffect(controller, compact) {
        onBookController(controller.takeIf { compact })
        onDispose { onBookController(null) }
    }
    DisposableEffect(controller) {
        onDispose {
            onFollow(null, "", "")
            controller.release()
        }
    }
    if (controller.conflicts.isNotEmpty()) {
        var overwrite by remember(controller.conflicts) { mutableStateOf(emptySet<AudiobookConflict>()) }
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

    // Surface sets the default text/icon color from the reader theme (otherwise they are black).
    Surface(
        modifier = modifier
            .then(if (compact) Modifier.fillMaxWidth().onSizeChanged { onToolbarHeight(it.height) } else Modifier.fillMaxSize())
            // Swallow taps so nothing reaches the EPUB underneath.
            .pointerInput(Unit) { detectTapGestures { } },
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .then(if (compact) Modifier else Modifier.fillMaxSize().statusBarsPadding())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .navigationBarsPadding(),
        ) {
            when {
                !controller.loading && (controller.draft != null || controller.error != null) -> SetupPane(
                    controller = controller,
                    modifier = Modifier.weight(1f),
                )
                controller.loading || !controller.ready -> LoadingScreen(Modifier.weight(1f).fillMaxWidth())
                !bookView -> Dial(
                    controller = controller,
                    fontFamily = fontFamily,
                    fontSize = settings.fontSize.toFloat(),
                    lineHeight = settings.lineHeight.toFloat(),
                    characterSpacing = settings.characterSpacing.toFloat(),
                    isPopupActive = isPopupActive,
                    onLookup = onLookup,
                    onDismissPopup = onDismissPopup,
                    modifier = Modifier.weight(1f),
                )
            }
            if (playingView) {
                Controls(controller, maxPanelHeight, onClose)
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to book")
                    }
                    Text(
                        text = title,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Box {
                        IconButton(onClick = { menuOpen = true }, enabled = !controller.loading) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Audiobook options")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text("Change files") }, onClick = {
                                menuOpen = false
                                controller.changeFiles()
                            })
                            DropdownMenuItem(text = { Text("Use files in book folder") }, onClick = {
                                menuOpen = false
                                controller.useFolder()
                            })
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ setup

@Composable
private fun SetupPane(controller: AudiobookController, modifier: Modifier = Modifier) {
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) controller.setAudio(uri)
    }
    val srtPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) controller.setSrt(uri)
    }

    val files = controller.draft ?: controller.state
    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TextPreferenceWidget(
            title = "Choose audio",
            subtitle = files.audioName,
            icon = Icons.Outlined.AudioFile,
            onPreferenceClick = { audioPicker.launch(arrayOf("audio/*", "application/octet-stream")) },
        )
        TextPreferenceWidget(
            title = "Choose SRT",
            subtitle = files.srtName,
            icon = Icons.Outlined.Subtitles,
            onPreferenceClick = { srtPicker.launch(arrayOf("*/*")) },
        )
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
                TextButton(onClick = controller::cancelChanges) { Text(stringResource(MR.strings.action_cancel)) }
            }
            Button(
                enabled = files.audioUri != null && files.srtUri != null,
                onClick = controller::applyFiles,
            ) { Text("Open audiobook") }
        }
    }
}

// ------------------------------------------------------------------ dial

@Composable
private fun Dial(
    controller: AudiobookController,
    fontFamily: FontFamily?,
    fontSize: Float,
    lineHeight: Float,
    characterSpacing: Float,
    isPopupActive: Boolean,
    onLookup: (ReaderLookup) -> Unit,
    onDismissPopup: () -> Unit,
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
                DialLine(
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
                    onBackgroundTap = { if (isPopupActive) onDismissPopup() },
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

        LaunchedEffect(controller.activeIndex) {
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
private fun DialLine(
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
            .graphicsLayer { alpha = fog }
            .pointerInput(active) {
                detectTapGestures {
                    if (active) onBackgroundTap() else onJump()
                }
            },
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
                .pointerInput(active, text) {
                    if (active) {
                        detectTapGestures { position ->
                            val result = layout ?: return@detectTapGestures
                            val hit = result.glyphAt(position, origin) ?: return@detectTapGestures
                            onLookupAt(hit.offset, hit.bounds)
                        }
                    }
                },
        )
    }
}

// ------------------------------------------------------------------ controls

@Composable
private fun Controls(controller: AudiobookController, maxPanelHeight: Dp, onClose: () -> Unit) {
    val expanded = controller.state.optionsExpanded
    val bookView = controller.state.readAlong
    val viewLabel = if (bookView) "Reader" else "Line-by-line"
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        BoxWithConstraints(modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth()) {
            DropdownMenu(
                expanded = expanded,
                shape = MaterialTheme.shapes.large,
                onDismissRequest = { controller.setOptionsExpanded(false) },
                modifier = Modifier.width(maxWidth).heightIn(max = maxPanelHeight),
            ) {
                HeadingItem("Playback speed")
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AudiobookController.SPEEDS.forEach { speed ->
                        FilterChip(
                            selected = controller.state.speed == speed,
                            onClick = { controller.setSpeed(speed) },
                            label = { Text("${speed}×") },
                        )
                    }
                }
                HeadingItem("Playback mode")
                Column(modifier = Modifier.selectableGroup()) {
                    PlayMode.entries.forEach { mode ->
                        ReadingOption(mode.label, mode.description, mode == controller.mode) {
                            controller.setMode(mode)
                            controller.setOptionsExpanded(false)
                        }
                    }
                }
                HeadingItem("Line ${controller.activeIndex + 1} of ${controller.lines.size}")
                TextPreferenceWidget(title = "Change files", onPreferenceClick = {
                    controller.setOptionsExpanded(false)
                    controller.changeFiles()
                })
                TextPreferenceWidget(title = "Use files in book folder", onPreferenceClick = {
                    controller.setOptionsExpanded(false)
                    controller.useFolder()
                })
                TextPreferenceWidget(title = "Back to book", onPreferenceClick = onClose)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .pointerInput(Unit) {
                        var distance = 0f
                        detectVerticalDragGestures(
                            onDragStart = { distance = 0f },
                            onDragEnd = {
                                if (abs(distance) > viewConfiguration.touchSlop) controller.setOptionsExpanded(distance < 0)
                            },
                        ) { _, delta -> distance += delta }
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f)
                        .heightIn(min = 48.dp)
                        .combinedClickable(
                            role = Role.Button,
                            onClickLabel = if (expanded) "Close audiobook options" else "Open audiobook options",
                            onClick = { controller.setOptionsExpanded(!expanded) },
                            onLongClick = { controller.setOptionsExpanded(true) },
                        ),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        controller.mode.label,
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Icon(
                        if (expanded) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { controller.step(-1) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            Icons.Filled.SkipPrevious,
                            contentDescription = "Previous line",
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    FilledIconButton(
                        onClick = { controller.togglePlay() },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            modifier = Modifier.size(28.dp),
                            imageVector = if (controller.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (controller.isPlaying) stringResource(MR.strings.action_pause) else "Play line",
                        )
                    }
                    IconButton(
                        onClick = { controller.step(1) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            Icons.Filled.SkipNext,
                            contentDescription = "Next line",
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                TextButton(
                    modifier = Modifier.weight(1f).semantics {
                        onClick(label = if (bookView) "Switch to Line-by-line" else "Switch to Reader", action = null)
                    },
                    onClick = { controller.setReadAlong(!bookView) },
                    contentPadding = PaddingValues(horizontal = 2.dp),
                ) {
                    Text(viewLabel, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun ReadingOption(label: String, description: String, checked: Boolean, onClick: () -> Unit) {
    TextPreferenceWidget(
        modifier = Modifier.semantics {
            selected = checked
            role = Role.RadioButton
        },
        title = label,
        subtitle = description,
        widget = { RadioButton(selected = checked, onClick = null) },
        onPreferenceClick = onClick,
    )
}
