package zen.kana.app.data.lyrics

import android.content.Context
import android.util.Log
import android.util.LruCache
import zen.kana.app.data.settings.LyricsLanguage
import zen.kana.app.data.settings.SettingsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import zen.kana.app.data.lyrics.providers.LyricsProviderId
import zen.kana.app.data.lyrics.providers.LyricsProviderOrchestrator
import zen.kana.app.data.lyrics.providers.LyricsProviderRegistry
import zen.kana.app.data.lyrics.providers.LyricsQuery
import java.io.File
import java.net.URLEncoder

class LyricsRepository(private val context: Context) {

    /** Provider whose result was last accepted, surfaced to the lyrics UI. */
    @Volatile
    var lastUsedProvider: LyricsProviderId? = null
        private set

    private val providerRegistry: LyricsProviderRegistry by lazy {
        LyricsProviderRegistry(object : zen.kana.app.data.lyrics.providers.ProviderSettingsSource {
            private val sm get() = SettingsManager.getInstance()
            override fun selectionMode() = sm.lyricsSelectionMode.value
            override fun manualProvider() = sm.lyricsManualProvider.value
            override fun autoOrder() = sm.lyricsAutoOrder.value
            override fun isEnabled(id: LyricsProviderId): Boolean =
                sm.lyricsProviderEnabled.value[id] ?: true
        })
    }

    private val orchestrator: LyricsProviderOrchestrator by lazy {
        LyricsProviderOrchestrator(providerRegistry)
    }

    private val httpClient = zen.kana.app.data.remote.HttpClientProvider.client

    private val memCache = LruCache<String, LyricsData>(100)
    private val negativeCache = LruCache<String, Long>(200)
    private val NEGATIVE_CACHE_TTL = 7 * 24 * 60 * 60 * 1000L
    /* LRCLIB asks third-party clients to send an honest, app-identifying UA.*/
    private val LRCLIB_USER_AGENT = "Kana/4.0.2 (github.com/ayashiiiyo/kana)"
    /* Guard against OOM from corrupt/oversized cache files on readText().*/
    private val MAX_DISK_CACHE_FILE_BYTES = 10L * 1024L * 1024L
    private val appContext = context.applicationContext
    /* Single supervised IO scope owned by this repository (job handle kept above).*/
    private val cleanupScope = kotlinx.coroutines.CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val diskCacheDir = File(appContext.cacheDir, "lyrics_cache_v9").apply {
        mkdirs()
    }

    init {
        /* Retain the scope/job handle so background cleanup is observable and*/
        /* cancellable, instead of an anonymous fire-and-forget scope.*/
        cleanupScope.launch {
            try {
                for (v in 4..8) {
                    val oldCache = File(appContext.cacheDir, "lyrics_cache_v$v")
                    if (oldCache.exists()) oldCache.deleteRecursively()
                }
            } catch (_: Exception) {}
        }
    }

    private sealed class LyricsFetchResult {
        data class Success(val data: LyricsData) : LyricsFetchResult()
        object Empty : LyricsFetchResult()
        object Error : LyricsFetchResult()
    }

    private fun resolveTargetLang(): LyricsLanguage {
        return try {
            SettingsManager.getInstance().lyricsLanguage.value
        } catch (_: Throwable) {
            LyricsLanguage.INDONESIAN
        }
    }

    suspend fun getLyrics(
        trackId: String,
        title: String,
        artist: String,
        durationSeconds: Long = 0L,
        autoTranslate: Boolean = true
    ): LyricsData? = withContext(Dispatchers.IO) {
        val targetLang = resolveTargetLang()
        val cacheKey = "${trackId}_${targetLang.deeplCode}"

        synchronized(negativeCache) {
            val emptyAt = negativeCache.get(trackId)
            if (emptyAt != null && System.currentTimeMillis() - emptyAt < NEGATIVE_CACHE_TTL) {
                return@withContext null
            }
        }

        synchronized(memCache) {
            if (autoTranslate) {
                memCache.get(cacheKey)?.let { return@withContext it }
            } else {
                memCache.get(trackId)?.let { return@withContext it }
            }
        }

        val langDiskFile = File(diskCacheDir, "${trackId}_${targetLang.deeplCode}.json")
        val baseDiskFile = File(diskCacheDir, "$trackId.json")

        if (autoTranslate && langDiskFile.exists()) {
            try {
                if (langDiskFile.length() > MAX_DISK_CACHE_FILE_BYTES) {
                    /* Corrupted/oversized cache entry: drop it instead of OOMing on read.*/
                    langDiskFile.delete()
                } else {
                    val cached = parseLyricsJson(langDiskFile.readText())
                    if (cached != null && cached.lines.any { !it.translation.isNullOrBlank() }) {
                        synchronized(memCache) {
                            memCache.put(cacheKey, cached)
                        }
                        return@withContext cached
                    } else {
                        langDiskFile.delete()
                    }
                }
            } catch (e: Exception) {
                Log.d("LyricsRepository", "Disk cache read error: ${e.message}")
            }
        }

        if (baseDiskFile.exists()) {
            try {
                if (baseDiskFile.length() > MAX_DISK_CACHE_FILE_BYTES) {
                    baseDiskFile.delete()
                } else {
                    val cached = parseLyricsJson(baseDiskFile.readText())
                    if (cached != null) {
                        if (!autoTranslate) {
                            synchronized(memCache) { memCache.put(trackId, cached) }
                            return@withContext cached
                        }
                        val translatedLines = translateLines(cached.lines, targetLang)
                        val localized = cached.copy(lines = translatedLines)
                        val hasTranslation = translatedLines.any { !it.translation.isNullOrBlank() }
                        synchronized(memCache) {
                            memCache.put(trackId, cached)
                            if (hasTranslation) {
                                memCache.put(cacheKey, localized)
                            }
                        }
                        if (hasTranslation) {
                            try {
                                langDiskFile.writeText(serializeLyricsJson(localized))
                            } catch (_: Exception) {}
                        }
                        return@withContext localized
                    } else {
                        baseDiskFile.delete()
                    }
                }
            } catch (e: Exception) {
                Log.d("LyricsRepository", "Base disk cache read error: ${e.message}")
            }
        }

        val emptyMarker = File(diskCacheDir, "$trackId.empty")
        if (emptyMarker.exists() && System.currentTimeMillis() - emptyMarker.lastModified() < NEGATIVE_CACHE_TTL) {
            synchronized(negativeCache) { negativeCache.put(trackId, emptyMarker.lastModified()) }
            return@withContext null
        }

        val cleanTitle = cleanSearchTerm(title)
        val cleanArtist = cleanSearchTerm(artist)

        var lyrics: LyricsData? = null
        var liriqoResult: LyricsFetchResult? = null
        var lastLrclibResult: LyricsFetchResult? = null
        var lastYoutubeResult: YtmLyricsOutcome? = null

        // Multi-provider chain (respects user's AUTO/MANUAL selection + priority).
        // videoId == trackId in Kana (NewPipe video ids). Runs first; the legacy
        // Liriqo/LRCLib/YT chain below is retained as a final fallback.
        try {
            val query = LyricsQuery(
                trackId = trackId,
                title = cleanTitle.ifBlank { title },
                artist = cleanArtist.ifBlank { artist },
                album = null,
                durationSeconds = durationSeconds,
                videoId = trackId
            )
            val outcome = orchestrator.fetch(query)
            if (outcome.data != null) {
                lastUsedProvider = outcome.usedProvider
                lyrics = outcome.data
            }
        } catch (e: Exception) {
            Log.d("LyricsRepository", "Multi-provider chain error: ${e.message}")
        }

        if (lyrics == null) {
            lastUsedProvider = null
            liriqoResult = fetchFromLiriqo(trackId, title, artist, cleanTitle, cleanArtist, durationSeconds)
            if (liriqoResult is LyricsFetchResult.Success) {
                val sanitizedLines = LrcParser.sanitizeLines(liriqoResult.data.lines)
                if (isValidLyricsLines(sanitizedLines)) {
                    lyrics = liriqoResult.data.copy(lines = sanitizedLines)
                }
            }
        }

        if (lyrics == null) {
            val lrclibResult = fetchFromLrclib(trackId, cleanTitle, cleanArtist, title, artist, durationSeconds)
            lastLrclibResult = lrclibResult
            if (lrclibResult is LyricsFetchResult.Success) {
                val sanitizedLines = LrcParser.sanitizeLines(lrclibResult.data.lines)
                if (isValidLyricsLines(sanitizedLines)) {
                    lyrics = lrclibResult.data.copy(lines = sanitizedLines)
                }
            }
        }

        if (lyrics == null) {
            val ytResult = fetchFromYoutubeInternal(trackId, title, artist)
            lastYoutubeResult = ytResult
            if (ytResult is YtmLyricsOutcome.Found) {
                lyrics = ytResult.data
            }
        }

        if (lyrics != null) {
            // Lengkapi romanisasi (transliterasi) untuk lirik non-Latin.
            lyrics = withRomanization(lyrics)
            try {
                pruneDiskCacheIfNeeded()
                baseDiskFile.writeText(serializeLyricsJson(lyrics))
                if (emptyMarker.exists()) emptyMarker.delete()
            } catch (_: Exception) {}

            val rawLyrics = lyrics
            var translatedReady = false
            if (autoTranslate && lyrics.lines.isNotEmpty()) {
                val translatedLines = translateLines(lyrics.lines, targetLang)
                lyrics = lyrics.copy(lines = translatedLines)
                translatedReady = translatedLines.any { !it.translation.isNullOrBlank() }
                if (translatedReady) {
                    try {
                        langDiskFile.writeText(serializeLyricsJson(lyrics))
                    } catch (_: Exception) {}
                }
            }

            synchronized(memCache) {
                memCache.put(trackId, rawLyrics)
                if (autoTranslate && translatedReady) {
                    memCache.put(cacheKey, lyrics)
                }
            }
        } else {
            /* Only a verified-empty response across ALL layers (Liriqo, LRCLIB and*/
            /* YouTube internal) may be negative-cached. A Success whose lines were*/
            /* rejected by isValidLyricsLines() may still contain real lyrics (over-*/
            /* aggressive filtering) — do not cache it as empty for 7 days. A network*/
            /* error on any layer also blocks the negative cache so the next playback*/
            /* retries the full chain.*/
            val liriqoVerifiedEmpty = liriqoResult is LyricsFetchResult.Empty
            val hadNetworkError = liriqoResult is LyricsFetchResult.Error ||
                lastLrclibResult is LyricsFetchResult.Error ||
                lastYoutubeResult is YtmLyricsOutcome.Unavailable
            val allLayersVerifiedEmpty = liriqoVerifiedEmpty &&
                (lastLrclibResult == null || lastLrclibResult is LyricsFetchResult.Empty) &&
                (lastYoutubeResult == null || lastYoutubeResult is YtmLyricsOutcome.NotFound)

            if (!hadNetworkError && allLayersVerifiedEmpty) {
                synchronized(negativeCache) { negativeCache.put(trackId, System.currentTimeMillis()) }
                try {
                    if (!emptyMarker.createNewFile()) {
                        emptyMarker.setLastModified(System.currentTimeMillis())
                    }
                } catch (_: Exception) {}
            }
        }

        lyrics
    }

    private fun pruneDiskCacheIfNeeded() {
        try {
            val files = diskCacheDir.listFiles() ?: return
            if (files.size > 500) {
                files.sortedBy { it.lastModified() }.take(files.size - 400).forEach { it.delete() }
            }
        } catch (_: Exception) {}
    }

    private fun cleanSearchTerm(term: String): String {
        return term
            .replace(Regex("""\((?:official|audio|video|lyric|lyrics|remastered|remaster|hd|4k|hq|visualizer|mv).*?\)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\[(?:official|audio|video|lyric|lyrics|remastered|remaster|hd|4k|hq|visualizer|mv).*?\]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""feat\..*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""ft\..*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private suspend fun fetchFromLiriqo(
        trackId: String,
        title: String,
        artist: String,
        cleanTitle: String,
        cleanArtist: String,
        durationSeconds: Long
    ): LyricsFetchResult = withContext(Dispatchers.IO) {
        val durationMs = if (durationSeconds > 0) durationSeconds * 1000L else 0L

        var sawError = false
        if (trackId.isNotBlank() && trackId.length in 10..12) {
            val url = "https://api.liriqo-alfarrizi.my.id/v1/lyrics?v=${URLEncoder.encode(trackId, "UTF-8")}"
            val res = queryLiriqoApi(url, trackId, title, artist, durationMs)
            if (res is LyricsFetchResult.Success) return@withContext res
            if (res is LyricsFetchResult.Error) sawError = true
        }

        val directUrl = buildLiriqoSearchUrl(title, artist, durationSeconds)
        val directRes = queryLiriqoApi(directUrl, trackId, title, artist, durationMs)
        if (directRes is LyricsFetchResult.Success) return@withContext directRes
        if (directRes is LyricsFetchResult.Error) sawError = true

        if (cleanTitle != title || cleanArtist != artist) {
            val cleanUrl = buildLiriqoSearchUrl(cleanTitle, cleanArtist, durationSeconds)
            val cleanRes = queryLiriqoApi(cleanUrl, trackId, title, artist, durationMs)
            if (cleanRes is LyricsFetchResult.Success) return@withContext cleanRes
            if (cleanRes is LyricsFetchResult.Error) sawError = true
        }

        if (sawError) {
            LyricsFetchResult.Error
        } else {
            LyricsFetchResult.Empty
        }
    }

    private fun buildLiriqoSearchUrl(t: String, a: String, dSec: Long): String {
        val sb = StringBuilder("https://api.liriqo-alfarrizi.my.id/v1/lyrics?title=")
            .append(URLEncoder.encode(t, "UTF-8"))
            .append("&artist=")
            .append(URLEncoder.encode(a, "UTF-8"))
        if (dSec > 0) {
            sb.append("&duration=").append(dSec)
        }
        return sb.toString()
    }

    private fun queryLiriqoApi(
        url: String,
        trackId: String,
        title: String,
        artist: String,
        durationMs: Long
    ): LyricsFetchResult {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .header("Accept", "application/json")
                .get()
                .build()

            val (code, body) = httpClient.newCall(request).execute().use { resp ->
                resp.code to resp.body?.string()
            }

            if (code == 200 && !body.isNullOrBlank()) {
                val lyricsData = zen.kana.app.data.native.KanaNativeCore.parseLiriqo(
                    rawJson = body,
                    durationMs = durationMs,
                    trackId = trackId,
                    title = title,
                    artist = artist
                )
                if (lyricsData != null && isValidLyricsLines(lyricsData.lines)) {
                    LyricsFetchResult.Success(lyricsData)
                } else {
                    LyricsFetchResult.Empty
                }
            } else if (code == 404 || code == 400) {
                LyricsFetchResult.Empty
            } else {
                LyricsFetchResult.Error
            }
        } catch (_: Exception) {
            LyricsFetchResult.Error
        }
    }

    /* ── Layer 2: LRCLIB (https://lrclib.net, public, no auth) ─────────────────*/
    /* 1) GET /api/get with exact track/artist + duration → 404 means miss.
       2) Fallback GET /api/search (limit 5) → pick the candidate whose duration
       is closest to the song's duration (<= 3 s deviation preferred).
       syncedLyrics wins over plainLyrics; plain yields an unsynced LyricsData.*/

    private suspend fun fetchFromLrclib(
        trackId: String,
        cleanTitle: String,
        cleanArtist: String,
        title: String,
        artist: String,
        durationSeconds: Long
    ): LyricsFetchResult = withContext(Dispatchers.IO) {
        if (cleanTitle.isBlank()) return@withContext LyricsFetchResult.Empty

        val exact = queryLrclibGet(cleanTitle, cleanArtist, durationSeconds)
        if (exact != null) {
            return@withContext buildLrclibResult(exact, trackId = trackId, title = title, artist = artist)
        }

        val candidates = queryLrclibSearch(cleanTitle, cleanArtist)
        if (candidates.isEmpty()) {
            return@withContext LyricsFetchResult.Empty
        }

        val best = pickBestLrclibCandidate(candidates, durationSeconds)
            ?: return@withContext LyricsFetchResult.Empty
        buildLrclibResult(best, trackId = trackId, title = title, artist = artist)
    }

    private fun queryLrclibGet(trackName: String, artistName: String, durationSeconds: Long): JSONObject? {
        val sb = StringBuilder("https://lrclib.net/api/get?track_name=")
            .append(encode(trackName))
            .append("&artist_name=")
            .append(encode(artistName))
            .append("&album_name=")
        if (durationSeconds > 0) {
            sb.append("&duration=").append(durationSeconds)
        }
        val body = queryLrclibUrl(sb.toString()) ?: return null
        return try {
            val obj = JSONObject(body)
            if (obj.has("syncedLyrics") || obj.has("plainLyrics")) obj else null
        } catch (_: Exception) {
            null
        }
    }

    private fun queryLrclibSearch(trackName: String, artistName: String): List<JSONObject> {
        val url = "https://lrclib.net/api/search?track_name=" + encode(trackName) +
            "&artist_name=" + encode(artistName) + "&limit=5"
        val body = queryLrclibUrl(url) ?: return emptyList()
        return try {
            val arr = JSONArray(body)
            val out = mutableListOf<JSONObject>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.has("syncedLyrics") || obj.has("plainLyrics")) {
                    out.add(obj)
                }
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun queryLrclibUrl(url: String): String? {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", LRCLIB_USER_AGENT)
                .header("Accept", "application/json")
                .get()
                .build()
            httpClient.newCall(request).execute().use { resp ->
                if (resp.code == 200) resp.body?.string()?.takeIf { it.isNotBlank() } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun pickBestLrclibCandidate(candidates: List<JSONObject>, durationSeconds: Long): JSONObject? {
        val withSynced = candidates.filter { it.optString("syncedLyrics", "").isNotBlank() }
        val pool = if (withSynced.isNotEmpty()) withSynced else candidates
        if (durationSeconds <= 0) return pool.firstOrNull()

        val scored = pool.map { it to kotlin.math.abs(it.optDouble("duration", 0.0) - durationSeconds) }
        val best = scored.minByOrNull { it.second } ?: return pool.firstOrNull()
        return if (best.second <= 3.0) best.first else pool.firstOrNull()
    }

    private fun buildLrclibResult(candidate: JSONObject, trackId: String, title: String, artist: String): LyricsFetchResult {
        return try {
            val synced = candidate.optString("syncedLyrics", "")
            if (synced.isNotBlank()) {
                val parsed = LrcParser.parse(synced)
                if (parsed.isNotEmpty() && isValidLyricsLines(parsed)) {
                    return LyricsFetchResult.Success(
                        LyricsData(
                            trackId = trackId,
                            title = title,
                            artist = artist,
                            lines = parsed,
                            isSynced = true
                        )
                    )
                }
            }
            val plain = candidate.optString("plainLyrics", "")
            if (plain.isNotBlank()) {
                val parsed = LrcParser.parsePlain(plain)
                val cleaned = LrcParser.sanitizeLines(parsed)
                if (cleaned.isNotEmpty() && isValidLyricsLines(cleaned)) {
                    return LyricsFetchResult.Success(
                        LyricsData(
                            trackId = trackId,
                            title = title,
                            artist = artist,
                            lines = cleaned.map { it.copy(timeMs = 0L) },
                            isSynced = false
                        )
                    )
                }
            }
            LyricsFetchResult.Empty
        } catch (_: Exception) {
            LyricsFetchResult.Error
        }
    }

    /* ── Layer 3: YouTube Music internal (unsynced plain text, best-effort) ────*/
    /* Delegates to the self-contained innertube source; any Unavailable outcome
       is surfaced so the negative cache is not written while the network is down.*/

    private suspend fun fetchFromYoutubeInternal(
        trackId: String,
        title: String,
        artist: String
    ): YtmLyricsOutcome {
        return try {
            YtmLyricsSource.fetchUnsyncedLyrics(
                videoId = trackId,
                title = title,
                artist = artist
            )
        } catch (_: Exception) {
            YtmLyricsOutcome.Unavailable
        }
    }

    fun isValidLyricsLines(lines: List<LyricLine>): Boolean {
        val sanitized = LrcParser.sanitizeLines(lines)
        if (sanitized.isEmpty()) return false
        val nonBlank = sanitized.filter { it.text.isNotBlank() && !isIntroToken(it.text) }
        if (nonBlank.isEmpty()) return false
        if (nonBlank.size <= 2) {
            val combined = nonBlank.joinToString(" ") { it.text.lowercase().trim() }
            if (combined.contains("null") || combined.contains("batal") || combined.contains("cancel")) {
                return false
            }
        }
        return true
    }

    suspend fun translateLyrics(
        lyrics: LyricsData,
        targetLang: LyricsLanguage = resolveTargetLang()
    ): LyricsData = withContext(Dispatchers.IO) {
        if (lyrics.lines.isEmpty()) return@withContext lyrics
        val cacheKey = "${lyrics.trackId}_${targetLang.deeplCode}"
        val langDiskFile = File(diskCacheDir, "${lyrics.trackId}_${targetLang.deeplCode}.json")
        if (langDiskFile.exists()) {
            try {
                if (langDiskFile.length() > MAX_DISK_CACHE_FILE_BYTES) {
                    langDiskFile.delete()
                    return@withContext lyrics
                }
                val cached = parseLyricsJson(langDiskFile.readText())
                if (cached != null && cached.lines.any { !it.translation.isNullOrBlank() }) {
                    synchronized(memCache) {
                        memCache.put(cacheKey, cached)
                    }
                    return@withContext cached
                }
            } catch (_: Exception) {}
        }

        val base = withRomanization(lyrics)
        val translatedLines = translateLines(base.lines, targetLang)
        val result = base.copy(lines = translatedLines)
        if (translatedLines.any { !it.translation.isNullOrBlank() }) {
            synchronized(memCache) {
                memCache.put(cacheKey, result)
            }
            try {
                langDiskFile.writeText(serializeLyricsJson(result))
            } catch (_: Exception) {}
        }
        result
    }

    private val DEEPL_ENDPOINTS = listOf(
        "https://oneshot.fal.free.deepl.com/v1/translate",
        "https://oneshot.kef.free.deepl.com/v1/translate"
    )
    private val DEEPL_USER_AGENT = "DeepL/26.41.0 (com.deepl.mobiletranslator; build:264100; Android 14)"

    private fun translateLinesToIndonesian(lines: List<LyricLine>): List<LyricLine> {
        return translateLines(lines, resolveTargetLang())
    }

    private fun translateLines(lines: List<LyricLine>, targetLang: LyricsLanguage): List<LyricLine> {
        val cleanInput = LrcParser.sanitizeLines(lines)
        if (cleanInput.isEmpty()) return emptyList()

        val rawTexts = cleanInput.map { it.text }
        val payload = zen.kana.app.data.native.KanaNativeCore.buildDeepLRequestPayload(rawTexts, targetLang.deeplCode)

        for (endpoint in DEEPL_ENDPOINTS) {
            try {
                val req = Request.Builder()
                    .url(endpoint)
                    .header("User-Agent", DEEPL_USER_AGENT)
                    .header("Content-Type", "application/json")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val respBody = resp.body?.string().orEmpty()
                        val translatedTexts = zen.kana.app.data.native.KanaNativeCore.parseDeepLResponseTranslations(respBody)
                        if (translatedTexts.isNotEmpty()) {
                            return cleanInput.mapIndexed { idx, line ->
                                val trans = translatedTexts.getOrNull(idx)?.trim()
                                val validTrans = if (!trans.isNullOrBlank() && !trans.equals(line.text.trim(), ignoreCase = true) && !LrcParser.isJunkOrCreditLine(trans)) trans else null
                                line.copy(translation = validTrans)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.d("LyricsRepository", "DeepL endpoint $endpoint error: ${e.message}")
            }
        }

        try {
            val textToTranslate = cleanInput.mapIndexed { idx, line ->
                "[[[$idx]]] ${line.text}"
            }.joinToString("\n")

            val formBody = ("client=gtx&sl=auto&tl=${targetLang.googleCode}&dt=t&q=" + encode(textToTranslate))
                .toRequestBody("application/x-www-form-urlencoded".toMediaType())

            val req = Request.Builder()
                .url("https://translate.googleapis.com/translate_a/single")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .post(formBody)
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val jsonArr = JSONArray(resp.body?.string().orEmpty())
                    val segments = jsonArr.optJSONArray(0)
                    if (segments != null) {
                        val sb = StringBuilder()
                        for (i in 0 until segments.length()) {
                            val seg = segments.optJSONArray(i)
                            if (seg != null && !seg.isNull(0)) {
                                sb.append(seg.optString(0, ""))
                            }
                        }
                        val fullTranslated = sb.toString()

                        val tagRegex = Regex("""\[\s*\[\s*\[\s*(\d+)\s*\]\s*\]\s*\]\s*([\s\S]*?)(?=(?:\[\s*\[\s*\[\s*\d+\s*\]\s*\]\s*\]|\Z))""")
                        val tagMatches = tagRegex.findAll(fullTranslated).toList()
                        val translatedMap = mutableMapOf<Int, String>()
                        for (m in tagMatches) {
                            val idx = m.groupValues[1].toIntOrNull()
                            val text = m.groupValues[2].trim()
                            if (idx != null) {
                                translatedMap[idx] = text
                            }
                        }

                        if (translatedMap.isNotEmpty()) {
                            return cleanInput.mapIndexed { idx, line ->
                                val trans = translatedMap[idx]
                                val validTrans = if (!trans.isNullOrBlank() && !trans.equals(line.text.trim(), ignoreCase = true) && !LrcParser.isJunkOrCreditLine(trans)) trans else null
                                line.copy(translation = validTrans)
                            }
                        }

                        val delimiterRegex = Regex("""(?:\r?\n)?\s*(?:~[\s~]+~|\[\s*\[\s*\[\s*\d+\s*\]\s*\]\s*\])\s*(?:\r?\n)?""")
                        val translatedBlocks = if (delimiterRegex.containsMatchIn(fullTranslated)) {
                            fullTranslated.split(delimiterRegex).map { it.trim() }.filter { it.isNotEmpty() }
                        } else {
                            fullTranslated.lines().map { it.trim() }.filter { it.isNotEmpty() }
                        }

                        return cleanInput.mapIndexed { idx, line ->
                            val trans = translatedBlocks.getOrNull(idx)?.trim()
                            val validTrans = if (!trans.isNullOrBlank() && !trans.equals(line.text.trim(), ignoreCase = true) && !trans.matches(Regex("""^\[\s*\[\s*\[.*\]\s*\]\s*\]$""")) && !LrcParser.isJunkOrCreditLine(trans)) trans else null
                            line.copy(translation = validTrans)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.d("LyricsRepository", "Fallback translation error: ${e.message}")
        }
        return cleanInput
    }

    /* ── Romanisasi (transliterasi teks non-Latin) ──────────────────────────── */

    private val MARKED_SEGMENT_REGEX = Regex("""\[\s*\[\s*\[\s*(\d+)\s*\]\s*\]\s*\]""")

    /** Apakah teks memuat huruf dari skrip non-Latin (butuh romanisasi)? */
    private fun hasNonLatinScript(text: String): Boolean = text.any { ch ->
        when (ch.code) {
            in 0x0370..0x03FF, in 0x0400..0x052F, in 0x0530..0x058F,
            in 0x0590..0x05FF, in 0x0600..0x06FF, in 0x0750..0x077F,
            in 0x0900..0x097F, in 0x0980..0x09FF, in 0x0A00..0x0A7F,
            in 0x0A80..0x0AFF, in 0x0B00..0x0B7F, in 0x0B80..0x0BFF,
            in 0x0C00..0x0C7F, in 0x0C80..0x0CFF, in 0x0D00..0x0D7F,
            in 0x0D80..0x0DFF, in 0x0E00..0x0E7F, in 0x0E80..0x0EFF,
            in 0x10A0..0x10FF, in 0x1100..0x11FF, in 0x1780..0x17FF,
            in 0x3040..0x30FF, in 0x3130..0x318F, in 0x3400..0x4DBF,
            in 0x4E00..0x9FFF, in 0xAC00..0xD7AF, in 0xF900..0xFAFF -> true
            else -> false
        }
    }

    /**
     * Lengkapi tiap baris dengan romanisasi bila berskrip non-Latin.
     * Satu permintaan Google (dt=rm) untuk semua baris, dengan penanda
     * [[[indeks]]] agar hasilnya bisa dipetakan kembali per baris.
     */
    private fun withRomanization(data: LyricsData): LyricsData {
        val targets = data.lines.indices.filter {
            data.lines[it].romanization.isNullOrBlank() && hasNonLatinScript(data.lines[it].text)
        }
        if (targets.isEmpty()) return data
        val marked = targets.joinToString("\n") { "[[[$it]]] ${data.lines[it].text}" }
        val romanized = requestRomanization(marked) ?: return data
        val byIndex = parseMarkedSegments(romanized)
        if (byIndex.isEmpty()) return data
        val lines = data.lines.mapIndexed { idx, line ->
            val roman = byIndex[idx]?.trim()?.takeIf {
                it.isNotBlank() && !it.equals(line.text.trim(), ignoreCase = true)
            }
            if (roman != null) line.copy(romanization = roman) else line
        }
        return data.copy(lines = lines)
    }

    private fun requestRomanization(marked: String): String? = try {
        val formBody = ("client=gtx&sl=auto&tl=en&dt=rm&q=" + encode(marked))
            .toRequestBody("application/x-www-form-urlencoded".toMediaType())
        val req = Request.Builder()
            .url("https://translate.googleapis.com/translate_a/single")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            .post(formBody)
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                null
            } else {
                val arr = JSONArray(resp.body?.string().orEmpty())
                val segments = arr.optJSONArray(0)
                val sb = StringBuilder()
                if (segments != null) {
                    for (i in 0 until segments.length()) {
                        val seg = segments.optJSONArray(i) ?: continue
                        if (!seg.isNull(3)) sb.append(seg.optString(3, ""))
                    }
                }
                sb.toString().ifBlank { null }
            }
        }
    } catch (_: Exception) {
        null
    }

    private fun parseMarkedSegments(full: String): Map<Int, String> {
        val matches = MARKED_SEGMENT_REGEX.findAll(full).toList()
        if (matches.isEmpty()) return emptyMap()
        val out = mutableMapOf<Int, String>()
        matches.forEachIndexed { i, m ->
            val idx = m.groupValues[1].toIntOrNull() ?: return@forEachIndexed
            val start = m.range.last + 1
            val end = matches.getOrNull(i + 1)?.range?.first ?: full.length
            out[idx] = full.substring(start, end).trim()
        }
        return out
    }

    private fun encode(str: String): String = URLEncoder.encode(str, "UTF-8")

    private fun serializeLyricsJson(data: LyricsData): String {
        val root = JSONObject().apply {
            put("trackId", data.trackId)
            put("title", data.title)
            put("artist", data.artist)
            put("isSynced", data.isSynced)
            val linesArr = JSONArray()
            data.lines.forEach { line ->
                val lineObj = JSONObject().apply {
                    put("timeMs", line.timeMs)
                    put("text", line.text)
                    if (line.translation != null) put("translation", line.translation)
                    if (line.romanization != null) put("romanization", line.romanization)
                    if (line.endTimeMs != null) put("endTimeMs", line.endTimeMs)
                    if (line.words.isNotEmpty()) {
                        val wordsArr = JSONArray()
                        line.words.forEach { word ->
                            wordsArr.put(JSONObject().apply {
                                put("timeMs", word.timeMs)
                                put("durationMs", word.durationMs)
                                put("text", word.text)
                            })
                        }
                        put("words", wordsArr)
                    }
                }
                linesArr.put(lineObj)
            }
            put("lines", linesArr)
        }
        return root.toString()
    }

    private fun parseLyricsJson(jsonStr: String): LyricsData? {
        return try {
            val root = JSONObject(jsonStr)
            val trackId = root.getString("trackId")
            val title = root.getString("title")
            val artist = root.getString("artist")
            val isSynced = root.optBoolean("isSynced", true)
            val linesArr = root.getJSONArray("lines")
            val rawLines = mutableListOf<LyricLine>()
            for (i in 0 until linesArr.length()) {
                val obj = linesArr.getJSONObject(i)
                val wordsArr = obj.optJSONArray("words")
                val words = if (wordsArr != null && wordsArr.length() > 0) {
                    (0 until wordsArr.length()).mapNotNull { k ->
                        wordsArr.optJSONObject(k)?.let { w ->
                            LyricWord(
                                timeMs = w.optLong("timeMs", 0L),
                                durationMs = w.optLong("durationMs", 0L),
                                text = w.optString("text", "")
                            )
                        }
                    }
                } else {
                    emptyList()
                }
                rawLines.add(
                    LyricLine(
                        timeMs = obj.getLong("timeMs"),
                        text = obj.getString("text"),
                        translation = if (obj.has("translation") && !obj.isNull("translation")) obj.optString("translation").takeIf { it.isNotBlank() } else null,
                        romanization = if (obj.has("romanization") && !obj.isNull("romanization")) obj.optString("romanization").takeIf { it.isNotBlank() } else null,
                        endTimeMs = if (obj.has("endTimeMs") && !obj.isNull("endTimeMs")) obj.getLong("endTimeMs") else null,
                        words = words
                    )
                )
            }
            val sanitizedLines = LrcParser.sanitizeLines(rawLines)
            if (!isValidLyricsLines(sanitizedLines)) return null
            LyricsData(trackId, title, artist, sanitizedLines, isSynced)
        } catch (e: Exception) {
            null
        }
    }
}
