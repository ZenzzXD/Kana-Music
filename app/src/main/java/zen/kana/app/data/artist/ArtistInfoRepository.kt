package zen.kana.app.data.artist

import org.json.JSONArray
import org.json.JSONObject
import zen.kana.app.data.model.Track
import zen.kana.app.data.remote.HttpClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Info penyanyi — profil artis + SEMUA lagu urut jumlah ditonton + deskripsi.
 *
 * Scraping mengikuti konvensi `ytmusic.mjs` (ayashiiiyo):
 *  - konteks InnerTube diambil langsung dari music.youtube.com
 *    (INNERTUBE_API_KEY, INNERTUBE_CLIENT_VERSION, visitorData),
 *  - filter pencarian artis: FILTER_PARAMS.artists,
 *  - parsing musicResponsiveListItemRenderer persis seperti parseResponsiveItem
 *    (artis dari run ber-browseId UC, durasi, plays/views, videoId).
 * Daftar lagu lengkap diambil dari playlist "Show all" pada shelf lagu artis.
 */
object ArtistInfoRepository {

    private const val BASE = "https://music.youtube.com"
    private const val API_BASE = "$BASE/youtubei/v1"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    private const val DEFAULT_CLIENT_VERSION = "1.20261011.16.00"
    private const val CONFIG_TTL_MS = 30 * 60 * 1000L

    /** FILTER_PARAMS.artists dari ytmusic.mjs. */
    private const val ARTIST_FILTER = "EgWKAQIgAWoSEAUQAxAJEAoQERAQEAQQDhAV"

    /** Batas halaman daftar lagu artis (100 lagu per halaman) agar tidak looping. */
    private const val MAX_SONG_PAGES = 12

    private val API_KEY_REGEX = Regex("\"INNERTUBE_API_KEY\":\\s*\"([^\"]+)\"")
    private val CLIENT_VERSION_REGEX = Regex("\"INNERTUBE_CLIENT_VERSION\":\\s*\"([^\"]+)\"")
    private val DURATION_TEXT_REGEX = Regex("""^\d{1,2}(?::\d{2}){1,2}$""")
    /** Teks jumlah tayang, mis. "165M plays", "781K views", "1,2 jt ditonton". */
    private val VIEW_TEXT_REGEX = Regex(
        """([\d.,]+)\s*(miliar|juta|ribu|rb|jt|[KMB])?\s*(?:x\s*)?(?:plays|views|ditonton|diputar)""",
        RegexOption.IGNORE_CASE
    )

    private data class InnertubeConfig(
        val apiKey: String?,
        val clientVersion: String,
        val visitorData: String?,
        val context: JSONObject
    )

    @Volatile
    private var cachedConfig: InnertubeConfig? = null

    @Volatile
    private var cachedConfigAtMs = 0L

    /** Album / single / playlist yang ditampilkan di halaman artis. */
    data class ArtistCollection(
        val title: String,
        val browseId: String,
        val thumbnailUrl: String?,
        val subtitle: String?
    )

    data class ArtistProfile(
        val browseId: String,
        val name: String,
        val thumbnail: String?,
        val description: String?,
        val subscriberCount: String?,
        /** Semua lagu artis, urut jumlah ditonton (terbanyak dulu). */
        val songs: List<Track>,
        val songCount: Int,
        /** Carousel Album dari halaman artis. */
        val albums: List<ArtistCollection> = emptyList(),
        /** Carousel Singles & EPs dari halaman artis. */
        val singles: List<ArtistCollection> = emptyList(),
        /** Carousel Playlist dari halaman artis. */
        val playlists: List<ArtistCollection> = emptyList()
    )

    /* ── Konteks InnerTube (sama seperti getInnertubeConfig di ytmusic.mjs) ── */

    private fun innertubeConfig(): InnertubeConfig {
        val now = System.currentTimeMillis()
        cachedConfig?.let { if (now - cachedConfigAtMs < CONFIG_TTL_MS) return it }

        var apiKey: String? = null
        var clientVersion = DEFAULT_CLIENT_VERSION
        try {
            val req = Request.Builder()
                .url(BASE)
                .header("User-Agent", UA)
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()
            HttpClientProvider.client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val html = resp.body?.string().orEmpty()
                    apiKey = API_KEY_REGEX.find(html)?.groupValues?.get(1)
                    clientVersion = CLIENT_VERSION_REGEX.find(html)?.groupValues?.get(1)
                        ?: DEFAULT_CLIENT_VERSION
                }
            }
        } catch (_: Exception) {
        }

        var visitorData: String? = null
        try {
            val req = Request.Builder()
                .url("https://www.youtube.com/sw.js_data")
                .header("User-Agent", UA)
                .build()
            HttpClientProvider.client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val text = resp.body?.string().orEmpty()
                    if (text.length > 5) {
                        val root = JSONArray(text.substring(5))
                        // Jalur [0][2][0][0][13] sama seperti ytmusic.mjs.
                        visitorData = root.optJSONArray(0)?.optJSONArray(2)
                            ?.optJSONArray(0)?.optJSONArray(0)?.optString(13)
                            ?.takeIf { it.isNotBlank() }
                    }
                }
            }
        } catch (_: Exception) {
        }

        val context = JSONObject().apply {
            put("client", JSONObject().apply {
                put("clientName", "WEB_REMIX")
                put("clientVersion", clientVersion)
                put("hl", "en")
                put("gl", "US")
                if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
            })
        }
        val config = InnertubeConfig(apiKey, clientVersion, visitorData, context)
        cachedConfig = config
        cachedConfigAtMs = now
        return config
    }

    /* ── Artis ── */

    /** Resolve nama artis → browseId halaman artis (filter artists dari ytmusic.mjs). */
    private suspend fun resolveArtistBrowseId(name: String): String? = withContext(Dispatchers.IO) {
        val root = post("search", JSONObject().apply {
            put("query", name)
            put("params", ARTIST_FILTER)
        }) ?: return@withContext null

        // Kumpulkan SEMUA kandidat artis (bukan hanya yang pertama) beserta
        // nama yang ditampilkan, lalu pilih yang paling cocok dengan query.
        // Ini mencegah bug "Denny Caknan" salah diarahkan ke artis lain.
        data class Candidate(val browseId: String, val artistName: String)
        val candidates = mutableListOf<Candidate>()

        walk(root) { node ->
            val r = node.optJSONObject("musicResponsiveListItemRenderer") ?: return@walk true
            val nav = r.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                ?: return@walk true
            val browseId = nav.optString("browseId", "")
            if (!browseId.startsWith("UC")) return@walk true
            val displayName = flexRuns(r, 0)?.optJSONObject(0)?.optString("text", "").orEmpty()
            if (candidates.none { it.browseId == browseId }) {
                candidates.add(Candidate(browseId, displayName))
            }
            true
        }

        if (candidates.isEmpty()) return@withContext null

        val queryNorm = normalizeName(name)
        val scored = candidates.map { c ->
            val cn = normalizeName(c.artistName)
            val score = when {
                cn == queryNorm -> 100
                cn.contains(queryNorm) || queryNorm.contains(cn) -> 70
                tokenOverlap(queryNorm, cn) -> 50
                else -> 0
            }
            c to score
        }
        val best = scored.maxByOrNull { it.second }
        if (best == null || best.second <= 0) {
            return@withContext if (candidates.size == 1) candidates[0].browseId else null
        }
        best.first.browseId
    }

    private fun normalizeName(value: String): String =
        value.lowercase()
            .replace(Regex("""\s*[\(\[].*?[\)\]]"""), "")
            .replace(Regex("""[^a-z0-9 ]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

    /** Buang "feat./ft.", ambil artis utama (sebelum koma / & / feat / ft / x). */
    private fun cleanArtistName(raw: String): String {
        var s = raw.trim()
        s = s.replace(Regex("""(?i)\s+(feat\.?|ft\.?|featuring)\s+.*$"""), "")
        s = s.split(Regex("""\s*[,&/]\s*"""))[0]
        s = s.replace(Regex("""[\(\[]\s*[^\)\]]*\s*[\)\]]"""), "").trim()
        return s.trim()
    }

    private fun tokenOverlap(query: String, candidate: String): Boolean {
        val qTokens = query.split(" ").filter { it.length >= 3 }.toSet()
        if (qTokens.isEmpty()) return false
        val cTokens = candidate.split(" ").filter { it.length >= 3 }.toSet()
        val shared = qTokens.intersect(cTokens)
        return shared.size >= maxOf(1, qTokens.size / 2)
    }

    /** Profil artis lengkap + semua lagu urut jumlah ditonton. */
    suspend fun getArtistInfo(rawName: String): ArtistProfile? = withContext(Dispatchers.IO) {
        if (rawName.isBlank()) return@withContext null
        val name = cleanArtistName(rawName)
        if (name.isBlank()) return@withContext null
        val browseId = resolveArtistBrowseId(name) ?: return@withContext null
        val root = post("browse", JSONObject().apply { put("browseId", browseId) })
            ?: return@withContext null

        var title = name
        var thumbnail: String? = null
        var description: String? = null
        var subscriber: String? = null
        val shelfSongs = mutableListOf<Track>()
        val albums = mutableListOf<ArtistCollection>()
        val singles = mutableListOf<ArtistCollection>()
        val playlists = mutableListOf<ArtistCollection>()
        // "Show all" pada shelf Top songs → playlist berisi SEMUA lagu artis.
        var songsPlaylistId: String? = null
        var songsPlaylistParams: String? = null

        // Header artis (musicImmersiveHeaderRenderer), seperti getArtist di gist.
        walk(root) { node ->
            val hdr = node.optJSONObject("musicImmersiveHeaderRenderer")
                ?: node.optJSONObject("musicVisualHeaderRenderer")
                ?: return@walk true
            title = runText(hdr.optJSONObject("title")?.optJSONArray("runs")).ifBlank { title }
            val headerDescription = runText(hdr.optJSONObject("description")?.optJSONArray("runs"))
            if (headerDescription.isNotBlank()) description = headerDescription
            subscriber = firstText(hdr.optJSONObject("subscriptionButton")
                ?.optJSONObject("subscribeButtonRenderer")?.optJSONObject("subscriberCountText"))
                ?: firstText(hdr.optJSONObject("subscriberCountText")) ?: subscriber
            thumbnail = pickThumb(hdr.optJSONObject("thumbnail"))
            return@walk false
        }

        // Deskripsi, baris lagu dari shelf, dan endpoint daftar lagu lengkap.
        walk(root) { node ->
            if (description == null) {
                node.optJSONObject("musicDescriptionShelfRenderer")?.let { shelf ->
                    description = shelf.optJSONObject("description")?.let { firstText(it) }
                        ?: description
                }
            }
            node.optJSONObject("musicShelfRenderer")?.let { shelf ->
                if (songsPlaylistId == null) {
                    val be = shelf.optJSONObject("bottomEndpoint")?.optJSONObject("browseEndpoint")
                        ?: shelf.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)
                            ?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                    val bid = be?.optString("browseId", "").orEmpty()
                    if (bid.startsWith("VL")) {
                        songsPlaylistId = bid
                        songsPlaylistParams = be?.optString("params", "")?.takeIf { it.isNotBlank() }
                    }
                }
            }
            node.optJSONObject("musicResponsiveListItemRenderer")?.let { row ->
                parseSongRow(row)?.let { track ->
                    if (shelfSongs.none { it.id == track.id }) shelfSongs.add(track)
                }
            }
            // Carousel Album / Singles & EPs / Playlists (musicTwoRowItemRenderer).
            node.optJSONObject("musicCarouselShelfRenderer")?.let { carousel ->
                val shelfTitle = runText(
                    carousel.optJSONObject("header")
                        ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                        ?.optJSONObject("title")?.optJSONArray("runs")
                ).lowercase()
                val items = carousel.optJSONArray("contents") ?: JSONArray()
                for (i in 0 until items.length()) {
                    val twoRow = items.optJSONObject(i)?.optJSONObject("musicTwoRowItemRenderer")
                        ?: continue
                    val itemTitle = runText(twoRow.optJSONObject("title")?.optJSONArray("runs"))
                    val browseId = twoRow.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("browseEndpoint")?.optString("browseId", "").orEmpty()
                    if (itemTitle.isBlank() || browseId.isBlank()) continue
                    val thumbs = twoRow.optJSONObject("thumbnailRenderer")
                        ?.optJSONObject("musicThumbnailRenderer")
                        ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                    val thumb = if (thumbs != null && thumbs.length() > 0) {
                        thumbs.optJSONObject(thumbs.length() - 1)?.optString("url")
                    } else {
                        null
                    }
                    val subtitle = runText(twoRow.optJSONObject("subtitle")?.optJSONArray("runs"))
                    val collection = ArtistCollection(itemTitle, browseId, thumb, subtitle.ifBlank { null })
                    val target = when {
                        shelfTitle.contains("album") -> albums
                        shelfTitle.contains("single") || shelfTitle.contains("ep") -> singles
                        shelfTitle.contains("playlist") -> playlists
                        else -> null
                    }
                    target?.let { list ->
                        if (list.none { it.browseId == collection.browseId }) list.add(collection)
                    }
                }
            }
            true
        }

        if (description == null) {
            walk(root) { node ->
                node.optJSONObject("about")?.let { about ->
                    description = firstText(about.optJSONObject("description")) ?: description
                }
                description == null
            }
        }

        // Seluruh lagu dari playlist "Show all" (plus halaman kontinuasi).
        val playlistSongs = songsPlaylistId?.let { fetchSongsPlaylist(it, songsPlaylistParams) }
            ?: emptyList()

        // Gabungkan, dedupe per videoId, urutkan sesuai jumlah ditonton.
        val merged = LinkedHashMap<String, Track>()
        (playlistSongs + shelfSongs).forEach { track ->
            val existing = merged[track.id]
            merged[track.id] = when {
                existing == null -> track
                existing.viewCount <= 0L && track.viewCount > 0L -> track
                existing.durationSeconds <= 0L && track.durationSeconds > 0L -> track
                else -> existing
            }
        }
        val songs = merged.values.sortedWith(
            compareByDescending<Track> { it.viewCount }.thenBy { it.title.lowercase() }
        )

        if (songs.isEmpty() && title == name && description == null) return@withContext null
        ArtistProfile(
            browseId = browseId,
            name = title,
            thumbnail = thumbnail,
            description = description,
            subscriberCount = subscriber,
            songs = songs,
            songCount = songs.size,
            albums = albums,
            singles = singles,
            playlists = playlists
        )
    }

    /** Semua lagu dari playlist artis, termasuk halaman kontinuasi berikutnya. */
    private fun fetchSongsPlaylist(browseId: String, params: String?): List<Track> {
        val result = mutableListOf<Track>()
        val seen = mutableSetOf<String>()
        var response = post("browse", JSONObject().apply {
            put("browseId", browseId)
            if (!params.isNullOrBlank()) put("params", params)
        }) ?: return result

        var page = 0
        while (true) {
            walk(response) { node ->
                node.optJSONObject("musicResponsiveListItemRenderer")?.let { row ->
                    parseSongRow(row)?.let { track ->
                        if (seen.add(track.id)) result.add(track)
                    }
                }
                true
            }
            val token = findContinuationToken(response) ?: break
            if (page >= MAX_SONG_PAGES - 1) break
            response = post("browse", JSONObject().apply { put("continuation", token) }) ?: break
            page++
        }
        return result
    }

    /* ── Parsing item (sama seperti parseResponsiveItem di ytmusic.mjs) ── */

    private fun parseSongRow(r: JSONObject): Track? {
        val col0 = flexRuns(r, 0) ?: return null
        val col1 = flexRuns(r, 1)
        val col2 = flexRuns(r, 2)

        val title = col0.optJSONObject(0)?.optString("text", "")?.trim().orEmpty()
        if (title.isEmpty()) return null

        // Artis: run dengan browseEndpoint browseId UC.
        val artists = mutableListOf<String>()
        for (runs in listOfNotNull(col1, col2)) {
            for (i in 0 until runs.length()) {
                val run = runs.optJSONObject(i) ?: continue
                val artistId = run.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("browseEndpoint")?.optString("browseId", "").orEmpty()
                if (!artistId.startsWith("UC")) continue
                val artistName = run.optString("text", "").trim()
                if (artistName.isNotEmpty() && artists.none { it.equals(artistName, ignoreCase = true) }) {
                    artists.add(artistName)
                }
            }
        }

        fun findRunText(runs: JSONArray?, predicate: (String) -> Boolean): String? {
            if (runs == null) return null
            for (i in 0 until runs.length()) {
                val t = runs.optJSONObject(i)?.optString("text", "")?.trim().orEmpty()
                if (t.isNotEmpty() && predicate(t)) return t
            }
            return null
        }

        val durationText = findRunText(col1) { DURATION_TEXT_REGEX.matches(it) }
            ?: findRunText(col2) { DURATION_TEXT_REGEX.matches(it) }
            ?: r.optJSONArray("fixedColumns")?.optJSONObject(0)
                ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                ?.optJSONObject("text")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")

        val playsText = findRunText(col1) { it.contains("plays") || it.contains("views") }
            ?: findRunText(col2) { it.contains("plays") || it.contains("views") }

        val videoId = r.optJSONObject("playlistItemData")?.optString("videoId", "").orEmpty()
            .ifBlank {
                r.optJSONObject("overlay")?.optJSONObject("musicItemThumbnailOverlayRenderer")
                    ?.optJSONObject("content")?.optJSONObject("musicPlayButtonRenderer")
                    ?.optJSONObject("playNavigationEndpoint")?.optJSONObject("watchEndpoint")
                    ?.optString("videoId", "").orEmpty()
            }
            .ifBlank {
                col0.optJSONObject(0)?.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("watchEndpoint")?.optString("videoId", "").orEmpty()
            }
        if (videoId.isBlank()) return null

        val thumbs = r.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumbUrl = thumbs?.let { arr ->
            if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null
        }.orEmpty()

        return Track(
            id = videoId,
            url = "https://www.youtube.com/watch?v=$videoId",
            title = title,
            artist = artists.joinToString(", ").ifBlank { "Unknown Artist" },
            thumbnailUrl = thumbUrl,
            durationSeconds = parseDurationText(durationText ?: ""),
            viewCount = parseViewCount(playsText ?: "")
        )
    }

    private fun flexRuns(r: JSONObject, index: Int): JSONArray? =
        r.optJSONArray("flexColumns")?.optJSONObject(index)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")?.optJSONArray("runs")

    private fun runText(runs: JSONArray?): String {
        if (runs == null) return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) sb.append(runs.optJSONObject(i)?.optString("text", "") ?: "")
        return sb.toString().trim()
    }

    /** "165M plays" / "781K views" / "1,2 jt ditonton" → angka bulat. */
    private fun parseViewCount(text: String): Long {
        val match = VIEW_TEXT_REGEX.find(text) ?: return 0L
        val numberText = match.groupValues[1]
        val multiplier = when (match.groupValues[2].lowercase()) {
            "k", "rb", "ribu" -> 1_000L
            "m", "jt", "juta" -> 1_000_000L
            "b", "miliar" -> 1_000_000_000L
            else -> 1L
        }
        val value = if (multiplier > 1L) {
            // "6.5M" / "1,2 jt" → satu pemisah terakhir adalah desimal.
            numberText.replace(",", ".").toDoubleOrNull()
        } else {
            // Angka polos: "1,234,567" / "1.234.567" → buang pemisah ribuan.
            numberText.replace(".", "").replace(",", "").toDoubleOrNull()
        } ?: return 0L
        return (value * multiplier).toLong()
    }

    private fun parseDurationText(text: String): Long {
        val clean = text.trim()
        if (!DURATION_TEXT_REGEX.matches(clean)) return 0L
        val parts = clean.split(":")
        return try {
            when (parts.size) {
                2 -> parts[0].toLong() * 60 + parts[1].toLong()
                3 -> parts[0].toLong() * 3600 + parts[1].toLong() * 60 + parts[2].toLong()
                else -> 0L
            }
        } catch (_: Exception) {
            0L
        }
    }

    private fun findContinuationToken(root: JSONObject): String? {
        var token: String? = null
        // Utamakan kontinuasi daftar (continuationItemRenderer di akhir list).
        walk(root) { node ->
            val t = node.optJSONObject("continuationItemRenderer")
                ?.optJSONObject("continuationEndpoint")
                ?.optJSONObject("continuationCommand")
                ?.optString("token", "").orEmpty()
            if (t.isNotEmpty()) {
                token = t
                return@walk false
            }
            true
        }
        if (token != null) return token
        walk(root) { node ->
            val t = node.optJSONObject("continuationCommand")?.optString("token", "").orEmpty()
            if (t.isNotEmpty()) {
                token = t
                return@walk false
            }
            true
        }
        return token
    }

    /* ── Request ── */

    /** POST InnerTube seperti apiRequest di ytmusic.mjs (context digabung di sini). */
    private fun post(endpoint: String, payload: JSONObject): JSONObject? = try {
        val config = innertubeConfig()
        val url = StringBuilder("$API_BASE/$endpoint?prettyPrint=false")
        if (!config.apiKey.isNullOrBlank()) url.append("&key=").append(config.apiKey)

        val body = JSONObject().apply {
            put("context", config.context)
            val keys = payload.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                put(key, payload.opt(key))
            }
        }

        val req = Request.Builder()
            .url(url.toString())
            .header("Content-Type", "application/json")
            .header("Origin", BASE)
            .header("Referer", "$BASE/")
            .header("User-Agent", UA)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        HttpClientProvider.client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) null
            else JSONObject(resp.body?.string() ?: return null)
        }
    } catch (_: Exception) {
        null
    }

    /* ── Helpers ── */

    private fun firstText(node: JSONObject?): String? {
        if (node == null) return null
        val runs = node.optJSONArray("runs")
        if (runs != null) return runText(runs).ifEmpty { null }
        return node.optString("simpleText", "").trim().ifEmpty { null }
    }

    private fun pickThumb(node: JSONObject?): String? {
        if (node == null) return null
        val arr = node.optJSONArray("thumbnails")
            ?: node.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            ?: node.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            ?: return null
        if (arr.length() == 0) return null
        return arr.optJSONObject(arr.length() - 1)?.optString("url")
    }

    private fun walk(node: Any?, visit: (JSONObject) -> Boolean) {
        when (node) {
            is JSONObject -> {
                if (visit(node)) {
                    val keys = node.keys()
                    while (keys.hasNext()) walk(node.opt(keys.next()), visit)
                }
            }
            is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i), visit)
        }
    }
}
