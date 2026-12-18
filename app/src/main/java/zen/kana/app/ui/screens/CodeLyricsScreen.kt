package zen.kana.app.ui.screens

import androidx.activity.compose.BackHandler
import android.content.Intent
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import java.io.File
import zen.kana.app.R
import zen.kana.app.data.codelyrics.CodeLyricsCompiler
import zen.kana.app.data.codelyrics.CodeLyricsVideoExporter
import zen.kana.app.data.model.Track
import zen.kana.app.ui.theme.KanaAppTheme
import zen.kana.app.ui.theme.Typography
import zen.kana.app.viewmodel.CodeLyricsExportPhase
import zen.kana.app.viewmodel.CodeLyricsExportState
import zen.kana.app.viewmodel.CodeLyricsUiState
import zen.kana.app.viewmodel.CodeLyricsViewModel
import zen.kana.app.viewmodel.MusicViewModel

@Composable
fun CodeLyricsScreen(
    viewModel: MusicViewModel,
    codeViewModel: CodeLyricsViewModel,
    modifier: Modifier = Modifier
) {
    val colors = KanaAppTheme.colors
    val selectedTrack by codeViewModel.selectedTrack.collectAsState()
    val exportState by codeViewModel.exportState.collectAsState()
    val selectedFps by codeViewModel.selectedFps.collectAsState()
    val selectedRange by codeViewModel.range.collectAsState()
    val rangeMax by codeViewModel.rangeMaxSeconds.collectAsState()
    val exportDark by codeViewModel.exportDark.collectAsState()
    val context = LocalContext.current
    val shareVideo: (File) -> Unit = remember(context) {
        { file ->
            runCatching {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "video/mp4"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, null))
            }
        }
    }
    var lastTrack by remember { mutableStateOf<Track?>(null) }
    LaunchedEffect(selectedTrack) {
        if (selectedTrack != null) lastTrack = selectedTrack
    }
    val shownTrack = selectedTrack ?: lastTrack

    BackHandler(enabled = selectedTrack != null) {
        codeViewModel.dismiss()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        AnimatedContent(
            targetState = selectedTrack != null,
            transitionSpec = {
                (fadeIn(tween(240))).togetherWith(fadeOut(tween(160)))
            },
            label = "code_lyrics_stage"
        ) { hasSelection ->
            if (hasSelection && shownTrack != null) {
                CodeLyricsCodePane(
                    track = shownTrack,
                    codeViewModel = codeViewModel,
                    musicViewModel = viewModel,
                    exportState = exportState,
                    selectedFps = selectedFps,
                    rangeStart = selectedRange.first,
                    rangeEnd = selectedRange.last,
                    rangeMax = rangeMax,
                    exportDark = exportDark,
                    onSelectFps = codeViewModel::selectFps,
                    onSelectRange = codeViewModel::setRange,
                    onSelectExportTheme = codeViewModel::selectExportTheme,
                    onPreviewFrom = { positionMs -> shownTrack?.let { viewModel.previewTrackAt(it, positionMs) } },
                    onExport = { codeViewModel.exportVideo() },
                    onCancelExport = codeViewModel::cancelExport,
                    onDismissExport = codeViewModel::dismissExportResult,
                    onShareVideo = shareVideo,
                    onSaveToGallery = { codeViewModel.saveToGallery() }
                )
            } else {
                CodeLyricsSearchPane(codeViewModel = codeViewModel)
            }
        }
    }
}

@Composable
private fun CodeLyricsSearchPane(codeViewModel: CodeLyricsViewModel) {
    val colors = KanaAppTheme.colors
    val query by codeViewModel.query.collectAsState()
    val results by codeViewModel.results.collectAsState()
    val isSearching by codeViewModel.isSearching.collectAsState()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val palette = rememberCodeLyricsPalette()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(colors.accent.copy(alpha = 0.14f))
                    .border(1.dp, colors.accent.copy(alpha = 0.35f), RoundedCornerShape(15.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Code,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column {
                Text(
                    text = stringResource(R.string.code_lyrics_title),
                    style = Typography.titleLarge.copy(
                        fontSize = 22.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = colors.textPrimary
                )
                Text(
                    text = stringResource(R.string.code_lyrics_subtitle),
                    style = Typography.bodyMedium.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = colors.textMuted
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(48.dp)
                .clip(CircleShape)
                .background(if (colors.isDark) Color.White.copy(alpha = 0.08f) else colors.card)
                .border(1.dp, colors.border.copy(alpha = 0.6f), CircleShape)
                .padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.code_lyrics_search_hint),
                        style = Typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 20.sp),
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = codeViewModel::onQueryChange,
                    singleLine = true,
                    textStyle = Typography.bodyLarge.copy(
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.textPrimary
                    ),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    }),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { codeViewModel.onQueryChange("") },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        when {
            isSearching -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }

            results.isNotEmpty() -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 156.dp)
                ) {
                    items(results, key = { it.id }) { track ->
                        CodeLyricsTrackRow(
                            track = track,
                            onClick = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                codeViewModel.select(track)
                            }
                        )
                    }
                }
            }

            query.isNotBlank() -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 36.dp, vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SearchOff,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.code_lyrics_no_results),
                        style = Typography.bodyLarge.copy(fontSize = 14.sp),
                        color = colors.textMuted
                    )
                }
            }

            else -> {
                IdleCodeCard(palette = palette)
            }
        }
    }
}

@Composable
private fun IdleCodeCard(palette: CodeLyricsPalette) {
    val colors = KanaAppTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(colors.card)
            .border(1.dp, colors.border.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
            .padding(18.dp)
    ) {
        Text(
            text = stringResource(R.string.code_lyrics_idle_hint),
            style = Typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
            color = colors.textMuted
        )
        Spacer(modifier = Modifier.height(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            IdleCodeLine(
                listOf(
                    "async fn" to CodeLyricsCompiler.Role.KW,
                    " " to CodeLyricsCompiler.Role.SP,
                    "find_you" to CodeLyricsCompiler.Role.FN,
                    "() -> " to CodeLyricsCompiler.Role.PUN,
                    "Result" to CodeLyricsCompiler.Role.TY,
                    "<" to CodeLyricsCompiler.Role.PUN,
                    "Song" to CodeLyricsCompiler.Role.TY,
                    ", " to CodeLyricsCompiler.Role.PUN,
                    "Memory" to CodeLyricsCompiler.Role.TY,
                    "> {" to CodeLyricsCompiler.Role.PUN
                ),
                palette
            )
            IdleCodeLine(
                listOf(
                    "    " to CodeLyricsCompiler.Role.SP,
                    "let " to CodeLyricsCompiler.Role.KW,
                    "song" to CodeLyricsCompiler.Role.VAR,
                    " = " to CodeLyricsCompiler.Role.PUN,
                    "search" to CodeLyricsCompiler.Role.FN,
                    "(" to CodeLyricsCompiler.Role.PUN,
                    "\"judul lagu\"" to CodeLyricsCompiler.Role.STR,
                    ")" to CodeLyricsCompiler.Role.PUN
                ),
                palette
            )
            IdleCodeLine(
                listOf(
                    "    " to CodeLyricsCompiler.Role.SP,
                    "memory" to CodeLyricsCompiler.Role.VAR,
                    "." to CodeLyricsCompiler.Role.PUN,
                    "remember" to CodeLyricsCompiler.Role.FN,
                    "(" to CodeLyricsCompiler.Role.PUN,
                    "song" to CodeLyricsCompiler.Role.VAR,
                    ")" to CodeLyricsCompiler.Role.PUN,
                    "?" to CodeLyricsCompiler.Role.PUN
                ),
                palette
            )
            IdleCodeLine(
                listOf("}" to CodeLyricsCompiler.Role.PUN),
                palette
            )
        }
    }
}

@Composable
private fun IdleCodeLine(
    parts: List<Pair<String, CodeLyricsCompiler.Role>>,
    palette: CodeLyricsPalette
) {
    val annotated = remember(parts, palette) {
        buildAnnotatedString {
            parts.forEach { (text, role) ->
                withStyle(SpanStyle(color = palette.colorFor(role))) { append(text) }
            }
        }
    }
    Text(
        text = annotated,
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        lineHeight = 18.sp
    )
}

@Composable
private fun CodeLyricsTrackRow(
    track: Track,
    onClick: () -> Unit
) {
    val colors = KanaAppTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.97f else 1f,
        animationSpec = tween(120),
        label = "code_lyrics_row_press"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = track.thumbnailUrlForDisplay(160),
            contentDescription = track.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.card)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = Typography.titleMedium.copy(
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = track.artist,
                style = Typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (track.durationSeconds > 0) {
            Text(
                text = track.formattedDuration,
                style = Typography.bodySmall.copy(fontSize = 11.sp),
                color = colors.textMuted
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Icon(
            imageVector = Icons.Outlined.Code,
            contentDescription = null,
            tint = colors.textMuted,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun CodeLyricsCodePane(
    track: Track,
    codeViewModel: CodeLyricsViewModel,
    musicViewModel: MusicViewModel,
    exportState: CodeLyricsExportState,
    selectedFps: Int,
    rangeStart: Int,
    rangeEnd: Int,
    rangeMax: Int,
    exportDark: Boolean,
    onSelectFps: (Int) -> Unit,
    onSelectRange: (Int, Int) -> Unit,
    onSelectExportTheme: (Boolean) -> Unit,
    onPreviewFrom: (Long) -> Unit,
    onExport: () -> Unit,
    onCancelExport: () -> Unit,
    onDismissExport: () -> Unit,
    onShareVideo: (File) -> Unit,
    onSaveToGallery: () -> Boolean
) {
    val colors = KanaAppTheme.colors
    val state by codeViewModel.state.collectAsState()
    val currentTrack by musicViewModel.currentTrack.collectAsState()
    val isPlaying by musicViewModel.isPlaying.collectAsState()
    val playbackPosition by musicViewModel.playbackPosition.collectAsState()
    val isThisTrackCurrent = currentTrack?.id == track.id
    val syncedPosition = if (isThisTrackCurrent) playbackPosition else null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = codeViewModel::dismiss) {
                Icon(
                    imageVector = Icons.Default.ArrowBack,
                    contentDescription = stringResource(R.string.code_lyrics_back),
                    tint = colors.textPrimary
                )
            }
            AsyncImage(
                model = track.thumbnailUrlForDisplay(160),
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(colors.card)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = Typography.titleMedium.copy(
                        fontSize = 15.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.artist,
                    style = Typography.bodyMedium.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = {
                    if (isThisTrackCurrent) {
                        musicViewModel.togglePlayPause()
                    } else {
                        musicViewModel.playTrackFromSearch(track)
                    }
                }
            ) {
                Icon(
                    imageVector = if (isThisTrackCurrent && isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = stringResource(
                        if (isThisTrackCurrent && isPlaying) R.string.code_lyrics_pause_track
                        else R.string.code_lyrics_play_track
                    ),
                    tint = colors.accent
                )
            }
        }

        when (val current = state) {
            is CodeLyricsUiState.Ready -> {
                CodeLyricsEditor(
                    doc = current.doc,
                    syncedPositionMs = syncedPosition,
                    isSongPlaying = isPlaying,
                    onSongPlayPause = { musicViewModel.togglePlayPause() },
                    onSongSeek = { musicViewModel.seekTo(it) },
                    exportState = exportState,
                    selectedFps = selectedFps,
                    rangeStart = rangeStart,
                    rangeEnd = rangeEnd,
                    rangeMax = rangeMax,
                    exportDark = exportDark,
                    onSelectFps = onSelectFps,
                    onSelectRange = onSelectRange,
                    onSelectExportTheme = onSelectExportTheme,
                    onPreviewFrom = onPreviewFrom,
                    onExport = onExport,
                    onCancelExport = onCancelExport,
                    onDismissExport = onDismissExport,
                    onShareVideo = onShareVideo,
                    onSaveToGallery = onSaveToGallery,
                    modifier = Modifier.weight(1f)
                )
            }

            is CodeLyricsUiState.Loading -> {
                CodeLyricsStatusCard(
                    title = current.track.title,
                    message = stringResource(R.string.code_lyrics_compiling),
                    showSpinner = true
                )
            }

            is CodeLyricsUiState.Unavailable -> {
                CodeLyricsStatusCard(
                    title = current.track.title,
                    message = stringResource(R.string.code_lyrics_no_lyrics),
                    showSpinner = false,
                    actionLabel = stringResource(R.string.code_lyrics_retry),
                    onAction = codeViewModel::retry
                )
            }

            CodeLyricsUiState.Idle -> {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun CodeLyricsStatusCard(
    title: String,
    message: String,
    showSpinner: Boolean,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val colors = KanaAppTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 24.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(colors.card)
            .border(1.dp, colors.border.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (showSpinner) {
            CircularProgressIndicator(
                color = colors.accent,
                strokeWidth = 3.dp,
                modifier = Modifier.size(30.dp)
            )
            Spacer(modifier = Modifier.height(14.dp))
        } else {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier.size(32.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
        }
        Text(
            text = title,
            style = Typography.titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = message,
            style = Typography.bodyMedium.copy(fontSize = 13.sp),
            color = colors.textMuted
        )
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.accent.copy(alpha = 0.14f))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            ) {
                Text(
                    text = actionLabel,
                    style = Typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = colors.accent
                )
            }
        }
    }
}

@Composable
private fun CodeLyricsEditor(
    doc: CodeLyricsCompiler.Doc,
    syncedPositionMs: Long?,
    isSongPlaying: Boolean,
    onSongPlayPause: () -> Unit,
    onSongSeek: (Long) -> Unit,
    exportState: CodeLyricsExportState,
    selectedFps: Int,
    rangeStart: Int,
    rangeEnd: Int,
    rangeMax: Int,
    exportDark: Boolean,
    onSelectFps: (Int) -> Unit,
    onSelectRange: (Int, Int) -> Unit,
    onSelectExportTheme: (Boolean) -> Unit,
    onPreviewFrom: (Long) -> Unit,
    onExport: () -> Unit,
    onCancelExport: () -> Unit,
    onDismissExport: () -> Unit,
    onShareVideo: (File) -> Unit,
    onSaveToGallery: () -> Boolean,
    modifier: Modifier = Modifier
) {
    val colors = KanaAppTheme.colors
    val palette = rememberCodeLyricsPalette()
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current
    val startMs = remember(doc) { (doc.firstUnitMs - 500L).coerceAtLeast(0L) }

    val isSynced = syncedPositionMs != null
    var playing by remember(doc) { mutableStateOf(true) }
    var speed by rememberSaveable { mutableFloatStateOf(1f) }
    var clockMs by remember(doc) { mutableLongStateOf(startMs) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(isSynced, syncedPositionMs) {
        if (isSynced && syncedPositionMs != null) {
            clockMs = syncedPositionMs
            playing = isSongPlaying
        }
    }

    LaunchedEffect(doc, playing, speed, isSynced) {
        if (isSynced || !playing) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) {
                    val delta = ((now - last) / 1_000_000f * speed).toLong()
                    clockMs = (clockMs + delta).coerceAtMost(doc.durationMs)
                }
                last = now
            }
            if (clockMs >= doc.durationMs) {
                playing = false
                break
            }
        }
    }

    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1600)
            copied = false
        }
    }

    val activeIndex = remember(doc, clockMs) {
        doc.lines.indexOfLast { it.startMs <= clockMs }.coerceAtLeast(0)
    }

    LaunchedEffect(activeIndex, playing, isSynced) {
        if ((playing || isSynced) && activeIndex > 3) {
            val viewport = listState.layoutInfo.viewportSize.height
            listState.animateScrollToItem(activeIndex, scrollOffset = -(viewport / 3))
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(if (colors.isDark) colors.surface else colors.card)
                .border(1.dp, colors.border.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(palette.function)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = doc.meta.fileName,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                doc.providerName?.let { provider ->
                    Text(
                        text = provider.uppercase(),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        letterSpacing = 1.sp,
                        color = colors.textMuted,
                        modifier = Modifier
                            .border(1.dp, colors.border, CircleShape)
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(doc.plainText()))
                        copied = true
                    },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Default.Check else Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(
                            if (copied) R.string.code_lyrics_copied else R.string.code_lyrics_copy
                        ),
                        tint = if (copied) colors.accent else colors.textMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.border.copy(alpha = 0.6f))
            )
            BoxWithConstraints(modifier = Modifier.weight(1f)) {
                val codeFontSize = when {
                    maxWidth < 340.dp -> 10.5.sp
                    maxWidth < 400.dp -> 11.5.sp
                    else -> 12.5.sp
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 10.dp, bottom = 28.dp)
                ) {
                    itemsIndexed(doc.lines) { index, line ->
                        CodeLyricsLineRow(
                            number = index + 1,
                            line = line,
                            clockMs = clockMs,
                            palette = palette,
                            fontSize = codeFontSize
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(colors.accent)
                    .clickable {
                        if (isSynced) {
                            onSongPlayPause()
                        } else {
                            playing = !playing
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                val showPause = if (isSynced) isSongPlaying else playing
                Icon(
                    imageVector = if (showPause) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = colors.background,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            IconButton(
                onClick = {
                    if (isSynced) {
                        onSongSeek(0L)
                    } else {
                        clockMs = startMs
                        playing = true
                    }
                },
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Replay,
                    contentDescription = stringResource(R.string.code_lyrics_replay),
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (!isSynced) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .border(1.dp, colors.border, CircleShape)
                        .clickable {
                            speed = when (speed) {
                                1f -> 2f
                                2f -> 4f
                                else -> 1f
                            }
                        }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${speed.toInt()}\u00d7",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textSecondary
                    )
                }
            }
            Slider(
                value = clockMs.toFloat(),
                onValueChange = {
                    if (isSynced) onSongSeek(it.toLong()) else clockMs = it.toLong()
                },
                valueRange = 0f..doc.durationMs.toFloat().coerceAtLeast(1f),
                colors = SliderDefaults.colors(
                    thumbColor = colors.accent,
                    activeTrackColor = colors.accent.copy(alpha = 0.7f),
                    inactiveTrackColor = colors.border
                ),
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
            )
            Text(
                text = formatClock(clockMs),
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = colors.textMuted
            )
        }

        CodeLyricsExportBar(
            exportState = exportState,
            selectedFps = selectedFps,
            rangeStart = rangeStart,
            rangeEnd = rangeEnd,
            rangeMax = rangeMax,
            exportDark = exportDark,
            lyricAtStart = doc.lines
                .lastOrNull { it.unit >= 0 && it.startMs <= rangeStart * 1000L }
                ?.text
                ?.trim()
                ?.ifBlank { null },
            onSelectFps = onSelectFps,
            onSelectRange = onSelectRange,
            onSelectExportTheme = onSelectExportTheme,
            onPreviewFrom = onPreviewFrom,
            onExport = onExport,
            onCancel = onCancelExport,
            onDismiss = onDismissExport,
            onShare = onShareVideo,
            onSaveToGallery = onSaveToGallery
        )

        Spacer(modifier = Modifier.height(76.dp))
    }
}

@Composable
private fun CodeLyricsLineRow(
    number: Int,
    line: CodeLyricsCompiler.Line,
    clockMs: Long,
    palette: CodeLyricsPalette,
    fontSize: androidx.compose.ui.unit.TextUnit
) {
    val colors = KanaAppTheme.colors
    val born = clockMs >= line.startMs - 140L
    val isActive = clockMs in line.startMs..line.endMs
    val annotated = if (clockMs >= line.endMs) {
        remember(line, palette) { buildCodeLine(line, Long.MAX_VALUE, palette, showCaret = false) }
    } else {
        buildCodeLine(line, clockMs, palette, showCaret = isActive)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = if (born) 1f else 0f }
            .padding(end = 12.dp)
    ) {
        Text(
            text = number.toString(),
            fontFamily = FontFamily.Monospace,
            fontSize = fontSize,
            lineHeight = fontSize * 1.55f,
            color = colors.textMuted.copy(alpha = 0.45f),
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = Modifier.width(34.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = annotated,
            fontFamily = FontFamily.Monospace,
            fontSize = fontSize,
            lineHeight = fontSize * 1.55f,
            softWrap = true
        )
    }
}

private fun buildCodeLine(
    line: CodeLyricsCompiler.Line,
    clockMs: Long,
    palette: CodeLyricsPalette,
    showCaret: Boolean
): AnnotatedString = buildAnnotatedString {
    append("    ".repeat(line.indent))
    for (token in line.tokens) {
        val length = token.text.length
        if (length == 0) continue
        val visible = when {
            clockMs >= token.endMs -> length
            clockMs <= token.startMs -> 0
            else -> (((clockMs - token.startMs).toFloat() / (token.endMs - token.startMs).coerceAtLeast(1L)) * length)
                .toInt()
                .coerceIn(0, length)
        }
        if (visible <= 0) continue
        val text = if (visible == length) token.text else token.text.substring(0, visible)
        withStyle(
            SpanStyle(
                color = palette.colorFor(token.role),
                textDecoration = if (token.squiggle) TextDecoration.Underline else null,
                fontStyle = if (token.role == CodeLyricsCompiler.Role.CM || token.role == CodeLyricsCompiler.Role.CMT) {
                    FontStyle.Italic
                } else {
                    FontStyle.Normal
                },
                fontWeight = if (token.role == CodeLyricsCompiler.Role.KW || token.role == CodeLyricsCompiler.Role.FN) {
                    FontWeight.Bold
                } else {
                    FontWeight.Normal
                }
            )
        ) {
            append(text)
        }
    }
    if (showCaret) {
        withStyle(SpanStyle(color = palette.function)) { append("\u258c") }
    }
    if (line.ghost != null && clockMs >= line.endMs) {
        withStyle(SpanStyle(color = palette.comment.copy(alpha = 0.55f), fontStyle = FontStyle.Italic)) {
            append("  /* ${line.ghost} */")
        }
    }
}

private fun formatClock(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L).toInt()
    return String.format(java.util.Locale.US, "%d:%02d", totalSeconds / 60, totalSeconds % 60)
}

@Composable
private fun CodeLyricsExportBar(
    exportState: CodeLyricsExportState,
    selectedFps: Int,
    rangeStart: Int,
    rangeEnd: Int,
    rangeMax: Int,
    exportDark: Boolean,
    lyricAtStart: String?,
    onSelectFps: (Int) -> Unit,
    onSelectRange: (Int, Int) -> Unit,
    onSelectExportTheme: (Boolean) -> Unit,
    onPreviewFrom: (Long) -> Unit,
    onExport: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    onShare: (File) -> Unit,
    onSaveToGallery: () -> Boolean
) {
    val colors = KanaAppTheme.colors
    val doneFile = (exportState as? CodeLyricsExportState.Done)?.file
    var gallerySaved by remember(doneFile) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        when (val current = exportState) {
            CodeLyricsExportState.Idle -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.code_lyrics_fps),
                        style = Typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 1.sp),
                        color = colors.textMuted
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CodeLyricsVideoExporter.FPS_OPTIONS.forEach { option ->
                            OptionPill(
                                label = stringResource(R.string.code_lyrics_fps_option, option),
                                selected = option == selectedFps,
                                onClick = { onSelectFps(option) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = "${formatClock(rangeStart * 1000L)} – ${formatClock(rangeEnd * 1000L)}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.code_lyrics_range_span, rangeEnd - rangeStart),
                        fontSize = 10.sp,
                        color = colors.textMuted
                    )
                }
                RangeSlider(
                    value = rangeStart.toFloat()..rangeEnd.toFloat(),
                    onValueChange = { selected ->
                        onSelectRange(
                            selected.start.roundToInt(),
                            selected.endInclusive.roundToInt()
                        )
                    },
                    valueRange = 0f..rangeMax.coerceAtLeast(1).toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = colors.accent,
                        activeTrackColor = colors.accent.copy(alpha = 0.7f),
                        inactiveTrackColor = colors.border
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(
                        onClick = { onPreviewFrom(rangeStart * 1000L) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = stringResource(R.string.code_lyrics_preview_from),
                            tint = colors.accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = lyricAtStart
                            ?: stringResource(R.string.code_lyrics_preview_instrumental),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OptionPill(
                        label = stringResource(R.string.code_lyrics_theme_dark),
                        selected = exportDark,
                        onClick = { onSelectExportTheme(true) }
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    OptionPill(
                        label = stringResource(R.string.code_lyrics_theme_light),
                        selected = !exportDark,
                        onClick = { onSelectExportTheme(false) }
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.accent)
                            .clickable(onClick = onExport)
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Movie,
                            contentDescription = null,
                            tint = colors.background,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.code_lyrics_export_mp4),
                            color = colors.background,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            is CodeLyricsExportState.Running -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (current.phase == CodeLyricsExportPhase.PREPARING) {
                            stringResource(R.string.code_lyrics_export_preparing)
                        } else {
                            stringResource(
                                R.string.code_lyrics_exporting,
                                (current.progress * 100f).toInt()
                            )
                        },
                        style = Typography.bodySmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = stringResource(R.string.code_lyrics_fps_option, current.fps),
                        style = Typography.bodySmall.copy(fontSize = 11.sp),
                        color = colors.textMuted
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(onClick = onCancel, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.code_lyrics_export_cancel),
                            tint = colors.textMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { current.progress },
                    color = colors.accent,
                    trackColor = colors.border,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                )
            }

            is CodeLyricsExportState.Done -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.code_lyrics_export_done),
                        style = Typography.bodyMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.code_lyrics_export_close),
                            tint = colors.textMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Text(
                    text = current.file.name,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (current.fpsUsed != selectedFps) {
                    Text(
                        text = stringResource(R.string.code_lyrics_export_fps_fallback, current.fpsUsed),
                        fontSize = 11.sp,
                        color = colors.textMuted
                    )
                }
                if (!current.hasAudio) {
                    Text(
                        text = stringResource(R.string.code_lyrics_export_silent),
                        fontSize = 11.sp,
                        color = colors.textMuted
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportActionChip(
                        icon = Icons.Default.Share,
                        label = stringResource(R.string.code_lyrics_export_share),
                        onClick = { onShare(current.file) }
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ExportActionChip(
                            icon = if (gallerySaved) Icons.Default.Check else Icons.Default.Download,
                            label = stringResource(
                                if (gallerySaved) R.string.code_lyrics_export_saved
                                else R.string.code_lyrics_export_save
                            ),
                            enabled = !gallerySaved,
                            onClick = {
                                if (onSaveToGallery()) gallerySaved = true
                            }
                        )
                    }
                }
            }

            is CodeLyricsExportState.Failed -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.code_lyrics_export_failed, current.message),
                        style = Typography.bodySmall.copy(fontSize = 11.sp),
                        color = colors.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .border(1.dp, colors.border, CircleShape)
                            .clickable(onClick = onExport)
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.code_lyrics_export_retry),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = KanaAppTheme.colors
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) colors.accent.copy(alpha = 0.16f) else Color.Transparent)
            .border(1.dp, if (selected) colors.accent else colors.border, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) colors.accent else colors.textMuted
        )
    }
}

@Composable
private fun ExportActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val colors = KanaAppTheme.colors
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .border(1.dp, if (enabled) colors.border else colors.border.copy(alpha = 0.4f), CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) colors.textPrimary else colors.textMuted,
            modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) colors.textPrimary else colors.textMuted
        )
    }
}

@Immutable
private data class CodeLyricsPalette(
    val keyword: Color,
    val type: Color,
    val function: Color,
    val variable: Color,
    val string: Color,
    val error: Color,
    val comment: Color,
    val punctuation: Color,
    val space: Color
) {
    fun colorFor(role: CodeLyricsCompiler.Role): Color = when (role) {
        CodeLyricsCompiler.Role.KW -> keyword
        CodeLyricsCompiler.Role.TY -> type
        CodeLyricsCompiler.Role.FN -> function
        CodeLyricsCompiler.Role.VAR -> variable
        CodeLyricsCompiler.Role.STR -> string
        CodeLyricsCompiler.Role.ERR -> error
        CodeLyricsCompiler.Role.CM, CodeLyricsCompiler.Role.CMT -> comment
        CodeLyricsCompiler.Role.PUN -> punctuation
        CodeLyricsCompiler.Role.SP -> space
    }
}

@Composable
private fun rememberCodeLyricsPalette(): CodeLyricsPalette {
    val isDark = KanaAppTheme.colors.isDark
    return remember(isDark) {
        if (isDark) {
            CodeLyricsPalette(
                keyword = Color(0xFFC792EA),
                type = Color(0xFF73DACA),
                function = Color(0xFF70B2FF),
                variable = Color(0xFFFFAE66),
                string = Color(0xFF82DAEE),
                error = Color(0xFFFF667C),
                comment = Color(0xFF5E6B86),
                punctuation = Color(0xFFA9B1D6),
                space = Color(0xFFF5F6F8)
            )
        } else {
            CodeLyricsPalette(
                keyword = Color(0xFF8839EF),
                type = Color(0xFF0F766E),
                function = Color(0xFF1D4ED8),
                variable = Color(0xFFC2410C),
                string = Color(0xFF0369A1),
                error = Color(0xFFDC2626),
                comment = Color(0xFF64748B),
                punctuation = Color(0xFF334155),
                space = Color(0xFF0F172A)
            )
        }
    }
}
