package zen.kana.app.data.poster

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import zen.kana.app.data.remote.HttpClientProvider
import java.net.URLEncoder
import kotlin.math.abs

/**
 * Pencarian lagu + cover untuk poster — port dari auralys-poster.js.
 * Cover diambil dari Deezer → iTunes. Bila tidak ketemu, renderer memakai
 * cover gradasi cadangan.
 */
object PosterRepository {

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
    private const val HIT = 0.6
    private const val MIN = 0.45

    data class PosterSong(
        val query: String,
        val title: String,
        val artist: String,
        val durationSec: Int,
        val cover: Bitmap?,
        val found: Boolean
    )

    /** Pisah input jadi maks 4 lagu. */
    fun parseSongs(text: String): List<String> {
        val t = text.trim()
        if (t.isEmpty()) return emptyList()
        val parts = if (Regex("""[\n|;]""").containsMatchIn(t)) t.split(Regex("""[\n|;]+"""))
                    else t.split(Regex("""[,，]+"""))
        return parts.map { it.replace(Regex("""^\s*\d{1,2}\s*[.)]\s*"""), "").trim() }
            .filter { it.isNotEmpty() }
            .take(4)
    }

    /** Satu query "judul artis" / "artis judul" → lagu + cover. */
    suspend fun resolveSong(query: String): PosterSong = withContext(Dispatchers.IO) {
        val q = query.trim()
        // Coba Deezer dulu, lalu iTunes.
        for (src in listOf("deezer", "itunes")) {
            try {
                val candidates = when (src) {
                    "deezer" -> fromDeezer(q)
                    else -> fromItunes(q)
                }
                val best = candidates.maxByOrNull { score(q, it.title, it.artist) } ?: continue
                val sc = score(q, best.title, best.artist)
                if (sc < MIN) continue
                val cover = best.coverUrls.firstNotNullOfOrNull { downloadBitmap(it) }
                if (sc >= HIT && cover != null) {
                    return@withContext PosterSong(q, best.title, best.artist, best.duration, cover, true)
                }
                // fallback simpan tanpa cover bila belum ada cover.
                if (cover != null) return@withContext PosterSong(q, best.title, best.artist, best.duration, cover, true)
            } catch (_: Exception) { /* coba sumber berikutnya */ }
        }
        PosterSong(q, q, "", 0, null, false)
    }

    private data class Candidate(val title: String, val artist: String, val duration: Int, val coverUrls: List<String>)

    private fun fromDeezer(q: String): List<Candidate> {
        val url = "https://api.deezer.com/search?q=${enc(q)}&limit=6"
        val body = httpGet(url) ?: return emptyList()
        val data = JSONObject(body).optJSONArray("data") ?: return emptyList()
        val out = mutableListOf<Candidate>()
        for (i in 0 until data.length()) {
            val x = data.optJSONObject(i) ?: continue
            val album = x.optJSONObject("album")
            val artist = x.optJSONObject("artist")?.optString("name", "") ?: ""
            out.add(Candidate(
                title = x.optString("title", ""),
                artist = artist,
                duration = x.optInt("duration", 0),
                coverUrls = listOfNotNull(
                    album?.optString("cover_xl", "")?.takeIf { it.isNotBlank() },
                    album?.optString("cover_big", "")?.takeIf { it.isNotBlank() },
                    album?.optString("cover_medium", "")?.takeIf { it.isNotBlank() }
                )
            ))
        }
        return out
    }

    private fun fromItunes(q: String): List<Candidate> {
        val url = "https://itunes.apple.com/search?term=${enc(q)}&entity=song&limit=6&country=ID"
        val body = httpGet(url) ?: return emptyList()
        val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
        val out = mutableListOf<Candidate>()
        for (i in 0 until results.length()) {
            val x = results.optJSONObject(i) ?: continue
            val art = x.optString("artworkUrl100", "")
            val covers = if (art.isNotBlank()) listOf(
                art.replace(Regex("""\d+x\d+bb"""), "1200x1200bb"),
                art.replace(Regex("""\d+x\d+bb"""), "600x600bb")
            ) else emptyList()
            out.add(Candidate(
                title = x.optString("trackName", ""),
                artist = x.optString("artistName", ""),
                duration = if (x.has("trackTimeMillis")) x.optLong("trackTimeMillis").toInt() / 1000 else 0,
                coverUrls = covers
            ))
        }
        return out
    }

    /* ── skor kecocokan (port fungsi score() JS) ── */
    private fun norm(s: String): String = java.text.Normalizer
        .normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("[\\u0300-\\u036f]"), "")
        .replace("&", " and ")
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()

    private val BAD = Regex("""karaoke|instrumental|tribute|made famous|lullaby|piano version|8d|slowed|sped up|nightcore""", RegexOption.IGNORE_CASE)

    private fun tokens(s: String): List<String> = norm(s).split(" ").filter { it.isNotEmpty() }

    private fun tokensMatch(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.length >= 3 && b.length >= 3 && (a.startsWith(b) || b.startsWith(a))) return true
        return a.length >= 4 && b.length >= 4 && lev1(a, b)
    }

    private fun lev1(a: String, b: String): Boolean {
        if (abs(a.length - b.length) > 1) return false
        var i = 0; var j = 0; var d = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) { i++; j++; continue }
            if (++d > 1) return false
            if (a.length > b.length) i++ else if (a.length < b.length) j++ else { i++; j++ }
        }
        return d + (a.length - i) + (b.length - j) <= 1
    }

    private fun score(query: String, title: String, artist: String): Double {
        val q = tokens(query)
        val pool = tokens("$title $artist")
        if (q.isEmpty()) return 0.0
        val used = BooleanArray(pool.size)
        var hit = 0
        for (t in q) {
            val k = pool.indices.firstOrNull { !used[it] && tokensMatch(t, pool[it]) }
            if (k != null) { used[k] = true; hit++ }
        }
        var s = hit.toDouble() / q.size
        if (BAD.containsMatchIn("$title $artist") && !BAD.containsMatchIn(query)) s -= 0.2
        return s.coerceAtLeast(0.0)
    }

    private fun httpGet(url: String): String? = try {
        val req = Request.Builder().url(url).header("User-Agent", UA).get().build()
        HttpClientProvider.client.newCall(req).execute().use { resp ->
            if (resp.code == 200) resp.body?.string()?.takeIf { it.isNotBlank() } else null
        }
    } catch (_: Exception) { null }

    private fun downloadBitmap(url: String): Bitmap? = try {
        val req = Request.Builder().url(url).header("User-Agent", UA).get().build()
        HttpClientProvider.client.newCall(req).execute().use { resp ->
            if (resp.code != 200) return null
            val bytes = resp.body?.bytes() ?: return null
            if (bytes.size < 1000) return null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
    } catch (_: Exception) { null }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
