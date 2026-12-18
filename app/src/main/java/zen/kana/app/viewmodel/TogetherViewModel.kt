package zen.kana.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import zen.kana.app.data.model.Track
import zen.kana.app.data.remote.MusicRepository
import zen.kana.app.data.together.TogetherMember
import zen.kana.app.data.together.TogetherMessage
import zen.kana.app.data.together.TogetherQueueItem
import zen.kana.app.data.together.TogetherRepository
import zen.kana.app.data.together.TogetherRequest
import zen.kana.app.data.together.TogetherRoom
import zen.kana.app.data.together.TogetherTrack

/**
 * State room "Dengarkan Bersama": owner mengatur pemutaran, member merequest
 * lagu. Sinkronisasi lewat Supabase realtime + polling cadangan.
 */
class TogetherViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = TogetherRepository.getInstance()
    private val musicRepository = MusicRepository.getInstance()

    /* Identitas = uid dari anonymous auth Supabase (dipakai untuk RLS). */
    private val _userId = MutableStateFlow<String?>(null)
    val userId = _userId.asStateFlow()

    private suspend fun ensureIdentity(): String? {
        _userId.value?.let { return it }
        val id = runCatching { repository.ensureSignedIn() }.getOrNull()
        if (id != null) _userId.value = id
        return id
    }

    val isAvailable: Boolean
        get() = repository.isAvailable

    private val _room = MutableStateFlow<TogetherRoom?>(null)
    val room = _room.asStateFlow()

    private val _queue = MutableStateFlow<List<TogetherQueueItem>>(emptyList())
    val queue = _queue.asStateFlow()

    private val _requests = MutableStateFlow<List<TogetherRequest>>(emptyList())
    val requests = _requests.asStateFlow()

    private val _members = MutableStateFlow<List<TogetherMember>>(emptyList())
    val members = _members.asStateFlow()

    private val _messages = MutableStateFlow<List<TogetherMessage>>(emptyList())
    val messages = _messages.asStateFlow()

    private val namePrefs = application.getSharedPreferences("together_prefs", 0)
    val savedName: String get() = namePrefs.getString("display_name", "") ?: ""
    private var myName = "Listener"

    fun rememberName(name: String) {
        namePrefs.edit().putString("display_name", name).apply()
    }

    private val _isOwner = MutableStateFlow(false)
    val isOwner = _isOwner.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    private val _roomEnded = MutableStateFlow(false)
    val roomEnded = _roomEnded.asStateFlow()

    private val _searchResults = MutableStateFlow<List<Track>>(emptyList())
    val searchResults = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching = _isSearching.asStateFlow()

    private var sessionJob: Job? = null
    private var searchJob: Job? = null
    private var lastPublishedTrackId: String? = null
    private var lastPublishedPlaying = false
    private var lastPublishAt = 0L
    private var emptyRoomRefreshes = 0

    fun createRoom(name: String) {
        if (_busy.value) return
        _busy.value = true
        _error.value = null
        viewModelScope.launch {
            try {
                val uid = ensureIdentity()
                if (uid == null) {
                    _error.value = "Gagal login ke layanan."
                    return@launch
                }
                myName = "Host"
                val room = repository.createRoom(uid, myName)
                if (room == null) {
                    _error.value = "Gagal membuat room, coba lagi."
                } else {
                    startSession(room)
                }
            } catch (e: Exception) {
                _error.value = e.message ?: "Gagal membuat room."
            } finally {
                _busy.value = false
            }
        }
    }

    fun joinRoom(code: String, name: String) {
        if (_busy.value || code.isBlank()) return
        _busy.value = true
        _error.value = null
        viewModelScope.launch {
            try {
                val uid = ensureIdentity()
                if (uid == null) {
                    _error.value = "Gagal login ke layanan."
                    return@launch
                }
                val room = repository.findRoomByCode(code)
                if (room == null) {
                    _error.value = "Room dengan kode itu tidak ditemukan."
                } else {
                    myName = name.trim().ifBlank { "Listener" }
                    rememberName(myName)
                    val isOwner = room.ownerDevice == uid
                    repository.upsertMember(room.id, uid, myName, isOwner)
                    startSession(room)
                }
            } catch (e: Exception) {
                _error.value = e.message ?: "Gagal bergabung ke room."
            } finally {
                _busy.value = false
            }
        }
    }

    fun leaveRoom() {
        val room = _room.value ?: return
        val owner = _isOwner.value
        val uid = _userId.value
        _roomEnded.value = false
        viewModelScope.launch {
            runCatching {
                if (owner) repository.deleteRoom(room.id)
                else if (uid != null) repository.leaveRoom(room.id, uid)
            }
            stopSession()
        }
    }

    fun sendMessage(body: String) {
        val room = _room.value ?: return
        val uid = _userId.value ?: return
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                repository.sendMessage(room.id, uid, myName, trimmed)
                refreshMessages()
            }
        }
    }

    fun accept(request: TogetherRequest) {
        val room = _room.value ?: return
        viewModelScope.launch {
            runCatching {
                repository.acceptRequest(request, room.id, _queue.value.size)
                refreshRequests()
                refreshQueue()
            }
        }
    }

    fun reject(request: TogetherRequest) {
        viewModelScope.launch {
            runCatching {
                repository.rejectRequest(request.id)
                refreshRequests()
            }
        }
    }

    fun removeFromQueue(item: TogetherQueueItem) {
        viewModelScope.launch {
            runCatching {
                repository.removeQueueItem(item.id)
                refreshQueue()
            }
        }
    }

    fun addTrackToQueue(track: Track, addedBy: String) {
        val room = _room.value ?: return
        if (!_isOwner.value) return
        if (_queue.value.any { it.track.id == track.id }) return
        viewModelScope.launch {
            runCatching {
                repository.addQueueItem(
                    room.id,
                    TogetherTrack.fromTrack(track),
                    addedBy,
                    _queue.value.size
                )
                refreshQueue()
            }
        }
    }

    fun requestTrack(track: Track, requestedBy: String) {
        val room = _room.value ?: return
        if (_requests.value.any { it.status == "pending" && it.track.id == track.id }) return
        if (_queue.value.any { it.track.id == track.id }) return
        viewModelScope.launch {
            runCatching {
                repository.addRequest(room.id, TogetherTrack.fromTrack(track), requestedBy)
                refreshRequests()
            }
        }
    }

    fun publishPlayback(track: Track?, positionMs: Long, isPlaying: Boolean) {
        val room = _room.value ?: return
        if (!_isOwner.value) return
        val trackChanged = track?.id != lastPublishedTrackId
        val playingChanged = isPlaying != lastPublishedPlaying
        val now = System.currentTimeMillis()
        if (!trackChanged && !playingChanged && now - lastPublishAt < 5000L) return
        lastPublishedTrackId = track?.id
        lastPublishedPlaying = isPlaying
        lastPublishAt = now
        viewModelScope.launch {
            runCatching {
                repository.publishPlayback(
                    room.id,
                    track?.let { TogetherTrack.fromTrack(it) },
                    positionMs,
                    isPlaying
                )
                if (trackChanged && track != null) {
                    repository.removeQueueForTrack(room.id, track.id)
                    refreshQueue()
                }
            }
        }
    }

    fun searchSongs(query: String) {
        searchJob?.cancel()
        if (query.isBlank()) {
            _searchResults.value = emptyList()
            _isSearching.value = false
            return
        }
        _isSearching.value = true
        searchJob = viewModelScope.launch {
            delay(320)
            try {
                val found = musicRepository.searchTracks(query)
                    .filter { it.id.isNotBlank() && !it.isCollection && !it.isArtistProfile }
                    .distinctBy { it.id }
                _searchResults.value = found
            } catch (_: Exception) {
                _searchResults.value = emptyList()
            } finally {
                _isSearching.value = false
            }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _searchResults.value = emptyList()
        _isSearching.value = false
    }

    fun clearError() {
        _error.value = null
    }

    fun dismissRoomEnded() {
        _roomEnded.value = false
    }

    private fun startSession(room: TogetherRoom) {
        emptyRoomRefreshes = 0
        _room.value = room
        _isOwner.value = room.ownerDevice == _userId.value
        _roomEnded.value = false
        sessionJob?.cancel()
        sessionJob = viewModelScope.launch {
            launch { runCatching { repository.roomChanges(room.id).collect { refreshRoom() } } }
            launch { runCatching { repository.queueChanges(room.id).collect { refreshQueue() } } }
            launch { runCatching { repository.requestChanges(room.id).collect { refreshRequests() } } }
            launch { runCatching { repository.memberChanges(room.id).collect { refreshMembers() } } }
            launch { runCatching { repository.messageChanges(room.id).collect { refreshMessages() } } }
            launch {
                while (true) {
                    delay(8000)
                    refreshRoom()
                    refreshQueue()
                    refreshRequests()
                    refreshMembers()
                    refreshMessages()
                }
            }
            refreshAll()
        }
    }

    private fun stopSession() {
        sessionJob?.cancel()
        sessionJob = null
        _room.value = null
        _queue.value = emptyList()
        _requests.value = emptyList()
        _members.value = emptyList()
        _messages.value = emptyList()
        _isOwner.value = false
        lastPublishedTrackId = null
        lastPublishedPlaying = false
        lastPublishAt = 0L
        clearSearch()
    }

    private suspend fun refreshAll() {
        refreshRoom()
        refreshQueue()
        refreshRequests()
        refreshMembers()
        refreshMessages()
    }

    private suspend fun refreshRoom() {
        val current = _room.value ?: return
        val fresh = try {
            repository.getRoom(current.id)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            /* Gagal jaringan / API: jangan anggap room berakhir, coba lagi nanti. */
            return
        }
        if (fresh == null) {
            emptyRoomRefreshes++
            /* Room baru dianggap berakhir setelah 3 kali kosong berturut-turut,
               supaya gangguan sesaat tidak mengakhiri sesi. */
            if (emptyRoomRefreshes >= 3) {
                _roomEnded.value = true
                stopSession()
            }
        } else {
            emptyRoomRefreshes = 0
            _room.value = fresh
        }
    }

    private suspend fun refreshQueue() {
        val current = _room.value ?: return
        _queue.value = runCatching { repository.getQueue(current.id) }.getOrDefault(_queue.value)
    }

    private suspend fun refreshRequests() {
        val current = _room.value ?: return
        _requests.value = runCatching { repository.getRequests(current.id) }.getOrDefault(_requests.value)
    }

    private suspend fun refreshMembers() {
        val current = _room.value ?: return
        _members.value = runCatching { repository.getMembers(current.id) }.getOrDefault(_members.value)
    }

    private suspend fun refreshMessages() {
        val current = _room.value ?: return
        _messages.value = runCatching { repository.getMessages(current.id) }.getOrDefault(_messages.value)
    }
}
