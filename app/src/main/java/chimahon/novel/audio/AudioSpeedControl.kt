package chimahon.novel.audio

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import tachiyomi.core.common.preference.minusAssign
import tachiyomi.core.common.preference.plusAssign
import tachiyomi.domain.library.service.NovelLibraryPreferences
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.math.roundToInt

private val standardSpeedPercents = listOf(75, 100, 125, 150, 200)
private const val MAX_CUSTOM_SPEEDS = 8

internal fun customSpeedPercents(saved: Set<String>): List<Int> = saved
    .mapNotNull { entry -> entry.toIntOrNull()?.takeIf { it.toString() == entry } }
    .filter { it in 50..300 && it !in standardSpeedPercents }
    .sorted()
    .take(MAX_CUSTOM_SPEEDS)

private fun speedLabel(percent: Int) = "${(percent / 100f).toString().removeSuffix(".0")}×"

@Composable
internal fun AudioSpeedControl(speed: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val preferences = remember { Injekt.get<NovelLibraryPreferences>() }
    val presets = remember(preferences) { preferences.audioCustomSpeedPercents() }
    val saved by presets.collectAsState()
    val custom = remember(saved) { customSpeedPercents(saved) }
    val choices = (standardSpeedPercents + custom).sorted()
    val percent = (speed * 100).roundToInt()
    val hint = "Hold the current speed to make it the default."
    fun notify(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

    fun makeDefault() {
        preferences.audioDefaultSpeed().set(speed)
        notify("Default audio speed: ${speedLabel(percent)}")
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.width(168.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { onChange((percent - 5).coerceAtLeast(50) / 100f) },
                enabled = percent > 50,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Default.Remove, contentDescription = "Decrease speed", modifier = Modifier.size(16.dp))
            }
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .combinedClickable(
                        role = Role.Button,
                        onClick = { notify(hint) },
                        onLongClickLabel = "Make default audio speed",
                        onLongClick = ::makeDefault,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(speedLabel(percent), style = MaterialTheme.typography.labelLarge)
            }
            IconButton(
                onClick = { onChange((percent + 5).coerceAtMost(300) / 100f) },
                enabled = percent < 300,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Default.Add, contentDescription = "Increase speed", modifier = Modifier.size(16.dp))
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            choices.forEach { choice ->
                key(choice) {
                    val active = percent == choice
                    fun removePreset() {
                        presets -= choice.toString()
                        notify("Removed ${speedLabel(choice)} preset")
                    }

                    AudioSpeedChip(
                        label = speedLabel(choice),
                        active = active,
                        onClick = { onChange(choice / 100f) },
                        onLongClickLabel = if (active) "Make default audio speed" else "Remove preset",
                        onLongClick = when {
                            active -> ::makeDefault
                            choice in custom -> ::removePreset
                            else -> null
                        },
                    )
                }
            }
            if (percent !in choices && custom.size < MAX_CUSTOM_SPEEDS) {
                val save = {
                    presets += percent.toString()
                    notify("Saved ${speedLabel(percent)} preset")
                }
                AudioSpeedChip(
                    label = "Save ${speedLabel(percent)}",
                    active = false,
                    onClick = save,
                    onLongClickLabel = "Save current speed as a preset",
                    onLongClick = save,
                )
            }
        }
        val instructions = buildString {
            append(hint)
            if (custom.size >= MAX_CUSTOM_SPEEDS) {
                append(" Hold an unselected custom preset to remove it and make room for another.")
            } else {
                if (percent !in choices) append(" Hold Save to add this preset.")
                if (custom.isNotEmpty()) append(" Hold an unselected custom preset to remove it.")
            }
        }
        Text(
            instructions,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AudioSpeedChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    onLongClickLabel: String,
    onLongClick: (() -> Unit)?,
) {
    Surface(
        shape = CircleShape,
        color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        ),
    ) {
        Box(
            modifier = Modifier
                .combinedClickable(
                    role = Role.Button,
                    onClick = onClick,
                    onLongClickLabel = onLongClickLabel,
                    onLongClick = onLongClick,
                )
                .semantics { selected = active }
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}
