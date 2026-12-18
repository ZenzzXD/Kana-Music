package zen.kana.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import zen.kana.app.R
import zen.kana.app.data.model.Track
import zen.kana.app.data.together.TogetherMember
import zen.kana.app.data.together.TogetherMessage
import zen.kana.app.data.together.TogetherQueueItem
import zen.kana.app.data.together.TogetherRequest
import zen.kana.app.data.together.TogetherRoom
import zen.kana.app.data.together.TogetherTrack
import zen.kana.app.ui.theme.KanaAppTheme
import zen.kana.app.ui.theme.Typography
import zen.kana.app.viewmodel.MusicViewModel
import zen.kana.app.viewmodel.TogetherViewModel

@Composable
fun TogetherScreen(
    togetherViewModel: TogetherViewModel,
    musicViewModel: MusicViewModel,
    onDismiss: () -> Unit
) {
    val colors = KanaAppTheme.colors
    val room by togetherViewModel.room.collectAsState()
    val queue by togetherViewModel.queue.collectAsState()
    val requests by togetherViewModel.requests.collectAsState()
    val members by togetherViewModel.members.collectAsState()
    val isOwner by togetherViewModel.isOwner.collectAsState()
    val busy by togetherViewModel.busy.collectAsState()
    val error by togetherViewModel.error.collectAsState()
    val roomEnded by togetherViewModel.roomEnded.collectAsState()
    val searchResults by togetherViewModel.searchResults.collectAsState()
    val isSearching by togetherViewModel.isSearching.collectAsState()
    val messages by togetherViewModel.messages.collectAsState()
    val myUserId by togetherViewModel.userId.collectAsState()
    val isPlaying by musicViewModel.isPlaying.collectAsState()
    val currentTrack by musicViewModel.currentTrack.collectAsState()

    LaunchedEffect(Unit) { togetherViewModel.dismissRoomEnded() }
    var displayName by rememberSaveable { mutableStateOf(togetherViewModel.savedName) }
    var codeInput by rememberSaveable { mutableStateOf("") }
    var requestQuery by rememberSaveable { mutableStateOf("") }
    var chatInput by rememberSaveable { mutableStateOf("") }
    var codeCopied by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(codeCopied) {
        if (codeCopied) {
            delay(1600)
            codeCopied = false
        }
    }

    /* Owner: kirim state pemutaran lokal ke room (di-throttle di ViewModel). */
    LaunchedEffect(room?.id, isOwner) {
        if (!isOwner) return@LaunchedEffect
        combine(
            musicViewModel.currentTrack,
            musicViewModel.isPlaying,
            musicViewModel.playbackPosition
        ) { track, playing, position -> Triple(track, playing, position) }
            .collect { (track, playing, position) ->
                togetherViewModel.publishPlayback(track, position, playing)
            }
    }

    /* Member: ikuti pemutaran owner saat lagu / status berubah. */
    LaunchedEffect(room?.id, room?.currentTrack?.id, room?.isPlaying, isOwner) {
        val activeRoom = room ?: return@LaunchedEffect
        if (isOwner) return@LaunchedEffect
        val track = activeRoom.currentTrack?.toTrack() ?: return@LaunchedEffect
        val expected = if (activeRoom.isPlaying) {
            activeRoom.positionMs + (System.currentTimeMillis() - activeRoom.updatedAtMs)
        } else {
            activeRoom.positionMs
        }
        if (musicViewModel.currentTrack.value?.id != track.id) {
            musicViewModel.playTrackFromSearch(track)
            delay(900)
        }
        musicViewModel.seekTo(expected.coerceAtLeast(0L))
        if (activeRoom.isPlaying && !musicViewModel.isPlaying.value) musicViewModel.togglePlayPause()
        if (!activeRoom.isPlaying && musicViewModel.isPlaying.value) musicViewModel.togglePlayPause()
    }

    /* Member: koreksi drift posisi terhadap owner. */
    LaunchedEffect(room?.id, isOwner) {
        if (isOwner) return@LaunchedEffect
        while (true) {
            delay(2500)
            val activeRoom = togetherViewModel.room.value ?: continue
            val track = activeRoom.currentTrack ?: continue
            if (!activeRoom.isPlaying) continue
            if (musicViewModel.currentTrack.value?.id != track.id) continue
            val expected = activeRoom.positionMs + (System.currentTimeMillis() - activeRoom.updatedAtMs)
            if (abs(expected - musicViewModel.playbackPosition.value) > 1500L) {
                musicViewModel.seekTo(expected)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogView = androidx.compose.ui.platform.LocalView.current
        LaunchedEffect(dialogView) {
            val window = (dialogView.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
                ?: return@LaunchedEffect
            window.setLayout(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT
            )
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        }
        Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.ArrowBack,
                            contentDescription = "Back",
                            tint = colors.textPrimary
                        )
                    }
                    Text(
                        text = stringResource(R.string.together_title),
                        style = Typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (room != null) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.card)
                                .border(1.dp, colors.border, CircleShape)
                                .clickable {
                                    clipboard.setText(AnnotatedString(room?.code.orEmpty()))
                                    codeCopied = true
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Sensors,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = room?.code.orEmpty(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = if (codeCopied) Icons.Outlined.Check else Icons.Default.ContentCopy,
                                contentDescription = stringResource(R.string.together_copy_code),
                                tint = if (codeCopied) colors.accent else colors.textMuted,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }

                if (!togetherViewModel.isAvailable) {
                    TogetherMessage(
                        text = stringResource(R.string.together_unavailable),
                        isError = true
                    )
                    return@Column
                }

                if (room == null) {
                    TogetherLobby(
                        displayName = displayName,
                        onDisplayNameChange = { displayName = it },
                        codeInput = codeInput,
                        onCodeChange = { value ->
                            codeInput = value.uppercase().filter { it.isLetterOrDigit() }.take(6)
                        },
                        busy = busy,
                        error = error,
                        roomEnded = roomEnded,
                        onCreate = { togetherViewModel.createRoom("Host") },
                        onJoin = { togetherViewModel.joinRoom(codeInput, displayName) }
                    )
                } else {
                    TogetherRoomBody(
                        room = room!!,
                        queue = queue,
                        requests = requests,
                        members = members,
                        isOwner = isOwner,
                        isPlaying = isPlaying,
                        currentTrack = currentTrack,
                        searchResults = searchResults,
                        isSearching = isSearching,
                        requestQuery = requestQuery,
                        onRequestQueryChange = {
                            requestQuery = it
                            togetherViewModel.searchSongs(it)
                        },
                        messages = messages,
                        myUserId = myUserId,
                        chatInput = chatInput,
                        onChatInputChange = { chatInput = it },
                        onSendChat = {
                            togetherViewModel.sendMessage(chatInput)
                            chatInput = ""
                        },
                        onPlayPause = { musicViewModel.togglePlayPause() },
                        onNext = { musicViewModel.skipNext() },
                        onPrevious = { musicViewModel.skipPrevious() },
                        onAccept = { request ->
                            togetherViewModel.accept(request)
                            val track = request.track.toTrack()
                            if (musicViewModel.currentTrack.value == null) {
                                musicViewModel.playTrackFromSearch(track)
                            } else {
                                musicViewModel.playNext(track)
                            }
                        },
                        onReject = togetherViewModel::reject,
                        onRemoveQueue = togetherViewModel::removeFromQueue,
                        onRequest = { track ->
                            if (isOwner) {
                                togetherViewModel.addTrackToQueue(
                                    track,
                                    displayName.ifBlank { "Host" }
                                )
                                if (musicViewModel.currentTrack.value == null) {
                                    musicViewModel.playTrackFromSearch(track)
                                } else {
                                    musicViewModel.playNext(track)
                                }
                            } else {
                                togetherViewModel.requestTrack(
                                    track,
                                    displayName.ifBlank { "Listener" }
                                )
                            }
                        },
                        onLeave = { togetherViewModel.leaveRoom() }
                    )
                }
            }
        }
    }
}

@Composable
private fun TogetherLobby(
    displayName: String,
    onDisplayNameChange: (String) -> Unit,
    codeInput: String,
    onCodeChange: (String) -> Unit,
    busy: Boolean,
    error: String?,
    roomEnded: Boolean,
    onCreate: () -> Unit,
    onJoin: () -> Unit
) {
    val colors = KanaAppTheme.colors
    var nameMissing by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.accent.copy(alpha = 0.14f))
                    .border(1.dp, colors.accent.copy(alpha = 0.35f), RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Groups,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(30.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.together_title),
                style = Typography.headlineMedium.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                color = colors.textPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.together_subtitle),
                style = Typography.bodyMedium.copy(fontSize = 13.sp),
                color = colors.textMuted,
                textAlign = TextAlign.Center
            )
        }

        if (roomEnded) {
            TogetherMessage(text = stringResource(R.string.together_room_ended), isError = false)
            Spacer(modifier = Modifier.height(10.dp))
        }

        TogetherTextField(
            value = displayName,
            onValueChange = {
                onDisplayNameChange(it)
                if (it.isNotBlank()) nameMissing = false
            },
            placeholder = stringResource(R.string.together_name_hint)
        )

        Spacer(modifier = Modifier.height(14.dp))

        TogetherButton(
            label = stringResource(R.string.together_create),
            busy = busy,
            onClick = onCreate
        )

        Spacer(modifier = Modifier.height(22.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.weight(1f).height(0.5.dp).background(colors.border))
            Text(
                text = stringResource(R.string.together_or_join),
                style = Typography.labelSmall.copy(fontSize = 11.sp),
                color = colors.textMuted,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
            Box(modifier = Modifier.weight(1f).height(0.5.dp).background(colors.border))
        }

        Spacer(modifier = Modifier.height(18.dp))

        TogetherTextField(
            value = codeInput,
            onValueChange = onCodeChange,
            placeholder = stringResource(R.string.together_code_hint),
            monospace = true
        )

        Spacer(modifier = Modifier.height(14.dp))

        TogetherButton(
            label = stringResource(R.string.together_join),
            busy = busy,
            enabled = codeInput.length >= 4,
            onClick = {
                if (displayName.isBlank()) nameMissing = true else onJoin()
            }
        )

        if (nameMissing) {
            Spacer(modifier = Modifier.height(12.dp))
            TogetherMessage(
                text = stringResource(R.string.together_name_required),
                isError = true
            )
        }

        if (!error.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(14.dp))
            TogetherMessage(text = error, isError = true)
        }
    }
}

@Composable
private fun TogetherRoomBody(
    room: TogetherRoom,
    queue: List<TogetherQueueItem>,
    requests: List<TogetherRequest>,
    members: List<TogetherMember>,
    isOwner: Boolean,
    isPlaying: Boolean,
    currentTrack: Track?,
    searchResults: List<Track>,
    isSearching: Boolean,
    requestQuery: String,
    onRequestQueryChange: (String) -> Unit,
    messages: List<TogetherMessage>,
    myUserId: String?,
    chatInput: String,
    onChatInputChange: (String) -> Unit,
    onSendChat: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onAccept: (TogetherRequest) -> Unit,
    onReject: (TogetherRequest) -> Unit,
    onRemoveQueue: (TogetherQueueItem) -> Unit,
    onRequest: (Track) -> Unit,
    onLeave: () -> Unit
) {
    val colors = KanaAppTheme.colors
    val pending = requests.filter { it.status == "pending" }
    val listState = rememberLazyListState()
    var chatPulse by remember { androidx.compose.runtime.mutableIntStateOf(0) }

    LaunchedEffect(chatPulse) {
        if (chatPulse > 0) listState.scrollToItem(100_000)
    }

    Column(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
        state = listState,
        modifier = Modifier.weight(1f),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "now_playing") {
            TogetherNowPlayingCard(
                room = room,
                isOwner = isOwner,
                isPlaying = isPlaying,
                currentTrack = currentTrack,
                onPlayPause = onPlayPause,
                onNext = onNext,
                onPrevious = onPrevious
            )
        }

        item(key = "members") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Outlined.Groups,
                    contentDescription = null,
                    tint = colors.textMuted,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.together_members, members.size),
                    style = Typography.labelSmall.copy(fontSize = 11.sp),
                    color = colors.textMuted,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (isOwner) {
                        stringResource(R.string.together_owner_controls)
                    } else {
                        stringResource(R.string.together_member_hint)
                    },
                    style = Typography.labelSmall.copy(fontSize = 11.sp),
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        /* Pencarian: owner menambah langsung ke antrean, member mengirim request. */
        item(key = "search_input") {
            TogetherTextField(
                value = requestQuery,
                onValueChange = onRequestQueryChange,
                placeholder = stringResource(
                    if (isOwner) R.string.together_add_hint else R.string.together_request_hint
                )
            )
        }
        if (isSearching) {
            item(key = "search_loading") {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = colors.accent,
                    trackColor = colors.border
                )
            }
        }
        items(searchResults.take(6), key = { "sr_${it.id}" }) { track ->
            TogetherTrackRow(
                thumbnailUrl = track.thumbnailUrlForDisplay(96),
                title = track.title,
                subtitle = track.artist,
                trailing = {
                    IconButton(onClick = { onRequest(track) }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            )
        }

        if (isOwner) {
            item(key = "requests_header") {
                TogetherSectionHeader(
                    title = stringResource(R.string.together_requests),
                    badge = pending.size
                )
            }
            if (pending.isEmpty()) {
                item(key = "requests_empty") {
                    TogetherEmptyHint(text = stringResource(R.string.together_no_requests))
                }
            } else {
                items(pending, key = { "req_${it.id}" }) { request ->
                    TogetherRequestRow(
                        request = request,
                        isOwner = true,
                        onAccept = { onAccept(request) },
                        onReject = { onReject(request) }
                    )
                }
            }
        } else {
            val myPending = requests.filter { it.status == "pending" }
            if (myPending.isNotEmpty()) {
                item(key = "myreq_header") {
                    TogetherSectionHeader(
                        title = stringResource(R.string.together_requests),
                        badge = myPending.size
                    )
                }
                items(myPending, key = { "myreq_${it.id}" }) { request ->
                    TogetherRequestRow(
                        request = request,
                        isOwner = false,
                        onAccept = {},
                        onReject = {}
                    )
                }
            }
        }

        item(key = "queue_header") {
            TogetherSectionHeader(
                title = stringResource(R.string.together_queue),
                badge = queue.size
            )
        }
        if (queue.isEmpty()) {
            item(key = "queue_empty") {
                TogetherEmptyHint(text = stringResource(R.string.together_no_queue))
            }
        } else {
            items(queue, key = { "q_${it.id}" }) { item ->
                TogetherTrackRow(
                    thumbnailUrl = item.track.thumbnailUrl,
                    title = item.track.title,
                    subtitle = "${item.track.artist} · ${stringResource(R.string.together_requested_by, item.addedBy)}",
                    trailing = if (isOwner) {
                        {
                            IconButton(onClick = { onRemoveQueue(item) }, modifier = Modifier.size(30.dp)) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = null,
                                    tint = colors.textMuted,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    } else {
                        null
                    }
                )
            }
        }

        item(key = "chat_header") {
            TogetherSectionHeader(
                title = stringResource(R.string.together_chat),
                badge = messages.size
            )
        }
        item(key = "chat_messages") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.card.copy(alpha = 0.5f))
                    .border(1.dp, colors.border.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                if (messages.isEmpty()) {
                    Text(
                        text = stringResource(R.string.together_chat_empty),
                        style = Typography.bodySmall.copy(fontSize = 12.sp),
                        color = colors.textMuted,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    messages.forEachIndexed { index, message ->
                        val isHost = message.senderName == "Host"
                        val isMine = message.senderId == myUserId
                        if (index > 0) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(0.5.dp)
                                    .background(colors.border.copy(alpha = 0.35f))
                            )
                        }
                        Column(modifier = Modifier.padding(vertical = 7.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = message.senderName,
                                    style = Typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                    color = when {
                                        isHost -> colors.accent
                                        isMine -> colors.textPrimary
                                        else -> colors.textSecondary
                                    }
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = formatChatTime(message.createdAtMs),
                                    style = Typography.labelSmall.copy(fontSize = 9.sp),
                                    color = colors.textMuted
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = message.body,
                                style = Typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
                                color = colors.textPrimary
                            )
                        }
                    }
                }
            }
        }

        item(key = "leave") {
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .border(1.dp, colors.border, CircleShape)
                    .clickable(onClick = onLeave)
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.together_leave),
                    style = Typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = colors.textSecondary
                )
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TogetherTextField(
            value = chatInput,
            onValueChange = onChatInputChange,
            placeholder = stringResource(R.string.together_chat_hint),
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(if (chatInput.isBlank()) colors.border else colors.accent)
                .clickable(enabled = chatInput.isNotBlank()) {
                    onSendChat()
                    chatPulse++
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Send,
                contentDescription = stringResource(R.string.together_send),
                tint = if (chatInput.isBlank()) colors.textMuted else colors.background,
                modifier = Modifier.size(18.dp)
            )
        }
    }
    }
}

private fun formatChatTime(ms: Long): String {
    val date = java.util.Date(ms)
    return String.format(java.util.Locale.US, "%02d:%02d", date.hours, date.minutes)
}

@Composable
private fun TogetherNowPlayingCard(
    room: TogetherRoom,
    isOwner: Boolean,
    isPlaying: Boolean,
    currentTrack: Track?,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit
) {
    val colors = KanaAppTheme.colors
    val track = room.currentTrack
    val elapsed = if (track != null) {
        (if (room.isPlaying) room.positionMs + (System.currentTimeMillis() - room.updatedAtMs) else room.positionMs)
            .coerceAtLeast(0L)
    } else {
        0L
    }
    val duration = ((track?.durationSeconds ?: 0L) * 1000L).coerceAtLeast(1L)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.card)
            .border(1.dp, colors.border.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = track?.thumbnailUrl?.let { if (it.isBlank()) null else it },
                contentDescription = track?.title,
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surface),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track?.title ?: stringResource(R.string.together_nothing_playing),
                    style = Typography.titleMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (track != null) {
                    Text(
                        text = track.artist,
                        style = Typography.bodySmall.copy(fontSize = 12.sp),
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (isOwner) {
                IconButton(onClick = onPrevious, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.SkipPrevious, null, tint = colors.textPrimary, modifier = Modifier.size(20.dp))
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(colors.textPrimary)
                        .clickable(onClick = onPlayPause),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = colors.background,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onNext, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.SkipNext, null, tint = colors.textPrimary, modifier = Modifier.size(20.dp))
                }
            } else {
                Icon(
                    imageVector = Icons.Outlined.Sensors,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        if (track != null) {
            Spacer(modifier = Modifier.height(10.dp))
            val ratio = (elapsed.toFloat() / duration).coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(colors.border)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(ratio)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(colors.accent)
                )
            }
        }
        if (currentTrack?.id != track?.id && track != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.together_member_hint),
                style = Typography.labelSmall.copy(fontSize = 10.sp),
                color = colors.textMuted
            )
        }
    }
}

@Composable
private fun TogetherRequestRow(
    request: TogetherRequest,
    isOwner: Boolean,
    onAccept: () -> Unit,
    onReject: () -> Unit
) {
    val colors = KanaAppTheme.colors
    TogetherTrackRow(
        thumbnailUrl = request.track.thumbnailUrl,
        title = request.track.title,
        subtitle = "${request.track.artist} · ${stringResource(R.string.together_requested_by, request.requestedBy)}",
        trailing = if (isOwner) {
            {
                Row {
                    IconButton(onClick = onAccept, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.Check, null, tint = colors.accent, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onReject, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, null, tint = colors.textMuted, modifier = Modifier.size(16.dp))
                    }
                }
            }
        } else {
            {
                Text(
                    text = stringResource(R.string.together_pending),
                    style = Typography.labelSmall.copy(fontSize = 10.sp),
                    color = colors.textMuted
                )
            }
        }
    )
}

@Composable
private fun TogetherTrackRow(
    thumbnailUrl: String,
    title: String,
    subtitle: String,
    trailing: (@Composable () -> Unit)? = null
) {
    val colors = KanaAppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.card.copy(alpha = 0.6f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = thumbnailUrl.ifBlank { null },
            contentDescription = title,
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surface),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = Typography.bodyMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = Typography.bodySmall.copy(fontSize = 11.sp),
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        trailing?.invoke()
    }
}

@Composable
private fun TogetherSectionHeader(title: String, badge: Int) {
    val colors = KanaAppTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            style = Typography.labelSmall.copy(
                fontSize = 11.sp,
                letterSpacing = 1.sp,
                fontWeight = FontWeight.Bold
            ),
            color = colors.textMuted
        )
        if (badge > 0) {
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.accent.copy(alpha = 0.16f))
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            ) {
                Text(
                    text = badge.toString(),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.accent
                )
            }
        }
    }
}

@Composable
private fun TogetherEmptyHint(text: String) {
    val colors = KanaAppTheme.colors
    Text(
        text = text,
        style = Typography.bodySmall.copy(fontSize = 12.sp),
        color = colors.textMuted,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
    )
}

@Composable
private fun TogetherMessage(text: String, isError: Boolean) {
    val colors = KanaAppTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isError) colors.card else colors.surface)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (isError) Icons.Outlined.ErrorOutline else Icons.Outlined.Check,
            contentDescription = null,
            tint = if (isError) colors.textMuted else colors.accent,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            style = Typography.bodySmall.copy(fontSize = 12.sp),
            color = if (isError) colors.textSecondary else colors.textPrimary
        )
    }
}

@Composable
private fun TogetherButton(
    label: String,
    busy: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val colors = KanaAppTheme.colors
    val active = enabled && !busy
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(if (active) colors.accent else colors.border)
            .clickable(enabled = active, onClick = onClick)
            .padding(vertical = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        if (busy) {
            CircularProgressIndicator(
                color = colors.background,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp)
            )
        } else {
            Text(
                text = label,
                style = Typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = if (active) colors.background else colors.textMuted
            )
        }
    }
}

@Composable
private fun TogetherTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    monospace: Boolean = false,
    modifier: Modifier = Modifier
) {
    val colors = KanaAppTheme.colors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(colors.card)
            .border(1.dp, colors.border, CircleShape)
            .padding(horizontal = 16.dp, vertical = 13.dp)
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                style = Typography.bodyMedium.copy(fontSize = 14.sp),
                color = colors.textMuted
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = Typography.bodyMedium.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary,
                fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default
            ),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(
                capitalization = if (monospace) KeyboardCapitalization.Characters else KeyboardCapitalization.Words,
                imeAction = ImeAction.Done
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}
