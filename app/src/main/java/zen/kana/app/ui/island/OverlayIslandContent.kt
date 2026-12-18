package zen.kana.app.ui.island

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import zen.kana.app.data.lyrics.LyricsData
import zen.kana.app.data.model.Track

/**
 * State jembatan untuk island overlay di luar aplikasi: controller
 * memperbarui field di sini dan Compose membaca snapshot-nya.
 */
class IslandOverlayState {
    var track by mutableStateOf<Track?>(null)
    var isPlaying by mutableStateOf(false)
    var isBuffering by mutableStateOf(false)
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var lyrics by mutableStateOf<LyricsData?>(null)
    var expanded by mutableStateOf(false)

    var positionProvider: (() -> Long)? = null
    var onTogglePlayPause: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onPrevious: (() -> Unit)? = null
    var onSeek: ((Long) -> Unit)? = null
}

@Composable
fun OverlayIslandContent(
    holder: IslandOverlayState,
    onDrag: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    onExpandChange: (Boolean) -> Unit
) {
    val track = holder.track ?: return

    LaunchedEffect(holder.isPlaying, holder.expanded) {
        while (holder.isPlaying || holder.expanded) {
            holder.positionMs = holder.positionProvider?.invoke() ?: holder.positionMs
            withFrameNanos { }
        }
    }

    Box(
        modifier = Modifier.pointerInput(Unit) {
            detectDragGestures(
                onDrag = { change, amount ->
                    change.consume()
                    onDrag(amount.x, amount.y)
                },
                onDragEnd = onDragEnd,
                onDragCancel = onDragEnd
            )
        }
    ) {
        DynamicIsland(
            track = track,
            isPlaying = holder.isPlaying,
            isBuffering = holder.isBuffering,
            positionMs = holder.positionMs,
            durationMs = holder.durationMs,
            lyrics = holder.lyrics,
            onTogglePlayPause = { holder.onTogglePlayPause?.invoke() },
            onNext = { holder.onNext?.invoke() },
            onPrevious = { holder.onPrevious?.invoke() },
            onSeek = { holder.onSeek?.invoke(it) },
            isExpanded = holder.expanded,
            onExpandedChange = { expanded ->
                holder.expanded = expanded
                onExpandChange(expanded)
            }
        )
    }
}
