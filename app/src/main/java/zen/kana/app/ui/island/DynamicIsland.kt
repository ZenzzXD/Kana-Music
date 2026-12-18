package zen.kana.app.ui.island

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import zen.kana.app.data.island.IslandLyricsData
import zen.kana.app.data.lyrics.LyricsData
import zen.kana.app.data.model.Track
import zen.kana.app.data.settings.SettingsManager
import zen.kana.app.ui.theme.KanaAppTheme
import zen.kana.app.viewmodel.MusicViewModel

enum class IslandMode(val key: String) {
    PLAYER("player"),
    LYRICS("lyrics"),
    KARAOKE("karaoke");

    fun next(reverse: Boolean = false): IslandMode {
        val values = entries
        return values[(ordinal + (if (reverse) values.size - 1 else 1)) % values.size]
    }

    companion object {
        fun fromKey(key: String?): IslandMode = entries.firstOrNull { it.key == key } ?: PLAYER
    }
}

private val IslandBackground = Color(0xF20A0A0F)
private val IslandRim = Color.White.copy(alpha = 0.16f)
private val IslandInk = Color(0xFF0A0A0F)

private fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t

@Composable
fun DynamicIslandHost(viewModel: MusicViewModel, modifier: Modifier = Modifier) {
    val track by viewModel.currentTrack.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val isBuffering by viewModel.isLoadingTrack.collectAsState()
    val positionMs by viewModel.playbackPosition.collectAsState()
    val durationMs by viewModel.duration.collectAsState()
    val lyrics by viewModel.currentLyrics.collectAsState()
    val playerExpanded by viewModel.isPlayerExpanded.collectAsState()
    val settings = remember { SettingsManager.getInstance() }
    val islandEnabled by settings.islandEnabled.collectAsState()

    AnimatedVisibility(
        visible = track != null && !playerExpanded && islandEnabled,
        enter = fadeIn(tween(220)) + slideInVertically(tween(260)) { -it },
        exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { -it },
        modifier = modifier
    ) {
        val active = track
        if (active != null) {
            DynamicIsland(
                track = active,
                isPlaying = isPlaying,
                isBuffering = isBuffering,
                positionMs = positionMs,
                durationMs = if (durationMs > 0L) durationMs else active.durationSeconds * 1000L,
                lyrics = lyrics,
                onTogglePlayPause = { viewModel.togglePlayPause() },
                onNext = { viewModel.skipNext() },
                onPrevious = { viewModel.skipPrevious() },
                onSeek = { viewModel.seekTo(it) }
            )
        }
    }
}

@Composable
fun DynamicIsland(
    track: Track,
    isPlaying: Boolean,
    isBuffering: Boolean,
    positionMs: Long,
    durationMs: Long,
    lyrics: LyricsData?,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    isExpanded: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null
) {
    val accent = KanaAppTheme.colors.accent
    val settings = remember { SettingsManager.getInstance() }
    val savedMode by settings.islandMode.collectAsState()
    var internalExpanded by remember { mutableStateOf(false) }
    val expanded = isExpanded ?: internalExpanded
    val setExpanded: (Boolean) -> Unit = { value ->
        if (onExpandedChange != null) onExpandedChange(value) else internalExpanded = value
    }
    var mode by remember(savedMode) { mutableStateOf(IslandMode.fromKey(savedMode)) }

    val islandLyrics = remember(lyrics) { lyrics?.let { IslandLyricsData.from(it) } }
    val hasModes = islandLyrics != null && !islandLyrics.isEmpty && islandLyrics.synced
    val effectiveMode = if (hasModes) mode else IslandMode.PLAYER
    val effectiveSec = islandLyrics?.effectiveSec(positionMs) ?: 0.0
    val currentIdx = islandLyrics?.indexAt(effectiveSec) ?: -1
    val currentLyricText = islandLyrics
        ?.lines
        ?.getOrNull(currentIdx)
        ?.takeIf { !it.isBlank }
        ?.text
        ?.trim()

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val cap = maxWidth - 24.dp
        val targetWidth = if (expanded) minOf(352.dp, cap) else minOf(238.dp, cap)
        val width by animateDpAsState(
            targetValue = targetWidth,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "island_width"
        )
        val shape = RoundedCornerShape(if (expanded) 30.dp else 24.dp)
        val interaction = remember { MutableInteractionSource() }

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .width(width)
                .clip(shape)
                .background(IslandBackground)
                .border(0.8.dp, IslandRim, shape)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    enabled = !expanded
                ) { setExpanded(true) }
                .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
                .padding(horizontal = 12.dp, vertical = 9.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = track.thumbnailUrlForDisplay(96),
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.1f))
                )
                Spacer(modifier = Modifier.width(9.dp))
                EqualizerBars(
                    isPlaying = isPlaying,
                    isBuffering = isBuffering,
                    accent = accent,
                    alpha = 1f,
                    modifier = Modifier
                        .width(20.dp)
                        .height(15.dp)
                )
                Spacer(modifier = Modifier.width(9.dp))
                Text(
                    text = if (hasModes && effectiveMode != IslandMode.PLAYER) {
                        currentLyricText ?: track.title
                    } else {
                        track.title
                    },
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(180)),
                exit = shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeOut(tween(120))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 11.dp)
                    ) {
                        AsyncImage(
                            model = track.thumbnailUrlForDisplay(160),
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(Color.White.copy(alpha = 0.1f))
                        )
                        Spacer(modifier = Modifier.width(11.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track.artist,
                                color = Color.White.copy(alpha = 0.66f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { setExpanded(false) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowUp,
                                contentDescription = "Minimize",
                                tint = Color.White.copy(alpha = 0.8f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    if (hasModes) {
                        Spacer(modifier = Modifier.height(9.dp))
                        IslandModePill(
                            mode = effectiveMode,
                            onSelect = {
                                mode = it
                                settings.setIslandMode(it.key)
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    when (effectiveMode) {
                        IslandMode.PLAYER -> IslandPlayerZone(
                            positionMs = positionMs,
                            durationMs = durationMs,
                            onSeek = onSeek
                        )
                        IslandMode.LYRICS -> IslandLyricsZone(
                            data = islandLyrics!!,
                            positionMs = positionMs
                        )
                        IslandMode.KARAOKE -> IslandKaraokeZone(
                            data = islandLyrics!!,
                            positionMs = positionMs
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onPrevious, modifier = Modifier.size(38.dp)) {
                            Icon(
                                imageVector = Icons.Default.SkipPrevious,
                                contentDescription = "Previous",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                                .clickable(onClick = onTogglePlayPause),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isBuffering) {
                                CircularProgressIndicator(
                                    color = IslandInk,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(17.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = IslandInk,
                                    modifier = Modifier.size(23.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        IconButton(onClick = onNext, modifier = Modifier.size(38.dp)) {
                            Icon(
                                imageVector = Icons.Default.SkipNext,
                                contentDescription = "Next",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IslandModePill(mode: IslandMode, onSelect: (IslandMode) -> Unit) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.15f))
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        IslandMode.entries.forEach { entry ->
            val selected = entry == mode
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (selected) Color.White else Color.Transparent)
                    .clickable { onSelect(entry) }
                    .padding(horizontal = 10.dp, vertical = 3.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = when (entry) {
                        IslandMode.PLAYER -> "\u25b6"
                        IslandMode.LYRICS -> "\u2261"
                        IslandMode.KARAOKE -> "Aa"
                    },
                    color = if (selected) IslandInk else Color.White.copy(alpha = 0.75f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun IslandPlayerZone(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = positionMs.toFloat().coerceIn(0f, durationMs.coerceAtLeast(1L).toFloat()),
            onValueChange = { onSeek(it.toLong()) },
            valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White.copy(alpha = 0.85f),
                inactiveTrackColor = Color.White.copy(alpha = 0.24f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = formatIslandTime(positionMs),
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 11.sp
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "-" + formatIslandTime((durationMs - positionMs).coerceAtLeast(0L)),
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun IslandLyricsZone(data: IslandLyricsData, positionMs: Long) {
    val idx = data.indexAt(data.effectiveSec(positionMs))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp),
        verticalArrangement = Arrangement.Center
    ) {
        for (i in (idx - 1)..(idx + 2)) {
            if (i !in data.lines.indices) continue
            val distance = abs(i - idx).toFloat()
            val near = (1f - distance).coerceIn(0f, 1f)
            val line = data.lines[i]
            Text(
                text = if (line.isBlank) "\u266a" else line.text.trim(),
                fontSize = lerpF(11.5f, 14.5f, near).sp,
                fontWeight = if (near > 0.5f) FontWeight.Bold else FontWeight.Medium,
                color = Color.White.copy(
                    alpha = lerpF(80f, 255f, near) / 255f * (1.6f - distance).coerceIn(0f, 1f)
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun IslandKaraokeZone(data: IslandLyricsData, positionMs: Long) {
    val eff = data.effectiveSec(positionMs)
    val idx = data.indexAt(eff)
    val line = data.lines.getOrNull(idx)?.takeIf { !it.isBlank }?.text?.trim().orEmpty().ifEmpty { "\u266a" }
    val fill = if (idx >= 0) data.fillFor(idx, eff) else 0f
    val next = data.lines.getOrNull(idx + 1)?.takeIf { !it.isBlank }?.text?.trim()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                text = line,
                color = Color.White.copy(alpha = 0.31f),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = line,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.drawWithContent {
                    clipRect(right = size.width * fill.coerceIn(0f, 1f)) {
                        this@drawWithContent.drawContent()
                    }
                }
            )
        }
        if (!next.isNullOrBlank()) {
            Text(
                text = next,
                color = Color.White.copy(alpha = 0.47f),
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EqualizerBars(
    isPlaying: Boolean,
    isBuffering: Boolean,
    accent: Color,
    alpha: Float,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "island_bars")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "island_bars_phase"
    )
    val accentB = lerp(accent, Color.White, 0.45f)
    Canvas(modifier = modifier) {
        val count = 4
        val barW = size.width / (1.7f * count)
        val gap = if (count > 1) (size.width - count * barW) / (count - 1) else 0f
        val seconds = phase * 1.4f
        for (i in 0 until count) {
            val factor = if (!isPlaying || isBuffering) {
                0.22f
            } else {
                val d = seconds
                val d2 = i.toDouble()
                (
                    ((sin(((0.9 * d2) + 2.8) * d + (d2 * 1.7)).toFloat() + 1f) * 0.5f * 0.65f) +
                        ((sin((1.7 * d) + (d2 * 2.3)).toFloat() + 1f) * 0.5f * 0.35f)
                    ) * 0.75f + 0.25f
            }
            val barH = factor * size.height
            drawRoundRect(
                color = lerp(accent, accentB, i / (count - 1f)).copy(alpha = alpha),
                topLeft = Offset(i * (barW + gap), (size.height - barH) / 2f),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW / 2f)
            )
        }
    }
}

private fun formatIslandTime(ms: Long): String {
    val seconds = (ms.coerceAtLeast(0L) / 1000L)
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
