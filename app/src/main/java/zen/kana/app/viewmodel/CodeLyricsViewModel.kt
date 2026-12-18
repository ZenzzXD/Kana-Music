package zen.kana.app.viewmodel

import android.app.Application
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import zen.kana.app.data.codelyrics.CodeLyricsCompiler
import zen.kana.app.data.codelyrics.CodeLyricsVideoExporter
import zen.kana.app.data.lyrics.LyricsData
import zen.kana.app.data.lyrics.LyricsRepository
import zen.kana.app.data.model.Track
import zen.kana.app.data.remote.HttpClientProvider
import zen.kana.app.data.remote.MusicRepository

sealed interface CodeLyricsUiState {
    data object Idle : CodeLyricsUiState
    data class Loading(val track: Track) : CodeLyricsUiState
    data class Ready(
        val track: Track,
        val lyrics: LyricsData,
        val doc: CodeLyricsCompiler.Doc
    ) : CodeLyricsUiState
    data class Unavailable(val track: Track) : CodeLyricsUiState
}

enum class CodeLyricsExportPhase { PREPARING, RENDERING }

sealed interface CodeLyricsExportState {
    data object Idle : CodeLyricsExportState
    data class Running(
        val progress: Float,
        val fps: Int,
        val phase: CodeLyricsExportPhase
    ) : CodeLyricsExportState
    data class Done(
        val file: File,
        val fpsUsed: Int,
        val note: String?,
        val hasAudio: Boolean
    ) : CodeLyricsExportState
    data class Failed(val message: String) : CodeLyricsExportState
}

class CodeLyricsViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = MusicRepository.getInstance()
    private val lyricsRepository = LyricsRepository(application)

    private var searchJob: Job? = null
    private var lyricsJob: Job? = null
    private var exportJob: Job? = null

    private val _query = MutableStateFlow("")
    val query = _query.asStateFlow()

    private val _results = MutableStateFlow<List<Track>>(emptyList())
    val results = _results.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching = _isSearching.asStateFlow()

    private val _selectedTrack = MutableStateFlow<Track?>(null)
    val selectedTrack = _selectedTrack.asStateFlow()

    private val _state = MutableStateFlow<CodeLyricsUiState>(CodeLyricsUiState.Idle)
    val state = _state.asStateFlow()

    private val _exportState = MutableStateFlow<CodeLyricsExportState>(CodeLyricsExportState.Idle)
    val exportState = _exportState.asStateFlow()

    private val _selectedFps = MutableStateFlow(CodeLyricsVideoExporter.FPS_OPTIONS.first())
    val selectedFps = _selectedFps.asStateFlow()

    private val _exportDark = MutableStateFlow(true)
    val exportDark = _exportDark.asStateFlow()

    private val _range = MutableStateFlow(0..30)
    val range = _range.asStateFlow()

    private val _rangeMaxSeconds = MutableStateFlow(60)
    val rangeMaxSeconds = _rangeMaxSeconds.asStateFlow()

    fun onQueryChange(value: String) {
        _query.value = value
        searchJob?.cancel()
        if (value.isBlank()) {
            _results.value = emptyList()
            _isSearching.value = false
            return
        }
        _isSearching.value = true
        searchJob = viewModelScope.launch {
            delay(320)
            try {
                val found = repository.searchTracks(value)
                    .filter { it.id.isNotBlank() && !it.isCollection && !it.isArtistProfile }
                    .distinctBy { it.id }
                if (_query.value == value) _results.value = found
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (_query.value == value) _results.value = emptyList()
            } finally {
                if (_query.value == value) _isSearching.value = false
            }
        }
    }

    fun select(track: Track) {
        _selectedTrack.value = track
        loadLyrics(track)
    }

    fun retry() {
        _selectedTrack.value?.let { loadLyrics(it) }
    }

    fun dismiss() {
        lyricsJob?.cancel()
        _selectedTrack.value = null
        _state.value = CodeLyricsUiState.Idle
    }

    fun selectFps(fps: Int) {
        _selectedFps.value = fps.coerceIn(30, 120)
    }

    fun selectExportTheme(dark: Boolean) {
        _exportDark.value = dark
    }

    fun setRange(startSec: Int, endSec: Int) {
        val min = CodeLyricsVideoExporter.MIN_RANGE_SECONDS
        val max = _rangeMaxSeconds.value.coerceAtLeast(1)
        var a = startSec.coerceIn(0, max)
        var b = endSec.coerceIn(0, max)
        if (b < a) {
            val tmp = a
            a = b
            b = tmp
        }
        if (b - a < min) {
            val old = _range.value
            if (a != old.first) a = b - min else b = a + min
            if (a < 0) {
                a = 0
                b = minOf(max, min)
            }
            if (b > max) {
                b = max
                a = maxOf(0, max - min)
            }
        }
        _range.value = a..b
    }

    fun exportVideo() {
        val ready = _state.value as? CodeLyricsUiState.Ready ?: return
        if (exportJob?.isActive == true) return
        val fps = _selectedFps.value
        val range = _range.value
        _exportState.value = CodeLyricsExportState.Running(0f, fps, CodeLyricsExportPhase.PREPARING)
        exportJob = viewModelScope.launch {
            val app = getApplication<Application>()
            val audioFile = try {
                downloadAudio(ready.track) { fraction ->
                    _exportState.value = CodeLyricsExportState.Running(
                        (fraction * 0.04f).coerceIn(0f, 0.04f),
                        fps,
                        CodeLyricsExportPhase.PREPARING
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            try {
                val outputDir = File(
                    app.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: app.filesDir,
                    "CodeLyrics"
                )
                val slug = ready.track.title
                    .lowercase()
                    .replace(Regex("[^a-z0-9]+"), "-")
                    .trim('-')
                    .ifEmpty { "code-lyrics" }
                    .take(48)
                val rangeStartMs = range.first * 1000L
                val rangeEndMs = range.last * 1000L
                if (ready.doc.units.none { it.endMs > rangeStartMs && it.timeMs < rangeEndMs }) {
                    _exportState.value = CodeLyricsExportState.Failed(
                        app.getString(zen.kana.app.R.string.code_lyrics_range_no_lyrics)
                    )
                    return@launch
                }
                val outputFile = File(outputDir, "$slug-${fps}fps-${range.first}s-${range.last}s.mp4")
                val result = CodeLyricsVideoExporter.export(
                    doc = ready.doc,
                    track = ready.track,
                    audioFile = audioFile,
                    fps = fps,
                    isDark = _exportDark.value,
                    range = rangeStartMs..rangeEndMs,
                    outputFile = outputFile
                ) { progress ->
                    val clamped = progress.coerceIn(0f, 1f)
                    _exportState.value = CodeLyricsExportState.Running(
                        clamped,
                        fps,
                        if (clamped < 0.06f) CodeLyricsExportPhase.PREPARING else CodeLyricsExportPhase.RENDERING
                    )
                }
                _exportState.value = CodeLyricsExportState.Done(
                    file = result.file,
                    fpsUsed = result.fpsUsed,
                    note = result.note,
                    hasAudio = audioFile != null
                )
            } catch (e: CancellationException) {
                _exportState.value = CodeLyricsExportState.Idle
                throw e
            } catch (e: Throwable) {
                _exportState.value = CodeLyricsExportState.Failed(e.message ?: "Export failed")
            } finally {
                runCatching { audioFile?.delete() }
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
        _exportState.value = CodeLyricsExportState.Idle
    }

    fun dismissExportResult() {
        if (_exportState.value !is CodeLyricsExportState.Running) {
            _exportState.value = CodeLyricsExportState.Idle
        }
    }

    fun saveToGallery(): Boolean {
        val done = _exportState.value as? CodeLyricsExportState.Done ?: return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val app = getApplication<Application>()
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, done.file.name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Kana")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = app.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            resolver.openOutputStream(uri)?.use { out ->
                done.file.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private suspend fun downloadAudio(track: Track, onProgress: (Float) -> Unit): File? =
        withContext(Dispatchers.IO) {
            val stream = repository.getAudioStream(track.url) ?: return@withContext null
            val client = HttpClientProvider.client.newBuilder()
                .callTimeout(150, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            val request = Request.Builder().url(stream.url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body ?: return@withContext null
                val total = body.contentLength()
                val file = File(
                    getApplication<Application>().cacheDir,
                    "code_lyrics_${track.id.hashCode()}.audio"
                )
                file.outputStream().use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var copied = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            copied += read
                            if (total > 0) onProgress((copied.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
                file
            }
        }

    private fun resetRangeFor(doc: CodeLyricsCompiler.Doc, track: Track) {
        val min = CodeLyricsVideoExporter.MIN_RANGE_SECONDS
        val maxSec = (if (track.durationSeconds > 0L) {
            track.durationSeconds.toInt()
        } else {
            (doc.durationMs / 1000L).toInt() + 5
        }).coerceAtLeast(min)
        _rangeMaxSeconds.value = maxSec
        val start = (doc.firstUnitMs / 1000L).toInt().coerceIn(0, maxOf(0, maxSec - min))
        val end = (start + 30).coerceAtMost(maxSec)
        _range.value = start..maxOf(end, minOf(maxSec, start + min))
    }

    private fun loadLyrics(track: Track) {
        lyricsJob?.cancel()
        _state.value = CodeLyricsUiState.Loading(track)
        lyricsJob = viewModelScope.launch {
            val lyrics = try {
                lyricsRepository.getLyrics(
                    trackId = track.id,
                    title = track.title,
                    artist = track.artist,
                    durationSeconds = track.durationSeconds,
                    autoTranslate = false
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            if (lyrics == null || lyrics.lines.isEmpty()) {
                _state.value = CodeLyricsUiState.Unavailable(track)
                return@launch
            }
            val doc = withContext(Dispatchers.Default) {
                try {
                    CodeLyricsCompiler.compile(lyrics, track)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
            }
            _state.value = if (doc == null || doc.units.isEmpty()) {
                CodeLyricsUiState.Unavailable(track)
            } else {
                resetRangeFor(doc, track)
                CodeLyricsUiState.Ready(track, lyrics, doc)
            }
        }
    }
}
