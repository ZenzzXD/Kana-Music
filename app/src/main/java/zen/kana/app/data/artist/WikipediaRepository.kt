package zen.kana.app.data.artist

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import zen.kana.app.data.remote.HttpClientProvider
import java.net.URLEncoder

/**
 * Scraper Wikipedia untuk info/tentang penyanyi.
 *
 * Memakai REST API resmi Wikipedia (bukan HTML scraping rapuh):
 *  - /api/rest_v1/page/summary/{title}  → ringkasan + gambar + deskripsi
 *  - /w/api.php?list=search             → cari artikel yang cocok dari nama penyanyi
 *
 * Wikipedia Indonesia diprioritaskan (target pengguna Kana), lalu fallback Inggris.
 */
object WikipediaRepository {

    private const val UA = "KanaMusic/1.0 (music player; +https://github.com/ayashiiiyo/kuro)"

    data class WikiSummary(
        val lang: String,
        val title: String,
        val extract: String,
        val description: String?,
        val thumbnailUrl: String?,
        val pageUrl: String
    )

    /**
     * Cari bio penyanyi dari Wikipedia.
     * Langkah: search judul artikel → ambil summary artikel terbaik.
     */
    suspend fun getArtistBio(artistName: String): WikiSummary? = withContext(Dispatchers.IO) {
        if (artistName.isBlank()) return@withContext null
        for (lang in listOf("id", "en")) {
            try {
                val title = searchBestTitle(lang, artistName) ?: continue
                val summary = fetchSummary(lang, title)
                if (summary != null && summary.extract.isNotBlank()) return@withContext summary
            } catch (_: Exception) { /* coba bahasa berikutnya */ }
        }
        null
    }

    /** Cari judul artikel paling cocok untuk nama penyanyi. */
    private fun searchBestTitle(lang: String, query: String): String? {
        val url = "https://$lang.wikipedia.org/w/api.php?action=query&list=search&srsearch=" +
            URLEncoder.encode(query, "UTF-8") + "&format=json&srlimit=5"
        val body = httpGet(url) ?: return null
        val arr = JSONObject(body).optJSONObject("query")?.optJSONArray("search") ?: return null
        val qNorm = query.lowercase().trim()
        var best: String? = null
        var bestScore = 0
        for (i in 0 until arr.length()) {
            val title = arr.optJSONObject(i)?.optString("title", "") ?: continue
            val tNorm = title.lowercase().trim()
            val score = when {
                tNorm == qNorm -> 100
                tNorm.contains(qNorm) -> 80
                qNorm.contains(tNorm) -> 60
                sharedTokens(qNorm, tNorm) -> 40
                else -> 0
            }
            if (score > bestScore) { bestScore = score; best = title }
        }
        // Tolak bila tidak ada kecocokan yang wajar (jangan ambil artikel sembarang).
        return if (bestScore >= 40) best else null
    }

    private fun sharedTokens(a: String, b: String): Boolean {
        val at = a.split(" ").filter { it.length >= 3 }.toSet()
        val bt = b.split(" ").filter { it.length >= 3 }.toSet()
        return at.intersect(bt).isNotEmpty()
    }

    /** Ambil ringkasan artikel (extract + gambar). */
    private fun fetchSummary(lang: String, title: String): WikiSummary? {
        val url = "https://$lang.wikipedia.org/api/rest_v1/page/summary/" +
            URLEncoder.encode(title.replace(' ', '_'), "UTF-8")
        val body = httpGet(url) ?: return null
        val root = JSONObject(body)
        if (root.optString("type", "") == "disambiguation") return null
        val extract = root.optString("extract", "")
        if (extract.isBlank()) return null
        return WikiSummary(
            lang = lang,
            title = root.optString("title", title),
            extract = extract,
            description = root.optString("description", "").ifBlank { null },
            thumbnailUrl = root.optJSONObject("thumbnail")?.optString("source", "")?.ifBlank { null },
            pageUrl = root.optJSONObject("content_urls")?.optJSONObject("desktop")
                ?.optString("page", "")?.ifBlank { "https://$lang.wikipedia.org/wiki/$title" }
                ?: "https://$lang.wikipedia.org/wiki/$title"
        )
    }

    private fun httpGet(url: String): String? = try {
        val req = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Accept", "application/json")
            .get().build()
        HttpClientProvider.client.newCall(req).execute().use { resp ->
            if (resp.code == 200) resp.body?.string()?.takeIf { it.isNotBlank() } else null
        }
    } catch (_: Exception) { null }
}
