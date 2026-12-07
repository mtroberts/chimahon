package chimahon.novel.audiobook

import android.widget.Toast
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.ui.player.controls.components.sheets.toFixed
import tachiyomi.domain.library.service.NovelLibraryPreferences
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

@Composable
internal fun AudiobookSpeedPicker(speed: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val preferences = remember { Injekt.get<NovelLibraryPreferences>() }
    val presets = remember { preferences.audiobookSpeedPresets() }
    val default = remember { preferences.audiobookDefaultSpeed() }
    val values by presets.collectAsState()
    val defaultSpeed by default.collectAsState()
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val saved = speed.toString() in values
    val holdLabel = if (saved) "Set default speed" else "Save speed preset"
    fun saveOrSetDefault(rate: Float) {
        val message = if (rate.toString() in presets.get()) {
            default.set(rate)
            "Default audiobook speed: ${rate}×"
        } else {
            presets.set(presets.get() + rate.toString())
            "Saved ${rate}×"
        }
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).combinedClickable(
                role = Role.Button,
                onClickLabel = "Change playback speed",
                onClick = { open = true },
                onLongClickLabel = holdLabel,
                onLongClick = { saveOrSetDefault(speed) },
            ),
            contentAlignment = Alignment.Center,
        ) {
            Text("${speed}×", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.width(224.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { onChange((speed - 0.5f).toFixed(2).coerceAtLeast(0.5f)) }, enabled = speed > 0.5f) {
                    Icon(Icons.Default.Remove, contentDescription = "Decrease speed")
                }
                Box(
                    modifier = Modifier.size(64.dp, 48.dp).combinedClickable(
                        role = Role.Button,
                        onClickLabel = "Close speed picker",
                        onClick = { open = false },
                        onLongClickLabel = holdLabel,
                        onLongClick = { saveOrSetDefault(speed) },
                    ),
                    contentAlignment = Alignment.Center,
                ) { Text("${speed}×") }
                IconButton(onClick = { onChange((speed + 0.5f).toFixed(2).coerceAtMost(3f)) }, enabled = speed < 3f) {
                    Icon(Icons.Default.Add, contentDescription = "Increase speed")
                }
            }
            Text(
                if (saved) "Hold the speed above to make it the default for new books." else "Hold the speed above to save it as a preset.",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
            )
            values.mapNotNull { it.toFloatOrNull() }.filter { it in 0.5f..3f }.sorted().forEach { preset ->
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .semantics { selected = speed == preset }
                        .combinedClickable(
                            role = Role.Button,
                            onClick = {
                                onChange(preset)
                                open = false
                            },
                            onLongClickLabel = "Set default speed",
                            onLongClick = { saveOrSetDefault(preset) },
                        )
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("${preset}×", modifier = Modifier.weight(1f))
                    if (preset == defaultSpeed) Text("Default", style = MaterialTheme.typography.labelSmall)
                    if (preset == speed) Icon(Icons.Default.Check, contentDescription = null)
                    if (preset != defaultSpeed) {
                        IconButton(onClick = {
                            if (preset != default.get()) presets.set(presets.get() - preset.toString())
                        }) {
                            Icon(Icons.Default.Close, contentDescription = "Remove ${preset}× preset")
                        }
                    }
                }
            }
        }
    }
}
