package chimahon.novel.audiobook

import android.widget.Toast
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import tachiyomi.domain.library.service.NovelLibraryPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.math.roundToInt

@Composable
internal fun AudiobookSpeedControl(speed: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val percent = (speed * 100).roundToInt()
    val hint = "Hold to make default"
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = { onChange((percent - 5).coerceAtLeast(50) / 100f) },
            enabled = percent > 50,
            modifier = Modifier.weight(1f),
        ) {
            Icon(Icons.Default.Remove, contentDescription = "Decrease speed", modifier = Modifier.size(16.dp))
        }
        Box(
            modifier = Modifier.heightIn(min = 48.dp).combinedClickable(
                role = Role.Button,
                onClick = { Toast.makeText(context, hint, Toast.LENGTH_SHORT).show() },
                onLongClickLabel = "Make default audiobook speed",
                onLongClick = {
                    Injekt.get<NovelLibraryPreferences>().audiobookDefaultSpeed().set(speed)
                    Toast.makeText(context, "Default audiobook speed: ${speed}×", Toast.LENGTH_SHORT).show()
                },
            ),
            contentAlignment = Alignment.Center,
        ) {
            Text("${speed}×", style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
        IconButton(
            onClick = { onChange((percent + 5).coerceAtMost(300) / 100f) },
            enabled = percent < 300,
            modifier = Modifier.weight(1f),
        ) {
            Icon(Icons.Default.Add, contentDescription = "Increase speed", modifier = Modifier.size(16.dp))
        }
    }
}
