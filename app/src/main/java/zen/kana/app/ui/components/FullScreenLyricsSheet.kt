package zen.kana.app.ui.components

import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import zen.kana.app.R
import zen.kana.app.data.lyrics.LrcParser
import zen.kana.app.data.lyrics.LyricsData
import zen.kana.app.data.lyrics.karaokeWords
import zen.kana.app.data.lyrics.sungWordIndexAt
import zen.kana.app.data.model.Track
import zen.kana.app.data.settings.SettingsManager
import zen.kana.app.ui.motion.KanaMotion
import zen.kana.app.ui.motion.rememberKanaHaptics
import zen.kana.app.ui.theme.KanaAppTheme
import zen.kana.app.ui.theme.Typography
import zen.kana.app.ui.theme.rememberDynamicDominantColor
import zen.kana.app.viewmodel.MusicViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Pause window for manual-scroll-wins: any user drag/fling on the lyrics list
 * suspends auto-scroll for this long, then auto-scroll resumes smoothly.
 */
private const val MANUAL_SCROLL_PAUSE_MS = 4000L

/** Vertical fraction of the viewport where the active lyric line lands. */
private const val ACTIVE_LINE_LANDING_FRACTION = 0.50f

@Composable
fun FullScreenLyricsSheet(
    track: Track,
    lyricsData: LyricsData?,
    viewModel: MusicViewModel,
    isPlaying: Boolean,
    isLoadingTrack: Boolean,
    onPlayPauseClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val haptics = rememberKanaHaptics()
    val colors = KanaAppTheme.colors
    val dominantColor = rememberDynamicDominantColor(track.thumbnailUrlForDisplay(768))
    val baseBg = colors.background
    val lyricsGradient = remember(dominantColor, baseBg, colors.isDark) {
        val topWeight = if (colors.isDark) 0.45f else 0.24f
        val midWeight = if (colors.isDark) 0.20f else 0.10f
        val topTint = androidx.compose.ui.graphics.lerp(baseBg, dominantColor, topWeight)
        val midTint = androidx.compose.ui.graphics.lerp(baseBg, dominantColor, midWeight)
        Brush.verticalGradient(
            0.0f to topTint,
            0.35f to midTint,
            0.70f to baseBg,
            1.0f to baseBg
        )
    }
    /* RenderEffect blur only exists on API 31+; on older devices Modifier.blur is a*/
    /* no-op, so the artwork layer falls back to low alpha (dim color wash).*/
    val supportsRenderBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val sanitizedLyrics = remember(lyricsData) {
        lyricsData?.let { data ->
            val clean = LrcParser.sanitizeLines(data.lines)
            data.copy(lines = clean)
        }
    }

    /* Chord sheet for the current track (loaded async). */
    var chordSheet by remember(track.id, track.title) { mutableStateOf<zen.kana.app.data.chords.ChordRepository.ChordSheet?>(null) }
    LaunchedEffect(track.id, track.title) {
        if (sanitizedLyrics != null) {
            val sheet = withContext(Dispatchers.IO) {
                zen.kana.app.data.chords.ChordRepository.getChordSheet(
                    track.id, track.title, track.artist
                )
            }
            chordSheet = sheet
        }
    }
    /* Peta chord per baris lirik: baris ke-i memakai chord terakhir sebelum
       waktu baris tersebut. Chord "ngikutin suara lagu" — muncul di ATAS
       baris lirik yang sedang dinyanyikan. */
    val chordsByLine = remember(chordSheet, sanitizedLyrics) {
        val sheet = chordSheet
        val lyrics = sanitizedLyrics
        if (sheet == null || lyrics == null) {
            emptyMap<Int, String>()
        } else {
            val map = mutableMapOf<Int, String>()
            val chords = sheet.chords.sortedBy { it.timeMs }
            var ci = 0
            lyrics.lines.forEachIndexed { lineIdx, line ->
                while (ci < chords.size && chords[ci].timeMs <= line.timeMs) ci++
                // Ambil chord terakhir sebelum baris ini.
                if (ci > 0) map[lineIdx] = chords[ci - 1].chord
            }
            map
        }
    }
    val showChords = chordSheet != null && chordsByLine.isNotEmpty()

    val settingsManager = remember { SettingsManager.getInstance() }
    val currentLyricsLanguage by settingsManager.lyricsLanguage.collectAsState()
    var showTranslation by remember { mutableStateOf(true) }
    var showLangPickerDialog by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val isUserDragging by listState.interactionSource.collectIsDraggedAsState()
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var lastDragDeltaY by remember { mutableFloatStateOf(0f) }
    var isDraggingSheet by remember { mutableStateOf(false) }
    var isDismissingSheet by remember { mutableStateOf(false) }

    LaunchedEffect(track.id) {
        dragOffsetY = 0f
        isDraggingSheet = false
        isDismissingSheet = false
    }

    /* Tracks whether the parent asked this sheet to dismiss (exit animation may still*/
    /* be running) so the position collector stops driving highlight/scroll work.*/
    var isDismissRequested by remember { mutableStateOf(false) }
    val latestOnDismiss by rememberUpdatedState(onDismiss)

    val settledDragY by animateFloatAsState(
        targetValue = dragOffsetY,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "lyrics_drag_offset"
    )
    val animatedDragY = if (isDraggingSheet || isDismissingSheet) dragOffsetY else settledDragY

    BackHandler {
        isDismissRequested = true
        latestOnDismiss()
    }

    /* ── Manual-scroll-wins (LANE-B) ─────────────────────────────────────────────*/
    /* Hanya gesture pengguna (drag/fling) yang menandai scroll manual. Scroll dari
       kamera lirik adalah scroll program, jadi TIDAK dihitung sebagai scroll
       pengguna — dulu itu membuat auto-scroll berhenti sendiri 4 detik setiap
       kali kamera bergerak. Setelah drag/fling selesai, auto-scroll dijeda
       MANUAL_SCROLL_PAUSE_MS lalu mengikuti baris aktif lagi. */
    var hadUserDragInSession by remember { mutableStateOf(false) }
    var lastUserScrollAtMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling && hadUserDragInSession) {
                /* Drag + fling selesai → mulai jeda lalu lanjut lagi. */
                hadUserDragInSession = false
                lastUserScrollAtMs = SystemClock.elapsedRealtime()
            }
        }
    }

    LaunchedEffect(isUserDragging) {
        if (isUserDragging) {
            hadUserDragInSession = true
            lastUserScrollAtMs = SystemClock.elapsedRealtime()
        }
    }

    // Offset PER-LAGU (gaya Auvalys): dimuat dari prefs untuk track ini,
    // digeser live lalu disimpan per lagu agar sinkron tetap tersimpan.
    var lyricsOffset by remember(track.id) {
        androidx.compose.runtime.mutableIntStateOf(settingsManager.getTrackLyricsOffset(track.id))
    }
    fun applyLyricsOffset(newValue: Int) {
        val clamped = newValue.coerceIn(-15000, 15000)
        lyricsOffset = clamped
        settingsManager.setTrackLyricsOffset(track.id, clamped)
    }
    val isPlayingNow by viewModel.isPlaying.collectAsState()

    var activeIndex by remember(sanitizedLyrics) {
        mutableIntStateOf(sanitizedLyrics?.getCurrentLineIndex(viewModel.getPositionMs() + lyricsOffset) ?: -1)
    }
    var currentPosMs by remember(sanitizedLyrics) {
        mutableLongStateOf(viewModel.getPositionMs() + lyricsOffset)
    }
    /* Anchor dari playbackPosition (dibaca tiap 250ms), lalu diinterpolasi
       per-frame agar highlight kata bergerak halus 60fps, bukan melompat. */
    val anchorPos = remember { mutableLongStateOf(viewModel.getPositionMs()) }
    val anchorAt = remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }

    LaunchedEffect(sanitizedLyrics, viewModel, isDismissRequested) {
        if (isDismissRequested) return@LaunchedEffect
        viewModel.playbackPosition.collect { posMs ->
            anchorPos.longValue = posMs
            anchorAt.longValue = SystemClock.elapsedRealtime()
        }
    }

    // Interpolasi 60fps: posisi antar-sampel dihitung tiap frame saat playing.
    LaunchedEffect(isPlayingNow, sanitizedLyrics, lyricsOffset, isDismissRequested) {
        if (isDismissRequested) return@LaunchedEffect
        while (true) {
            androidx.compose.runtime.withFrameNanos { }
            val eff = if (isPlayingNow) {
                anchorPos.longValue + (SystemClock.elapsedRealtime() - anchorAt.longValue)
            } else {
                anchorPos.longValue
            }
            val withOffset = (eff + lyricsOffset).coerceAtLeast(0L)
            currentPosMs = withOffset
            val nextIdx = sanitizedLyrics?.getCurrentLineIndex(withOffset) ?: -1
            if (nextIdx != activeIndex) activeIndex = nextIdx
        }
    }

    /* ── Kamera lirik: pengikut kontinu yang mulus ────────────────────────────
       Tiap frame daftar ditarik pelan ke posisi tengah baris aktif memakai
       dispatchRawDelta (delta scroll mentah, sama seperti saat pengguna
       menggulir manual), jadi gerakannya kontinu dan tidak "patah-patah"
       antar baris: kecepatan tinggi saat jauh, lalu melambat mulus.
       Tidak ada scroll mutasi/animasi yang bisa berebut dengan gesture
       pengguna. Manual scroll menjeda kamera MANUAL_SCROLL_PAUSE_MS lalu
       kamera mengikuti baris aktif lagi. */
    LaunchedEffect(sanitizedLyrics, isDismissRequested) {
        if (isDismissRequested) return@LaunchedEffect
        val lines = sanitizedLyrics?.lines ?: emptyList()
        if (lines.isEmpty()) return@LaunchedEffect
        // Pegas kritikal (bukan sekadar pendekatan eksponensial): kecepatan
        // dibawa antar baris sehingga gerak tidak pernah berhenti mendadak
        // saat ganti lirik. Periode 0.55 s terasa seperti fling manual.
        val omega = 2f * Math.PI.toFloat() / 0.55f
        var velocity = 0f
        var lastFrameNs = 0L
        while (true) {
            val nowNs = androidx.compose.runtime.withFrameNanos { it }
            val dtSec = if (lastFrameNs == 0L) 0f
                else ((nowNs - lastFrameNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastFrameNs = nowNs
            if (dtSec <= 0f) continue
            if (isUserDragging) {
                velocity = 0f
                continue
            }
            val paused = lastUserScrollAtMs != 0L &&
                SystemClock.elapsedRealtime() - lastUserScrollAtMs < MANUAL_SCROLL_PAUSE_MS
            if (paused) {
                velocity = 0f
                continue
            }

            val idx = activeIndex
            if (idx < 0 || idx >= lines.size) continue
            val layout = listState.layoutInfo
            val viewportHeight = layout.viewportSize.height
            if (viewportHeight <= 0) continue
            val targetCenter = viewportHeight * ACTIVE_LINE_LANDING_FRACTION
            val info = layout.visibleItemsInfo.firstOrNull { it.index == idx }
            if (info == null) {
                velocity = 0f
                val firstIdx = layout.visibleItemsInfo.firstOrNull()?.index ?: 0
                val lastIdx = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
                val linesAway = when {
                    idx > lastIdx -> idx - lastIdx
                    idx < firstIdx -> firstIdx - idx
                    else -> 0
                }
                if (linesAway > 10) {
                    // Jauh (seek / ganti lagu): lompat dekat target.
                    try {
                        listState.scrollToItem(idx)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        coroutineContext.ensureActive()
                    }
                } else {
                    // Dekat: susulkan cepat tapi tetap mulus (jangan lompat).
                    val direction = if (idx > lastIdx) 1f else -1f
                    val speedFactor = (dtSec / 0.016f).coerceIn(0.5f, 1.5f)
                    listState.dispatchRawDelta(direction * viewportHeight * 0.10f * speedFactor)
                }
            } else {
                val delta = (info.offset + info.size / 2f) - targetCenter
                if (kotlin.math.abs(delta) <= 0.05f && kotlin.math.abs(velocity) < 2f) {
                    velocity = 0f
                    continue
                }
                // Redaman kritikal: a = ω²·x − 2ω·v
                val accel = omega * omega * delta - 2f * omega * velocity
                velocity = (velocity + accel * dtSec).coerceIn(-6000f, 6000f)
                listState.dispatchRawDelta(velocity * dtSec)
            }
        }
    }

    val isAtTop by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        }
    }
    val lyricsNestedScroll = remember(listState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && dragOffsetY > 0f) {
                    val nextOffset = (dragOffsetY + available.y).coerceAtLeast(0f)
                    val consumedY = nextOffset - dragOffsetY
                    dragOffsetY = nextOffset
                    lastDragDeltaY = available.y
                    isDraggingSheet = nextOffset > 0f
                    return Offset(0f, consumedY)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f && isAtTop) {
                    isDraggingSheet = true
                    lastDragDeltaY = available.y
                    dragOffsetY = (dragOffsetY + available.y).coerceAtLeast(0f)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (dragOffsetY > 0f) {
                    val shouldDismiss = dragOffsetY > 100f || available.y > 600f || (dragOffsetY > 34f && lastDragDeltaY > 12f)
                    isDraggingSheet = false
                    lastDragDeltaY = 0f
                    if (shouldDismiss) {
                        isDismissingSheet = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        isDismissRequested = true
                        latestOnDismiss()
                    } else {
                        dragOffsetY = 0f
                    }
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val currentY = animatedDragY.coerceAtLeast(0f)
                val dismissProgress = (currentY / 540f).coerceIn(0f, 1f)
                translationY = currentY
                alpha = 1f - (dismissProgress * 0.16f)
            }
            .background(baseBg)
            .nestedScroll(lyricsNestedScroll)
            .pointerInput(isAtTop) {
                detectVerticalDragGestures(
                    onDragStart = {
                        isDraggingSheet = true
                        lastDragDeltaY = 0f
                    },
                    onDragEnd = {
                        val shouldDismiss = dragOffsetY > 100f || (dragOffsetY > 34f && lastDragDeltaY > 12f)
                        isDraggingSheet = false
                        lastDragDeltaY = 0f
                        if (shouldDismiss) {
                            isDismissingSheet = true
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            isDismissRequested = true
                            latestOnDismiss()
                        } else {
                            dragOffsetY = 0f
                        }
                    },
                    onDragCancel = {
                        isDraggingSheet = false
                        dragOffsetY = 0f
                        lastDragDeltaY = 0f
                    },
                    onVerticalDrag = { change, dragAmount ->
                        if (isAtTop && (dragAmount > 0 || dragOffsetY > 0f)) {
                            lastDragDeltaY = dragAmount
                            dragOffsetY = (dragOffsetY + dragAmount).coerceAtLeast(0f)
                            change.consume()
                        }
                    }
                )
            }
    ) {
        /* ── Blurred artwork backdrop (LANE-B) ───────────────────────────────────*/
        /* Blur lives on the BACKGROUND image only (never per lyric line). The layer*/
        /* is scaled up so RenderEffect blur doesn't sample transparent edges; on*/
        /* API < 31 (no RenderEffect) the low alpha keeps it a subtle color wash.*/
        AsyncImage(
            model = track.thumbnailUrlForDisplay(384),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = 1.25f
                    scaleY = 1.25f
                    alpha = if (supportsRenderBlur) 0.9f else 0.28f
                }
                .blur(28.dp)
        )
        /* Dark scrim to keep text contrast (dark background per spec).*/
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(baseBg.copy(alpha = 0.55f))
        )
        /* Dominant-color gradient on top ties the backdrop to the theme.*/
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer { alpha = 0.78f }
                .background(lyricsGradient)
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = {
                                isDraggingSheet = true
                                lastDragDeltaY = 0f
                            },
                            onDragEnd = {
                                val shouldDismiss = dragOffsetY > 90f || (dragOffsetY > 30f && lastDragDeltaY > 11f)
                                isDraggingSheet = false
                                lastDragDeltaY = 0f
                                if (shouldDismiss) {
                                    isDismissingSheet = true
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    isDismissRequested = true
                                    latestOnDismiss()
                                } else {
                                    dragOffsetY = 0f
                                }
                            },
                            onDragCancel = {
                                isDraggingSheet = false
                                dragOffsetY = 0f
                                lastDragDeltaY = 0f
                            },
                            onVerticalDrag = { change, dragAmount ->
                                if (dragAmount > 0 || dragOffsetY > 0f) {
                                    lastDragDeltaY = dragAmount
                                    dragOffsetY = (dragOffsetY + dragAmount).coerceAtLeast(0f)
                                    change.consume()
                                }
                            }
                        )
                    },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(colors.textMuted.copy(alpha = 0.36f))
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = "Collapse Lyrics",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(30.dp)
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = track.title,
                            style = Typography.titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = track.artist,
                            style = Typography.bodySmall.copy(fontSize = 12.sp),
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }

                    IconButton(
                        onClick = {
                            try {
                                val shareText = if (sanitizedLyrics != null && sanitizedLyrics.lines.isNotEmpty()) {
                                    val snippet = sanitizedLyrics.lines.take(8).joinToString("\n") { it.text }
                                    "${track.title} - ${track.artist}\n\n$snippet\n\n${track.url}"
                                } else {
                                    "${track.title} - ${track.artist}: ${track.url}"
                                }
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                    type = "text/plain"
                                }
                                val chooser = Intent.createChooser(intent, "Bagikan Lirik").apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(chooser)
                            } catch (_: Exception) {}
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Options",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            // Kontrol sinkron lirik — selalu terlihat di atas daftar lirik.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.card)
                        .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                        .clickable { applyLyricsOffset(lyricsOffset - 1000) }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) { Text("−1s", style = Typography.labelMedium, color = colors.textPrimary) }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Sinkron " + (if (lyricsOffset == 0) "0s" else
                        ((if (lyricsOffset > 0) "+" else "") + "%.1fs".format(lyricsOffset / 1000f))),
                    style = Typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (lyricsOffset == 0) colors.textMuted else colors.accent
                )
                Spacer(modifier = Modifier.width(12.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.card)
                        .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                        .clickable { applyLyricsOffset(lyricsOffset + 1000) }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) { Text("+1s", style = Typography.labelMedium, color = colors.textPrimary) }
                if (lyricsOffset != 0) {
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        "Reset",
                        style = Typography.labelMedium,
                        color = colors.accent,
                        modifier = Modifier
                            .clickable { applyLyricsOffset(0) }
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                    )
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                /* contentPadding top = 40% viewport - half a line block → the active*/
                /* line lands at ~40% from the top after animateScrollToItem.*/
                /* Bottom padding = full viewport so the LAST line can land there too.*/
                val viewportHeight = maxHeight
                val approxLineBlock = 44.dp
                val lyricsTopPadding = (viewportHeight * ACTIVE_LINE_LANDING_FRACTION - approxLineBlock / 2f)
                    .coerceAtLeast(24.dp)
                val lyricsBottomPadding = viewportHeight

                if (sanitizedLyrics == null || sanitizedLyrics.lines.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.player_lyrics_unavailable),
                            style = Typography.titleMedium,
                            color = colors.textMuted
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            top = lyricsTopPadding,
                            bottom = lyricsBottomPadding
                        ),
                        verticalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        itemsIndexed(
                            items = sanitizedLyrics.lines,
                            key = { idx, item -> "${idx}_${item.timeMs}" }
                        ) { index, line ->
                            /* ── 3-state line styling (LANE-B) ───────────────────*/
                            /* ACTIVE / UPCOMING / PASSED, derived from signed*/
                            /* distance to activeIndex. No per-line blur (expensive &*/
                            /* janky) — only graphicsLayer alpha/scale, computed once*/
                            /* per line per frame. Unsynced lyrics (activeIndex stays*/
                            /* -1) render every line uniform and readable, with no*/
                            /* moving highlight and no tap-to-seek (timeMs is 0).*/
                            val isUnsynced = !sanitizedLyrics.isSynced
                            val distance = index - activeIndex
                            val isActive = distance == 0
                            val targetAlpha = when {
                                isUnsynced -> 0.92f
                                isActive -> 1.0f
                                distance > 0 -> 0.35f  /* upcoming*/
                                else -> 0.25f          /* passed (dimmer + smaller)*/
                            }
                            val targetScale = when {
                                isUnsynced -> 1.0f
                                isActive -> 1.0f
                                distance > 0 -> 0.85f
                                else -> 0.78f
                            }

                            /* Effects (opacity/color) → tween, no overshoot.*/
                            val lineAlpha by animateFloatAsState(
                                targetValue = targetAlpha,
                                animationSpec = tween(240, easing = FastOutSlowInEasing),
                                label = "lyrics_line_alpha"
                            )
                            /* Spatial (scale/offset) → spring.*/
                            val lineScale by animateFloatAsState(
                                targetValue = targetScale,
                                animationSpec = KanaMotion.spatialSpring(),
                                label = "lyrics_line_scale"
                            )
                            val lineOffsetX by animateFloatAsState(
                                targetValue = if (isActive) 6f else 0f,
                                animationSpec = KanaMotion.spatialSpring(),
                                label = "lyrics_line_offset_x"
                            )

                            val textColor by animateColorAsState(
                                targetValue = if (isActive) colors.textPrimary else colors.textSecondary,
                                animationSpec = tween(240, easing = FastOutSlowInEasing),
                                label = "lyrics_color"
                            )

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer {
                                        alpha = lineAlpha
                                        scaleX = lineScale
                                        scaleY = lineScale
                                        translationX = lineOffsetX
                                    }
                                    .clickable(enabled = sanitizedLyrics.isSynced) {
                                        /* Tap-to-seek only for synced lyrics; unsynced
                                           lines carry timeMs = 0 so seeking would rewind
                                           to the song start.*/
                                        haptics.tick()
                                        viewModel.seekTo(line.timeMs)
                                    }
                                     .padding(vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                             ) {
                                /* Chord di ATAS baris lirik — tampil bila ada chord sheet
                                   untuk lagu ini dan baris ke-i punya chord terkait. */
                                if (showChords && isActive) {
                                    chordsByLine[index]?.let { chordName ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(colors.accent.copy(alpha = 0.14f))
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = chordName,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = colors.accent,
                                                letterSpacing = 0.5.sp
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(6.dp))
                                    }
                                }
                                val nextLineStartMs = sanitizedLyrics.lines.getOrNull(index + 1)?.timeMs
                                val karaokeWords = remember(line, nextLineStartMs) {
                                    line.karaokeWords(nextLineStartMs)
                                }
                                if (!isUnsynced && karaokeWords.isNotEmpty() && currentPosMs >= line.timeMs - 200L) {
                                    /* Karaoke per-kata berbasis waktu murni: mengikuti tiap
                                       kata sesuai lirik, juga untuk baris yang sudah lewat
                                       (bukan hanya baris aktif). derivedStateOf: recompose
                                       hanya saat indeks kata berubah, bukan tiap frame. */
                                    val sungIndex by remember(karaokeWords) {
                                        derivedStateOf { karaokeWords.sungWordIndexAt(currentPosMs) }
                                    }
                                    val wordAnnotated = buildAnnotatedString {
                                        karaokeWords.forEachIndexed { wi, word ->
                                            val sung = wi <= sungIndex
                                            withStyle(
                                                SpanStyle(
                                                    color = when {
                                                        sung && isActive -> colors.textPrimary
                                                        sung -> colors.textSecondary
                                                        else -> colors.textMuted.copy(alpha = 0.55f)
                                                    },
                                                    fontWeight = FontWeight.ExtraBold
                                                )
                                            ) { append(word.text) }
                                        }
                                    }
                                     Text(
                                         text = wordAnnotated,
                                         fontSize = 27.sp,
                                         lineHeight = 38.sp,
                                         textAlign = TextAlign.Center,
                                         modifier = Modifier.fillMaxWidth()
                                     )
                                 } else {
                                     Text(
                                         text = line.text,
                                         fontSize = 27.sp,
                                         fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Bold,
                                         color = textColor,
                                         lineHeight = 38.sp,
                                         textAlign = TextAlign.Center,
                                         modifier = Modifier.fillMaxWidth()
                                     )
                                 }

                                 if (!line.romanization.isNullOrBlank()) {
                                      Spacer(modifier = Modifier.height(3.dp))
                                      Text(
                                          text = line.romanization!!,
                                          fontSize = 15.sp,
                                          fontWeight = FontWeight.Medium,
                                          fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                                          color = if (isActive) colors.textSecondary else colors.textSecondary.copy(alpha = 0.45f),
                                          lineHeight = 21.sp,
                                          textAlign = TextAlign.Center,
                                          modifier = Modifier.fillMaxWidth()
                                      )
                                 }

                                 if (showTranslation && !line.translation.isNullOrBlank()) {
                                      Spacer(modifier = Modifier.height(4.dp))
                                      Text(
                                          text = line.translation!!,
                                          fontSize = 16.sp,
                                          fontWeight = FontWeight.Medium,
                                          color = if (isActive) colors.textSecondary else colors.textSecondary.copy(alpha = 0.45f),
                                          lineHeight = 22.sp,
                                          textAlign = TextAlign.Center,
                                          modifier = Modifier.fillMaxWidth()
                                      )
                                 }
                            }
                        }

                        item {
                            Spacer(modifier = Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Sinkron lirik",
                                    style = Typography.labelMedium,
                                    color = colors.textMuted
                                )
                                // Mundurkan lirik (−1s)
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(colors.card)
                                        .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                                        .clickable { applyLyricsOffset(lyricsOffset - 1000) }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) { Text("−1s", style = Typography.labelMedium, color = colors.textPrimary) }
                                Text(
                                    text = (if (lyricsOffset == 0) "0s" else
                                        ((if (lyricsOffset > 0) "+" else "") + "%.1fs".format(lyricsOffset / 1000f))),
                                    style = Typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (lyricsOffset == 0) colors.textMuted else colors.accent
                                )
                                // Majukan lirik (+1s)
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(colors.card)
                                        .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                                        .clickable { applyLyricsOffset(lyricsOffset + 1000) }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) { Text("+1s", style = Typography.labelMedium, color = colors.textPrimary) }
                                if (lyricsOffset != 0) {
                                    Text(
                                        "Reset",
                                        style = Typography.labelMedium,
                                        color = colors.accent,
                                        modifier = Modifier
                                            .clickable { applyLyricsOffset(0) }
                                            .padding(horizontal = 4.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }

                        item {
                            Spacer(modifier = Modifier.height(16.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                /* Provider badge: which source supplied these lyrics. */
                                sanitizedLyrics?.providerName?.let { providerName ->
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(20.dp))
                                            .background(colors.accent.copy(alpha = 0.16f))
                                            .border(1.dp, colors.accent.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
                                            .padding(horizontal = 14.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Dns,
                                            contentDescription = "Provider",
                                            tint = colors.textPrimary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = providerName + if (sanitizedLyrics.isSynced) " · Synced" else " · Plain",
                                            style = Typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                                            color = colors.textPrimary
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(colors.card)
                                        .border(1.dp, colors.border, RoundedCornerShape(20.dp))
                                        .clickable {
                                            try {
                                                val shareText = "${track.title} - ${track.artist}\n${track.url}"
                                                val intent = Intent(Intent.ACTION_SEND).apply {
                                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                                    type = "text/plain"
                                                }
                                                val chooser = Intent.createChooser(intent, "Bagikan").apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                context.startActivity(chooser)
                                            } catch (_: Exception) {}
                                        }
                                        .padding(horizontal = 16.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Share,
                                        contentDescription = "Share",
                                        tint = colors.textPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.player_share),
                                        style = Typography.labelMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                                        color = colors.textPrimary
                                    )
                                }

                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(if (showTranslation) colors.textPrimary else colors.card)
                                        .border(1.dp, if (showTranslation) colors.textPrimary else colors.border, RoundedCornerShape(20.dp))
                                        .clickable { showTranslation = !showTranslation }
                                        .padding(horizontal = 14.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Translate,
                                        contentDescription = "Translation",
                                        tint = if (showTranslation) colors.background else colors.textPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "${stringResource(R.string.player_translate_lyrics)} · ${currentLyricsLanguage.deeplCode.uppercase()}",
                                        style = Typography.labelMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                                        color = if (showTranslation) colors.background else colors.textPrimary
                                    )
                                }

                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(colors.card)
                                        .border(1.dp, colors.border, RoundedCornerShape(20.dp))
                                        .clickable { showLangPickerDialog = true }
                                        .padding(horizontal = 14.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = currentLyricsLanguage.displayName.substringBefore(" ("),
                                        style = Typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                                        color = colors.textPrimary
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(28.dp))
                        }
                    }
                }
            }

            LyricsBottomControls(
                track = track,
                viewModel = viewModel,
                isPlaying = isPlaying,
                isLoadingTrack = isLoadingTrack,
                onPlayPauseClick = onPlayPauseClick
            )
        }
    }

    if (showLangPickerDialog) {
        LyricsLanguagePickerDialog(
            currentLyricsLanguage = currentLyricsLanguage,
            onSelectLanguage = { selected ->
                settingsManager.setLyricsLanguage(selected)
                showTranslation = true
                viewModel.retranslateActiveLyrics(sanitizedLyrics, selected)
                showLangPickerDialog = false
            },
            onDismiss = { showLangPickerDialog = false }
        )
    }
}

@Composable
private fun LyricsBottomControls(
    track: Track,
    viewModel: MusicViewModel,
    isPlaying: Boolean,
    isLoadingTrack: Boolean,
    onPlayPauseClick: () -> Unit
) {
    val colors = KanaAppTheme.colors
    val currentPositionMs by viewModel.playbackPosition.collectAsState()
    val durationMs by viewModel.duration.collectAsState()

    val effectiveDuration = if (durationMs > 0) durationMs else (track.durationSeconds * 1000L).coerceAtLeast(1L)
    val progress = (currentPositionMs.toFloat() / effectiveDuration.toFloat()).coerceIn(0f, 1f)

    var isDragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }

    val displayProgress = if (isDragging) dragProgress else progress
    val displayCurrentMs = if (isDragging) (dragProgress * effectiveDuration).toLong() else currentPositionMs

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 20.dp)
    ) {
        Slider(
            value = displayProgress,
            onValueChange = { newProgress ->
                isDragging = true
                dragProgress = newProgress
            },
            onValueChangeFinished = {
                viewModel.seekTo((dragProgress * effectiveDuration).toLong())
                isDragging = false
            },
            colors = SliderDefaults.colors(
                thumbColor = colors.textPrimary,
                activeTrackColor = colors.textPrimary,
                inactiveTrackColor = colors.border
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatMs(displayCurrentMs),
                style = Typography.bodySmall,
                color = colors.textMuted
            )
            Text(
                text = formatMs(effectiveDuration),
                style = Typography.bodySmall,
                color = colors.textMuted
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(colors.textPrimary),
                contentAlignment = Alignment.Center
            ) {
                if (isLoadingTrack) {
                    CircularProgressIndicator(
                        color = colors.background,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(28.dp)
                    )
                } else {
                    IconButton(
                        onClick = onPlayPauseClick,
                        modifier = Modifier.size(64.dp)
                    ) {
                        Icon(
                            painter = if (isPlaying) painterResource(R.drawable.ic_kana_pause) else painterResource(R.drawable.ic_kana_play),
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = colors.background,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun formatMs(ms: Long): String {
    if (ms <= 0) return "00:00"
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format("%02d:%02d", minutes, seconds)
}
