package zen.kana.app.data.lyrics.providers

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import okhttp3.MediaType.Companion.toMediaType
import zen.kana.app.data.lyrics.LyricsData
import zen.kana.app.data.lyrics.LyricLine
import zen.kana.app.data.lyrics.LyricWord
import zen.kana.app.data.lyrics.LrcParser
import zen.kana.app.data.remote.HttpClientProvider

/**
 * LRCLib — https://lrclib.net. Public, no auth. Returns syncedLyrics (LRC)
 * and/or plainLyrics.
 */
internal class LrcLibProvider : LyricsProvider {
    override val id = LyricsProviderId.LRCLIB

    override suspend fun fetch(query: LyricsQuery): ProviderResult = withContext(Dispatchers.IO) {
        if (query.title.isBlank()) return@withContext ProviderResult.Empty
        try {
            val exactUrl = StringBuilder("https://lrclib.net/api/get?track_name=")
                .append(ProviderHttp.enc(query.title))
                .append("&artist_name=").append(ProviderHttp.enc(query.artist))
                .append("&album_name=")
            if (query.durationSeconds > 0) exactUrl.append("&duration=").append(query.durationSeconds)
            val (exactCode, exactBody) = ProviderHttp.get(exactUrl.toString(), mapOf("Accept" to "application/json"))
            if (exactCode == 200 && !exactBody.isNullOrBlank()) {
                val obj = runCatching { JSONObject(exactBody) }.getOrNull()
                if (obj != null) {
                    val built = buildResult(obj, query)
                    if (built != null) return@withContext built
                }
            }
            val searchUrl = "https://lrclib.net/api/search?track_name=${ProviderHttp.enc(query.title)}&artist_name=${ProviderHttp.enc(query.artist)}&limit=10"
            val (code, body) = ProviderHttp.get(searchUrl, mapOf("Accept" to "application/json"))
            if (code != 200 || body.isNullOrBlank()) return@withContext ProviderResult.Empty
            val arr = runCatching { JSONArray(body) }.getOrNull() ?: return@withContext ProviderResult.Empty
            val list = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.filter {
                it.optString("syncedLyrics", "").isNotBlank() || it.optString("plainLyrics", "").isNotBlank()
            }
            if (list.isEmpty()) return@withContext ProviderResult.Empty
            val best = CandidatePicker.pickBest(
                list = list,
                title = { it.optString("trackName") },
                artist = { it.optString("artistName") },
                durationSeconds = { it.optDouble("duration", 0.0).toLong() },
                queryTitle = query.title,
                queryArtist = query.artist,
                queryDurationSec = query.durationSeconds
            ) ?: return@withContext ProviderResult.Empty
            buildResult(best, query) ?: ProviderResult.Empty
        } catch (e: Exception) {
            ProviderResult.Error(e.message)
        }
    }

    private fun buildResult(obj: JSONObject, query: LyricsQuery): ProviderResult? {
        val synced = obj.optString("syncedLyrics", "")
        if (synced.isNotBlank()) {
            val data = ProviderTextParser.toLyricsData(query.trackId, query.title, query.artist, synced, forcedSynced = true)
            if (data != null && data.lines.isNotEmpty()) {
                return ProviderResult.Success(data, id, synced = true, detail = "LRCLib synced")
            }
        }
        val plain = obj.optString("plainLyrics", "")
        if (plain.isNotBlank()) {
            val data = ProviderTextParser.toLyricsData(query.trackId, query.title, query.artist, plain, forcedSynced = false)
            if (data != null && data.lines.isNotEmpty()) {
                return ProviderResult.Success(data, id, synced = false, detail = "LRCLib plain")
            }
        }
        return null
    }
}

/**
 * LRCRed — https://lrc.red. Search endpoint + TTML asset endpoint keyed by
 * ISRC or lyricsUrl.
 */
internal class LrcRedProvider : LyricsProvider {
    override val id = LyricsProviderId.LRCRED

    override suspend fun fetch(query: LyricsQuery): ProviderResult = withContext(Dispatchers.IO) {
        if (query.title.isBlank()) return@withContext ProviderResult.Empty
        try {
            val primary = "https://lrc.red/api/v1?track=${ProviderHttp.enc(query.title)}&artist=${ProviderHttp.enc(query.artist)}" +
                (if (query.durationSeconds > 0) "&duration=${query.durationSeconds}" else "")
            var hits = fetchHits(primary, "results")
            if (hits.isEmpty()) {
                val fallback = "https://lrc.red/search.json?q=${ProviderHttp.enc(query.title + " " + query.artist)}"
                hits = fetchHits(fallback, "hits")
            }
            if (hits.isEmpty()) return@withContext ProviderResult.Empty
            val best = CandidatePicker.pickBest(
                list = hits,
                title = { it.optString("track_name").ifBlank { it.optString("title") } },
                artist = { it.optString("artist_name").ifBlank { it.optString("artist") } },
                durationSeconds = { it.optDouble("duration", 0.0).toLong() },
                queryTitle = query.title,
                queryArtist = query.artist,
                queryDurationSec = query.durationSeconds
            ) ?: return@withContext ProviderResult.Empty
            val url = best.optString("lyricsUrl", "").ifBlank {
                val isrc = best.optString("isrc", "")
                if (isrc.isNotBlank()) "https://lrc.red/s/$isrc.ttml" else ""
            }
            if (url.isBlank()) return@withContext ProviderResult.Empty
            val (tCode, tBody) = ProviderHttp.get(url)
            if (tCode != 200 || tBody.isNullOrBlank()) return@withContext ProviderResult.Empty
            val lrc = ProviderTextParser.ttmlToLrc(tBody)
            val data = ProviderTextParser.toLyricsData(query.trackId, query.title, query.artist, lrc, forcedSynced = true)
            if (data != null && data.lines.isNotEmpty()) ProviderResult.Success(data, id, synced = true, detail = "LRCRed TTML")
            else ProviderResult.Empty
        } catch (e: Exception) {
            ProviderResult.Error(e.message)
        }
    }

    private fun fetchHits(url: String, arrayKey: String): List<JSONObject> {
        val (code, body) = ProviderHttp.get(url, mapOf("Accept" to "application/json"))
        if (code != 200 || body.isNullOrBlank()) return emptyList()
        return runCatching {
            val obj = JSONObject(body)
            val arr = obj.optJSONArray(arrayKey) ?: return emptyList()
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        }.getOrDefault(emptyList())
    }
}

/**
 * KuGou — Chinese lyrics provider. Multi-step: search song, resolve lyric id,
 * download base64 LRC.
 */
internal class KuGouProvider : LyricsProvider {
    override val id = LyricsProviderId.KUGOU

    override suspend fun fetch(query: LyricsQuery): ProviderResult = withContext(Dispatchers.IO) {
        if (query.title.isBlank()) return@withContext ProviderResult.Empty
        val headers = mapOf(
            "User-Agent" to "ktor-client",
            "Accept" to "application/json,text/html,text/plain"
        )
        try {
            val cleanTitle = query.title.replace(Regex("""\(.*?\)|（.*?）|「.*?」|『.*?』|<.*?>|《.*?》|〈.*?〉|＜.*?＞"""), "").trim()
            val creator = query.artist
                .replace(Regex(""",\s*"""), "、")
                .replace(Regex("""\s*&\s*"""), "、")
                .replace(".", "")
                .replace("和", "、")
                .replace(Regex("""\(.*?\)|（.*?）"""), "")
                .trim()
            val fullQuery = "$cleanTitle - $creator"
            val songs = mutableListOf<JSONObject>()
            for (keyword in listOf(cleanTitle, fullQuery)) {
                val url = "https://mobileservice.kugou.com/api/v3/search/song?version=9108&plat=0&pagesize=8&showtype=0&keyword=${ProviderHttp.enc(keyword)}"
                val (_, body) = ProviderHttp.get(url, headers)
                if (body.isNullOrBlank()) continue
                val info = runCatching {
                    JSONObject(body).optJSONObject("data")?.optJSONArray("info")
                }.getOrNull() ?: continue
                for (i in 0 until info.length()) {
                    val item = info.optJSONObject(i) ?: continue
                    val hash = item.optString("hash")
                    if (songs.none { it.optString("hash") == hash }) songs.add(item)
                }
            }
            val song = CandidatePicker.pickBest(
                list = songs,
                title = { it.optString("songname") },
                artist = { it.optString("singername") },
                durationSeconds = { it.optDouble("duration", 0.0).toLong() },
                queryTitle = query.title,
                queryArtist = query.artist,
                queryDurationSec = query.durationSeconds
            ) ?: return@withContext ProviderResult.Empty
            val hash = song.optString("hash")
            if (hash.isBlank()) return@withContext ProviderResult.Empty
            val durationMs = song.optDouble("duration", 0.0).toLong() * 1000
            val candidates = mutableListOf<JSONObject>()
            val byHash = "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&hash=$hash&duration=$durationMs"
            collectCandidates(byHash, headers, candidates)
            if (candidates.isEmpty()) {
                val byKeyword = "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=${ProviderHttp.enc(fullQuery)}&duration=$durationMs"
                collectCandidates(byKeyword, headers, candidates)
            }
            val cand = CandidatePicker.pickBest(
                list = candidates,
                title = { it.optString("song") },
                artist = { it.optString("singer") },
                durationSeconds = { it.optDouble("duration", 0.0).toLong() / 1000 },
                queryTitle = query.title,
                queryArtist = query.artist,
                queryDurationSec = query.durationSeconds
            ) ?: return@withContext ProviderResult.Empty
            val dlUrl = "https://lyrics.kugou.com/download?fmt=lrc&charset=utf8&client=pc&ver=1&id=${cand.optString("id")}&accesskey=${cand.optString("accesskey")}"
            val (dlCode, dlBody) = ProviderHttp.get(dlUrl, headers)
            if (dlCode != 200 || dlBody.isNullOrBlank()) return@withContext ProviderResult.Empty
            val content = runCatching {
                JSONObject(dlBody).optString("content", "")
            }.getOrDefault("")
            if (content.isBlank()) return@withContext ProviderResult.Empty
            val lrc = ProviderTextParser.decodeHtml(java.util.Base64.getDecoder().decode(content).toString(Charsets.UTF_8))
            val data = ProviderTextParser.toLyricsData(query.trackId, query.title, query.artist, lrc, forcedSynced = true)
            if (data != null && data.lines.isNotEmpty()) ProviderResult.Success(data, id, synced = true, detail = "KuGou")
            else ProviderResult.Empty
        } catch (e: Exception) {
            ProviderResult.Error(e.message)
        }
    }

    private fun collectCandidates(url: String, headers: Map<String, String>, out: MutableList<JSONObject>) {
        val (_, body) = ProviderHttp.get(url, headers)
        if (body.isNullOrBlank()) return
        runCatching {
            val arr = JSONObject(body).optJSONArray("candidates") ?: return
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let(out::add)
        }
    }
}

/**
 * BiniLyrics — https://lyrics-api.binimum.org/. Returns synced TTML or plain.
 */
internal class BiniLyricsProvider : LyricsProvider {
    override val id = LyricsProviderId.BINILYRICS

    override suspend fun fetch(query: LyricsQuery): ProviderResult = withContext(Dispatchers.IO) {
        if (query.title.isBlank()) return@withContext ProviderResult.Empty
        try {
            val url = "https://lyrics-api.binimum.org/?track=${ProviderHttp.enc(query.title)}&artist=${ProviderHttp.enc(query.artist)}" +
                (query.album?.let { "&album=${ProviderHttp.enc(it)}" } ?: "") +
                (if (query.durationSeconds > 0) "&duration=${query.durationSeconds}" else "")
            val (code, body) = ProviderHttp.get(url, mapOf("Accept" to "application/json"))
            if (code != 200 || body.isNullOrBlank()) return@withContext ProviderResult.Empty
            val arr = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: return@withContext ProviderResult.Empty
            val list = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            if (list.isEmpty()) return@withContext ProviderResult.Empty
            val best = CandidatePicker.pickBest(
                list, { it.optString("track_name") }, { it.optString("artist_name") },
                { it.optDouble("duration", 0.0).toLong() }, query.title, query.artist, query.durationSeconds
            ) ?: return@withContext ProviderResult.Empty
            val lyricsUrl = best.optString("lyricsUrl", "")
            if (lyricsUrl.isNotBlank()) {
                val (tCode, tBody) = ProviderHttp.get(lyricsUrl)
                if (tCode == 200 && !tBody.isNullOrBlank()) {
                    val lrc = ProviderTextParser.ttmlToLrc(tBody)
                    val data = ProviderTextParser.toLyricsData(query.trackId, query.title, query.artist, lrc, forcedSynced = true)
                    if (data != null && data.lines.isNotEmpty()) return@withContext ProviderResult.Success(data, id, synced = true, detail = "BiniLyrics TTML")
                }
            }
            val raw = best.optString("lyrics", "")
            if (raw.isNotBlank()) {
                val data = ProviderTextParser.toLyricsData(query.trackId, query.title, query.artist, raw)
                if (data != null) return@withContext ProviderResult.Success(data, id, synced = data.isSynced, detail = "BiniLyrics")
            }
            ProviderResult.Empty
        } catch (e: Exception) {
            ProviderResult.Error(e.message)
        }
    }
}

/**
 * Unison — https://unison.boidu.dev/lyrics.
 */
internal class UnisonProvider : LyricsProvider {
    override val id = LyricsProviderId.UNISON

    override suspend fun fetch(query: LyricsQuery): ProviderResult = withContext(Dispatchers.IO) {
        if (query.title.isBlank()) return@withContext ProviderResult.Empty
        try {
            val url = "https://unison.boidu.dev/lyrics?song=${ProviderHttp.enc(query.title)}&artist=${ProviderHttp.enc(query.artist)}" +
                (query.album?.let { "&album=${ProviderHttp.enc(it)}" } ?: "") +
                (if (query.durationSeconds > 0) "&duration=${query.durationSeconds}" else "")
            val (code, body) = ProviderHttp.get(url, mapOf("Accept" to "application/json"))
            if (code != 200 || body.isNullOrBlank()) return@withContext ProviderResult.Empty
            val root = runCatching { JSONObject(body) }.getOrNull() ?: return@withContext ProviderResult.Empty
            if (!root.optBoolean("success", false)) return@withContext ProviderResult.Empty
            val entry = root.optJSONObject("data") ?: return@withContext ProviderResult.Empty
            val raw = entry.optString("lyrics", "")
            if (raw.isBlank()) return@withContext ProviderResult.Empty
            val isTtml = entry.optString("format", "").equals("ttml", ignoreCase = true)
            val lrc = if (isTtml) ProviderTextParser.ttmlToLrc(raw) else raw
            val data = ProviderTextParser.toLyricsData(query.trackId, query.title, query.artist, lrc, forcedSynced = isTtml)
            if (data != null) ProviderResult.Success(data, id, synced = data.isSynced, detail = "Unison")
            else ProviderResult.Empty
        } catch (e: Exception) {
            ProviderResult.Error(e.message)
        }
    }
}

/**
 * SimpMusic — https://api-lyrics.simpmusic.org/v1/{videoId}. VideoId-keyed.
 */
internal class SimpMusicProvider : LyricsProvider {
    override val id = LyricsProviderId.SIMPMUSIC

    override suspend fun fetch(query: LyricsQuery): ProviderResult = withContext(Dispatchers.IO) {
        val vid = query.videoId
        if (vid.isNullOrBlank() || !Regex("^[A-Za-z0-9_-]{11}$").matches(vid)) return@withContext ProviderResult.Empty
        try {
            val (code, body) = ProviderHttp.get("https://api-lyrics.simpmusic.org/v1/$vid", mapOf("Accept" to "application/json"))
            if (code != 200 || body.isNullOrBlank()) return@withContext ProviderResult.Empty
            val root = runCatching { JSONObject(body) }.getOrNull() ?: return@withContext ProviderResult.Empty
            if (!root.optBoolean("success", false)) return@withContext ProviderResult.Empty
            val entry = root.optJSONArray("data")?.optJSONObject(0) ?: return@withContext ProviderResult.Empty
            val synced = entry.optString("syncedLyrics", "")
            val rich = entry.optString("richSyncLyrics", "")
            val plain = entry.optString("plainLyrics", "")
            val raw = synced.ifBlank { rich.ifBlank { plain } }
            if (raw.isBlank()) return@withContext ProviderResult.Empty
            val forced = synced.isNotBlank() || rich.isNotBlank()
            val data = ProviderTextParser.toLyricsData(query.trackId, query.title, query.artist, raw, forcedSynced = forced)
            if (data != null) ProviderResult.Success(data, id, synced = forced, detail = "SimpMusic")
            else ProviderResult.Empty
        } catch (e: Exception) {
            ProviderResult.Error(e.message)
        }
    }
}

/**
 * Zemer — https://search.zemer.io/lyrics/resolve. Multi-source resolver keyed by videoId.
 */
internal class ZemerProvider : LyricsProvider {
    override val id = LyricsProviderId.ZEMER

    override suspend fun fetch(query: LyricsQuery): ProviderResult = withContext(Dispatchers.IO) {
        val vid = query.videoId
        if (vid.isNullOrBlank()) return@withContext ProviderResult.Empty
        try {
            val url = "https://search.zemer.io/lyrics/resolve?videoId=${ProviderHttp.enc(vid)}"
            val (code, body) = ProviderHttp.get(url, mapOf("User-Agent" to "ktor-client", "Accept" to "application/json"))
            if (code != 200 || body.isNullOrBlank()) return@withContext ProviderResult.Empty
            val sources = runCatching { JSONObject(body).optJSONArray("sources") }.getOrNull() ?: return@withContext ProviderResult.Empty
            for (i in 0 until sources.length()) {
                val s = sources.optJSONObject(i) ?: continue
                var raw = s.optString("syncedLrc", "").ifBlank { s.optString("synced", "").ifBlank { s.optString("plain", "") } }
                if (raw.isBlank()) {
                    val u = s.optString("url", "")
                    if (u.isNotBlank()) {
                        val (uc, ub) = ProviderHttp.get(u)
                        if (uc == 200 && !ub.isNullOrBlank()) {
                            raw = if (ub.contains("<tt")) ProviderTextParser.ttmlToLrc(ub) else ub
                        }
                    }
                }
                if (raw.isBlank()) {
                    val feed = s.optString("feedUrl", "")
                    if (feed.isNotBlank()) {
                        val (fc, fb) = ProviderHttp.get(feed)
                        if (fc == 200 && !fb.isNullOrBlank()) {
                            raw = parseFeed(fb)
                        }
                    }
                }
                if (raw.isNotBlank()) {
                    val isSynced = s.optString("syncedLrc", "").isNotBlank() || s.optString("synced", "").isNotBlank()
                    val data = ProviderTextParser.toLyricsData(query.trackId, query.title, query.artist, raw, forcedSynced = isSynced)
                    if (data != null) return@withContext ProviderResult.Success(data, id, synced = isSynced, detail = "Zemer")
                }
            }
            ProviderResult.Empty
        } catch (e: Exception) {
            ProviderResult.Error(e.message)
        }
    }

    private fun parseFeed(feedJson: String): String {
        val root = runCatching { JSONObject(feedJson) }.getOrNull() ?: return ""
        val first = root.optJSONArray("data")?.optJSONObject(0) ?: return ""
        val lines = first.optJSONArray("lines") ?: first.optJSONArray("lyrics") ?: return ""
        val out = StringBuilder()
        for (i in 0 until lines.length()) {
            val line = lines.optJSONObject(i) ?: continue
            val start = line.optDouble("start", 0.0) / 1000.0
            val text = line.optString("text", "")
            out.append(ProviderTextParser.lrcTimeTag(start)).append(text).append('\n')
        }
        return out.toString().trim()
    }
}

/**
 * Paxsenix — https://lyrics.paxsenix.org/apple-music/lyrics. Uses an Apple
 * Music search first to obtain a canonical song id + ISRC.
 */
internal class PaxsenixProvider : LyricsProvider {
    override val id = LyricsProviderId.PAXSENIX

    @Volatile private var cachedToken: String? = null

    override suspend fun fetch(query: LyricsQuery): ProviderResult = withContext(Dispatchers.IO) {
        if (query.title.isBlank()) return@withContext ProviderResult.Empty
        try {
            val songs = searchAppleMusic("${query.title} ${query.artist}") ?: return@withContext ProviderResult.Empty
            val best = CandidatePicker.pickBest(
                songs, { it.optString("title") }, { it.optString("artist") },
                { it.optDouble("duration", 0.0).toLong() }, query.title, query.artist, query.durationSeconds
            ) ?: return@withContext ProviderResult.Empty
            val token = getAppleToken() ?: return@withContext ProviderResult.Empty
            val appleSongId = best.optString("id")
            val url = "https://lyrics.paxsenix.org/apple-music/lyrics?id=$appleSongId"
            val (code, body) = ProviderHttp.get(url, mapOf(
                "Authorization" to "Bearer $token",
                "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:95.0) Gecko/20100101 Firefox/95.0",
                "Accept" to "application/json"
            ))
            if (code == 200 && !body.isNullOrBlank()) {
                val root = runCatching { JSONObject(body) }.getOrNull()
                if (root != null) {
                    val ttml = root.optString("ttmlContent", "")
                    if (ttml.isNotBlank()) {
                        val lrc = ProviderTextParser.ttmlToLrc(ttml)
                        val data = ProviderTextParser.toLyricsData(query.trackId, query.title, query.artist, lrc, forcedSynced = true)
                        if (data != null) return@withContext ProviderResult.Success(data, this@PaxsenixProvider.id, synced = true, detail = "Paxsenix TTML")
                    }
                    val plain = root.optString("plain", "").ifBlank { root.optString("elrc", "") }
                    if (plain.isNotBlank()) {
                        val data = ProviderTextParser.toLyricsData(query.trackId, query.title, query.artist, plain)
                        if (data != null) return@withContext ProviderResult.Success(data, this@PaxsenixProvider.id, synced = data.isSynced, detail = "Paxsenix")
                    }
                }
            }
            val isrc = best.optString("isrc", "")
            if (isrc.isNotBlank()) {
                val (tCode, tBody) = ProviderHttp.get("https://lrc.red/s/$isrc.ttml")
                if (tCode == 200 && !tBody.isNullOrBlank()) {
                    val lrc = ProviderTextParser.ttmlToLrc(tBody)
                    val data = ProviderTextParser.toLyricsData(query.trackId, query.title, query.artist, lrc, forcedSynced = true)
                    if (data != null) return@withContext ProviderResult.Success(data, this@PaxsenixProvider.id, synced = true, detail = "Paxsenix (via LRCRed)")
                }
            }
            ProviderResult.Empty
        } catch (e: Exception) {
            ProviderResult.Error(e.message)
        }
    }

    private fun getAppleToken(): String? {
        cachedToken?.let { return it }
        val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:95.0) Gecko/20100101 Firefox/95.0,Metrolist/4.3.5"
        val (homeCode, homeBody) = ProviderHttp.get("https://beta.music.apple.com", mapOf("User-Agent" to ua))
        if (homeCode != 200 || homeBody.isNullOrBlank()) return null
        val asset = Regex("""/assets/index~[^/]+\.js""").find(homeBody)?.value ?: return null
        val (assetCode, assetBody) = ProviderHttp.get("https://beta.music.apple.com$asset", mapOf("User-Agent" to ua))
        if (assetCode != 200 || assetBody.isNullOrBlank()) return null
        val token = Regex("""eyJ[A-Za-z0-9\-_=]+\.[A-Za-z0-9\-_=]+\.[A-Za-z0-9\-_=]+""").find(assetBody)?.value ?: return null
        cachedToken = token
        return token
    }

    private fun searchAppleMusic(term: String): List<JSONObject>? {
        val token = getAppleToken() ?: return null
        val url = "https://amp-api.music.apple.com/v1/catalog/us/search?term=${ProviderHttp.enc(term)}&types=songs&limit=25&l=en-US&platform=web&format%5Bresources%5D=map&include%5Bsongs%5D=artists"
        val (code, body) = ProviderHttp.get(url, mapOf(
            "Authorization" to "Bearer $token",
            "Origin" to "https://music.apple.com",
            "Referer" to "https://music.apple.com/",
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:95.0) Gecko/20100101 Firefox/95.0,Metrolist/4.3.5",
            "Accept" to "application/json",
            "Accept-Language" to "en-US,en;q=0.5"
        ))
        if (code != 200 || body.isNullOrBlank()) return null
        return runCatching {
            val resources = JSONObject(body).optJSONObject("resources")?.optJSONObject("songs") ?: return null
            val out = mutableListOf<JSONObject>()
            val keys = resources.keys()
            while (keys.hasNext()) {
                val song = resources.optJSONObject(keys.next()) ?: continue
                val attrs = song.optJSONObject("attributes") ?: continue
                out.add(JSONObject().apply {
                    put("id", song.optString("id"))
                    put("title", attrs.optString("name"))
                    put("artist", attrs.optString("artistName"))
                    put("album", attrs.optString("albumName"))
                    put("duration", attrs.optLong("durationInMillis", 0) / 1000)
                    put("isrc", attrs.optString("isrc"))
                })
            }
            out
        }.getOrNull()
    }
}

/**
 * LyricsPlus — multiple mirror bases; first successful response wins.
 */
internal class LyricsPlusProvider : LyricsProvider {
    override val id = LyricsProviderId.LYRICSPLUS

    @Volatile private var cachedBase: String? = null

    override suspend fun fetch(query: LyricsQuery): ProviderResult = withContext(Dispatchers.IO) {
        if (query.title.isBlank()) return@withContext ProviderResult.Empty
        val bases = (listOfNotNull(cachedBase) + listOf(
            "https://lyricsplus.prjktla.my.id",
            "https://lyricsplus.binimum.org",
            "https://lyricsplus.atomix.one"
        )).distinct()
        for (base in bases) {
            try {
                val url = "$base/v2/lyrics/get?title=${ProviderHttp.enc(query.title)}&artist=${ProviderHttp.enc(query.artist)}" +
                    (query.album?.let { "&album=${ProviderHttp.enc(it)}" } ?: "") +
                    (if (query.durationSeconds > 0) "&duration=${query.durationSeconds}" else "")
                val (code, body) = ProviderHttp.get(url, mapOf("Accept" to "application/json"))
                if (code != 200 || body.isNullOrBlank()) continue
                val root = runCatching { JSONObject(body) }.getOrNull() ?: continue
                val arr = root.optJSONArray("lyrics") ?: continue
                val lines = mutableListOf<LyricLine>()
                for (i in 0 until arr.length()) {
                    val line = arr.optJSONObject(i) ?: continue
                    val timeMs = (line.optDouble("time", 0.0)).toLong()
                    val text = ProviderTextParser.decodeHtml(line.optString("text", "")).trim()
                    if (text.isEmpty()) continue
                    // Word-by-word timing when available (type "Word").
                    val words = mutableListOf<LyricWord>()
                    line.optJSONArray("syllabus")?.let { syl ->
                        for (w in 0 until syl.length()) {
                            val wObj = syl.optJSONObject(w) ?: continue
                            val wText = wObj.optString("text", "")
                            if (wText.isNotEmpty()) {
                                words.add(LyricWord(
                                    timeMs = wObj.optLong("time", 0L),
                                    durationMs = wObj.optLong("duration", 0L),
                                    text = wText
                                ))
                            }
                        }
                    }
                    val durationMs = line.optLong("duration", 0L)
                    lines.add(LyricLine(
                        timeMs = timeMs,
                        text = text,
                        endTimeMs = if (durationMs > 0) timeMs + durationMs else null,
                        words = words
                    ))
                }
                if (lines.isNotEmpty()) {
                    cachedBase = base
                    val sanitized = LrcParser.sanitizeLines(lines)
                    val finalLines = sanitized.ifEmpty { lines }
                    val wordType = root.optString("type", "Line")
                    val data = LyricsData(
                        trackId = query.trackId, title = query.title, artist = query.artist,
                        lines = finalLines, isSynced = true,
                        providerName = "LyricsPlus" + if (wordType == "Word") " (Word)" else ""
                    )
                    return@withContext ProviderResult.Success(data, id, synced = true, detail = "LyricsPlus")
                }
            } catch (_: Exception) {}
        }
        ProviderResult.Empty
    }
}

/**
 * YouTube Music internal plain-text lyrics (browse MPLYt shelf).
 * Reuses Kana's existing YtmLyricsSource to avoid duplicating innertube plumbing.
 */
internal class YtMusicProvider : LyricsProvider {
    override val id = LyricsProviderId.YTMUSIC

    override suspend fun fetch(query: LyricsQuery): ProviderResult = withContext(Dispatchers.IO) {
        val vid = query.videoId
        if (vid.isNullOrBlank()) return@withContext ProviderResult.Empty
        when (val r = zen.kana.app.data.lyrics.YtmLyricsSource.fetchUnsyncedLyrics(vid, query.title, query.artist)) {
            is zen.kana.app.data.lyrics.YtmLyricsOutcome.Found -> ProviderResult.Success(r.data, id, synced = false, detail = "YouTube Music plain")
            is zen.kana.app.data.lyrics.YtmLyricsOutcome.NotFound -> ProviderResult.Empty
            is zen.kana.app.data.lyrics.YtmLyricsOutcome.Unavailable -> ProviderResult.Error("YTM unavailable")
        }
    }
}

/**
 * YouTube Subtitle — uses get_transcript innertube endpoint. Returns plain text
 * when a caption track exists. Sync flags false (captions are not LRC-timed in
 * the resolver used by the reference).
 */
internal class YtSubtitleProvider : LyricsProvider {
    override val id = LyricsProviderId.YT_SUBTITLE

    override suspend fun fetch(query: LyricsQuery): ProviderResult = withContext(Dispatchers.IO) {
        val vid = query.videoId
        if (vid.isNullOrBlank() || !Regex("^[A-Za-z0-9_-]{11}$").matches(vid)) return@withContext ProviderResult.Empty
        try {
            val params = java.util.Base64.getEncoder().encodeToString("\n\u000b$vid".toByteArray(Charsets.UTF_8))
            val payload = JSONObject().apply {
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB")
                        put("clientVersion", "2.20260708.00.00")
                        put("gl", "ID")
                        put("hl", "en")
                    })
                    put("request", JSONObject().apply {
                        put("internalExperimentFlags", JSONArray())
                        put("useSsl", true)
                    })
                    put("user", JSONObject().apply { put("lockedSafetyMode", false) })
                })
                put("params", params)
            }
            val request = okhttp3.Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/get_transcript?prettyPrint=false")
                .header("Content-Type", "application/json")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0")
                .header("Origin", "https://music.youtube.com")
                .header("Referer", "https://music.youtube.com/")
                .header("X-YouTube-Client-Name", "1")
                .header("X-YouTube-Client-Version", "2.20260708.00.00")
                .post(okhttp3.RequestBody.create(jsonMediaType(), payload.toString()))
                .build()
            val result: ProviderResult = HttpClientProvider.client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use ProviderResult.Empty
                val text = resp.body?.string()
                if (text.isNullOrBlank()) return@use ProviderResult.Empty
                val root = runCatching { JSONObject(text) }.getOrNull()
                if (root == null) return@use ProviderResult.Empty
                val cueGroups = root.optJSONArray("actions")
                    ?.optJSONObject(0)?.optJSONObject("updateEngagementPanelAction")
                    ?.optJSONObject("content")?.optJSONObject("transcriptRenderer")
                    ?.optJSONObject("body")?.optJSONObject("transcriptBodyRenderer")
                    ?.optJSONArray("cueGroups")
                if (cueGroups == null) return@use ProviderResult.Empty
                val out = StringBuilder()
                for (i in 0 until cueGroups.length()) {
                    val cues = cueGroups.optJSONObject(i)?.optJSONObject("transcriptCueGroupRenderer")?.optJSONArray("cues") ?: continue
                    val lineText = (0 until cues.length()).mapNotNull { c ->
                        cues.optJSONObject(c)?.optJSONObject("transcriptCueRenderer")
                            ?.optJSONObject("cue")?.optString("simpleText", "")?.takeIf { it.isNotBlank() }
                    }.joinToString(" ")
                    if (lineText.isNotBlank()) out.append(lineText).append('\n')
                }
                val raw = out.toString().trim()
                if (raw.isEmpty()) {
                    ProviderResult.Empty
                } else {
                    val data = ProviderTextParser.toLyricsData(query.trackId, query.title, query.artist, raw, forcedSynced = false)
                    if (data != null) ProviderResult.Success(data, id, synced = false, detail = "YouTube Subtitle")
                    else ProviderResult.Empty
                }
            }
            result
        } catch (e: Exception) {
            ProviderResult.Error(e.message)
        }
    }

    private fun jsonMediaType(): okhttp3.MediaType =
        "application/json; charset=utf-8".toMediaType()
}
