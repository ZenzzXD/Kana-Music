package zen.kana.app.data.cache

import android.content.Context
import android.content.SharedPreferences
import zen.kana.app.data.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class HistoryStore private constructor(context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(Dispatchers.IO.limitedParallelism(1) + SupervisorJob())

    private val _recentlyPlayed = MutableStateFlow<List<Track>>(emptyList())
    val recentlyPlayed: StateFlow<List<Track>> = _recentlyPlayed.asStateFlow()

    /* Search recents are plain query strings. The flow name stays `searchRecents`
       so existing view-model plumbing keeps working, but the payload is a query
       rather than a played track (played tracks live in recentlyPlayed above). */
    private val _searchRecents = MutableStateFlow<List<String>>(emptyList())
    val searchRecents: StateFlow<List<String>> = _searchRecents.asStateFlow()

    private var lastRecordedId: String? = null
    private var lastRecordedAt: Long = 0L

    init {
        /* load() is cheap: prefs are in-memory after first read, and HistoryStore is*/
        /* constructed lazily on first use (often from an IO path). Kept synchronous to*/
        /* avoid exposing an empty StateFlow to an immediate first reader.*/
        load()
    }

    @Synchronized
    fun recordTrackPlayed(track: Track) {
        val now = System.currentTimeMillis()
        /* Short window (3s): long enough to dedupe rapid double-fires of the same*/
        /* track, short enough to still record short tracks (<20s) that are replayed.*/
        if (track.id == lastRecordedId && (now - lastRecordedAt) < 3_000L) return
        lastRecordedId = track.id
        lastRecordedAt = now

        val nextRecent = (_recentlyPlayed.value.filterNot { it.id == track.id }).toMutableList().apply {
            add(0, track)
        }.take(MAX_ITEMS)
        _recentlyPlayed.value = nextRecent
        saveListAsync(KEY_RECENTS, nextRecent)

        recordPlayStat(track)
    }

    /* ── Statistik mendengarkan ──────────────────────────────────────────────
       Map trackId → { title, artist, thumb, plays, ms }. Dipakai halaman
       statistik untuk lagu teratas dan total waktu mendengarkan. */
    private val _playStats = MutableStateFlow<Map<String, TrackPlayStat>>(emptyMap())
    val playStats: StateFlow<Map<String, TrackPlayStat>> = _playStats.asStateFlow()

    data class TrackPlayStat(
        val track: Track,
        val plays: Int,
        val listenedMs: Long
    )

    @Synchronized
    private fun recordPlayStat(track: Track) {
        val next = _playStats.value.toMutableMap()
        val existing = next[track.id]
        next[track.id] = if (existing == null) {
            TrackPlayStat(track, plays = 1, listenedMs = 0L)
        } else {
            existing.copy(track = track, plays = existing.plays + 1)
        }
        _playStats.value = next
        saveStatsAsync(next)
    }

    /**
     * Tambahkan waktu mendengar untuk lagu yang sedang diputar. Dipanggil
     * berkala (tiap beberapa detik) oleh player sehingga waktu nyata tercatat,
     * bukan hanya jumlah putar.
     */
    @Synchronized
    fun addListeningTime(trackId: String, listenedMs: Long) {
        if (listenedMs <= 0L) return
        val current = _playStats.value[trackId] ?: return
        val next = _playStats.value.toMutableMap()
        next[trackId] = current.copy(listenedMs = current.listenedMs + listenedMs)
        _playStats.value = next
        saveStatsAsync(next)
    }

    /** Total waktu mendengar dalam periode terakhir [days] hari. */
    fun listenedMsLastDays(days: Int): Long {
        val since = System.currentTimeMillis() - days.toLong() * 24L * 60L * 60L * 1000L
        return dailyListeningMs.value
            .filterKeys { it >= since }
            .values
            .sum()
    }

    /** ms mendengar per hari (key: awal hari, epoch ms). */
    private val _dailyListeningMs = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val dailyListeningMs: StateFlow<Map<Long, Long>> = _dailyListeningMs.asStateFlow()

    @Synchronized
    fun addDailyListeningTime(listenedMs: Long) {
        if (listenedMs <= 0L) return
        val day = System.currentTimeMillis() / DAY_MS * DAY_MS
        val next = _dailyListeningMs.value.toMutableMap()
        next[day] = (next[day] ?: 0L) + listenedMs
        // Simpan 60 hari terakhir saja.
        if (next.size > 60) {
            val keep = next.entries.sortedByDescending { it.key }.take(60)
            next.clear()
            keep.forEach { (k, v) -> next[k] = v }
        }
        _dailyListeningMs.value = next
        saveDailyAsync(next)
    }

    private fun saveStatsAsync(stats: Map<String, TrackPlayStat>) {
        val snapshot = LinkedHashMap(stats)
        scope.launch {
            runCatching {
                val obj = JSONObject()
                for ((id, stat) in snapshot) {
                    obj.put(id, JSONObject().apply {
                        put("title", stat.track.title)
                        put("artist", stat.track.artist)
                        put("thumbnailUrl", stat.track.thumbnailUrl)
                        put("url", stat.track.url)
                        put("durationSeconds", stat.track.durationSeconds)
                        put("plays", stat.plays)
                        put("listenedMs", stat.listenedMs)
                    })
                }
                prefs.edit().putString(KEY_PLAY_STATS, obj.toString()).apply()
            }
        }
    }

    private fun saveDailyAsync(daily: Map<Long, Long>) {
        val snapshot = LinkedHashMap(daily)
        scope.launch {
            runCatching {
                val obj = JSONObject()
                snapshot.forEach { (day, ms) -> obj.put(day.toString(), ms) }
                prefs.edit().putString(KEY_DAILY_LISTEN, obj.toString()).apply()
            }
        }
    }

    @Synchronized
    fun clearStats() {
        _playStats.value = emptyMap()
        _dailyListeningMs.value = emptyMap()
        scope.launch {
            runCatching { prefs.edit().remove(KEY_PLAY_STATS).remove(KEY_DAILY_LISTEN).apply() }
        }
    }

    @Synchronized
    fun recordSearchQuery(query: String) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return
        val next = (_searchRecents.value.filterNot { it.equals(cleaned, ignoreCase = true) })
            .toMutableList()
            .apply { add(0, cleaned) }
            .take(MAX_ITEMS)
        _searchRecents.value = next
        saveQueriesAsync(next)
    }

    /**
     * Name kept for API compatibility (MusicViewModel.removeFromRecents calls this);
     * the argument is the recorded query string now that search recents only hold
     * queries.
     */
    @Synchronized
    fun removeFromRecents(trackId: String) {
        val updated = _searchRecents.value.filterNot { it == trackId }
        _searchRecents.value = updated
        saveQueriesAsync(updated)
    }

    @Synchronized
    fun clearRecents() {
        _searchRecents.value = emptyList()
        scope.launch {
            runCatching { prefs.edit().putString(KEY_SEARCH_RECENTS, "[]").apply() }
        }
    }

    private fun saveListAsync(key: String, tracks: List<Track>) {
        val snapshot = ArrayList(tracks)
        scope.launch {
            runCatching {
                val arr = JSONArray()
                for (t in snapshot) {
                    arr.put(JSONObject().apply {
                        put("id", t.id)
                        put("url", t.url)
                        put("title", t.title)
                        put("artist", t.artist)
                        put("thumbnailUrl", t.thumbnailUrl)
                        put("durationSeconds", t.durationSeconds)
                    })
                }
                prefs.edit().putString(key, arr.toString()).apply()
            }
        }
    }

    private fun saveQueriesAsync(queries: List<String>) {
        val snapshot = ArrayList(queries)
        scope.launch {
            runCatching {
                val arr = JSONArray()
                for (q in snapshot) {
                    arr.put(q)
                }
                prefs.edit().putString(KEY_SEARCH_RECENTS, arr.toString()).apply()
            }
        }
    }

    private fun load() {
        runCatching {
            val recents = parseTracks(prefs.getString(KEY_RECENTS, "[]") ?: "[]")
            _recentlyPlayed.value = recents
            val searchRaw = prefs.getString(KEY_SEARCH_RECENTS, null)
            if (searchRaw != null) {
                val parsed = parseSearchQueries(searchRaw)
                _searchRecents.value = parsed
                /* Rewrite the migrated layout (query strings) once so legacy track
                   JSON payloads never round-trip again. */
                saveQueriesAsync(parsed)
            }
        }
        runCatching {
            val statsRaw = prefs.getString(KEY_PLAY_STATS, null)
            if (statsRaw != null) {
                val obj = JSONObject(statsRaw)
                val map = HashMap<String, TrackPlayStat>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val id = keys.next()
                    val o = obj.optJSONObject(id) ?: continue
                    map[id] = TrackPlayStat(
                        track = Track(
                            id = id,
                            url = o.optString("url", ""),
                            title = o.optString("title", ""),
                            artist = o.optString("artist", ""),
                            thumbnailUrl = o.optString("thumbnailUrl", ""),
                            durationSeconds = o.optLong("durationSeconds", 0L)
                        ),
                        plays = o.optInt("plays", 0),
                        listenedMs = o.optLong("listenedMs", 0L)
                    )
                }
                _playStats.value = map
            }
        }
        runCatching {
            val dailyRaw = prefs.getString(KEY_DAILY_LISTEN, null)
            if (dailyRaw != null) {
                val obj = JSONObject(dailyRaw)
                val map = HashMap<Long, Long>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val day = key.toLongOrNull() ?: continue
                    map[day] = obj.optLong(key)
                }
                _dailyListeningMs.value = map
            }
        }
    }

    /* Accepts the current string-array layout and the retired track-object layout;
       object entries are read as their title so old installs keep a usable query
       instead of crashing or showing nothing. */
    private fun parseSearchQueries(raw: String): List<String> {
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val value = when (val item = arr.opt(i)) {
                is String -> item
                is JSONObject -> item.optString("title", "")
                else -> ""
            }
            val cleaned = value.trim()
            if (cleaned.isNotEmpty() && out.none { it.equals(cleaned, ignoreCase = true) }) {
                out.add(cleaned)
            }
        }
        return out.take(MAX_ITEMS)
    }

    private fun parseTracks(raw: String): List<Track> {
        val arr = JSONArray(raw)
        val out = ArrayList<Track>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            out.add(
                Track(
                    id = obj.optString("id"),
                    url = obj.optString("url"),
                    title = obj.optString("title"),
                    artist = obj.optString("artist"),
                    thumbnailUrl = obj.optString("thumbnailUrl"),
                    durationSeconds = obj.optLong("durationSeconds", 0L)
                )
            )
        }
        return out
    }

    companion object {
        private const val PREF_NAME = "kana_history_store"
        private const val KEY_RECENTS = "recents"
        private const val KEY_SEARCH_RECENTS = "search_recents"
        private const val KEY_PLAY_STATS = "play_stats"
        private const val KEY_DAILY_LISTEN = "daily_listen"
        private const val DAY_MS = 24L * 60L * 60L * 1000L
        private const val MAX_ITEMS = 30

        @Volatile
        private var INSTANCE: HistoryStore? = null

        fun getInstance(context: Context): HistoryStore {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: HistoryStore(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
