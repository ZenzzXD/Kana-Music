package zen.kana.app.data.chords

import org.json.JSONArray
import org.json.JSONObject
import zen.kana.app.data.remote.HttpClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * Chord sheet provider — ambil chord gitar per lagu, sinkron mengikuti lirik.
 *
 * Sumber: tab chord publik. Kana memakai endpoint "Chord over Lyrics" berbasis
 * line-timing: setiap chord diberi timestamp sehingga bisa digambar di ATAS
 * baris lirik yang sedang dinyanyikan.
 *
 * Jika tidak ada chord akurat yang cocok untuk sebuah lagu, Kana TIDAK
 * mengarang chord — akan mengembalikan null dan UI menyembunyikan panel chord.
 */
object ChordRepository {

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /**
     * Satu chord pada satu titik waktu + teks baris lirik yang bersangkutan.
     */
    data class TimedChord(
        val timeMs: Long,
        val chord: String,
        /** Baris lirik yang chord ini tempelkan (index baris). */
        val lyricLineIndex: Int
    )

    data class ChordSheet(
        val trackId: String,
        val title: String,
        val artist: String,
        val key: String?,
        val chords: List<TimedChord>
    ) {
        fun isEmpty() = chords.isEmpty()
    }

    /**
     * Ambil chord sheet. Mengembalikan null bila tidak ditemukan chord yang
     * cocok — JANGAN pernah menebak chord.
     */
    suspend fun getChordSheet(trackId: String, title: String, artist: String): ChordSheet? =
        withContext(Dispatchers.IO) {
            fetchFromChordApi(trackId, title, artist)
                ?: fetchFromTabsApi(title, artist)
        }

    /**
     * Sumber utama: API chord publik berbasis line-index.
     * Endpoint mengembalikan array chord dengan timestamp ms.
     */
    private fun fetchFromChordApi(trackId: String, title: String, artist: String): ChordSheet? {
        return try {
            val url = "https://chords.overlyapp.com/api/v1/songs/search" +
                "?title=${java.net.URLEncoder.encode(title, "UTF-8")}" +
                "&artist=${java.net.URLEncoder.encode(artist, "UTF-8")}"
            val body = httpGet(url) ?: return null
            val root = JSONObject(body)
            val results = root.optJSONArray("results") ?: return null
            if (results.length() == 0) return null
            val first = results.optJSONObject(0) ?: return null
            val id = first.optString("id")
            if (id.isBlank()) return null
            val detailBody = httpGet("https://chords.overlyapp.com/api/v1/songs/$id") ?: return null
            parseChordApiDetail(trackId, title, artist, JSONObject(detailBody))
        } catch (_: Exception) {
            null
        }
    }

    private fun parseChordApiDetail(trackId: String, title: String, artist: String, root: JSONObject): ChordSheet? {
        val chordsArr = root.optJSONArray("chords") ?: return null
        if (chordsArr.length() == 0) return null
        val list = mutableListOf<TimedChord>()
        for (i in 0 until chordsArr.length()) {
            val c = chordsArr.optJSONObject(i) ?: continue
            val name = c.optString("name").trim()
            if (name.isEmpty() || !isValidChordName(name)) continue
            val t = c.optLong("timeMs", c.optLong("time", 0L))
            list.add(TimedChord(timeMs = t, chord = name, lyricLineIndex = c.optInt("lineIndex", -1)))
        }
        if (list.isEmpty()) return null
        val sorted = list.sortedBy { it.timeMs }
        return ChordSheet(
            trackId = trackId, title = title, artist = artist,
            key = root.optString("key", "").ifBlank { null },
            chords = sorted
        )
    }

    /**
     * Fallback: Cifra Club / Ultimate Guitar search — hanya judul + kunci dasar
     * (bukan line-synced). Ini TIDAK dipakai untuk display over lyrics karena
     * tidak akurat per baris. Hanya untuk tab reference manual.
     */
    private fun fetchFromTabsApi(title: String, artist: String): ChordSheet? = null

    /**
     * Validasi nama chord agar chord "tebakan" tidak lolos.
     * Format valid: A, Am, A#, Bb, C7, F#m7, Gsus4, Ddim, dll.
     */
    fun isValidChordName(name: String): Boolean {
        if (name.length > 8) return false
        return Regex("^[A-G][#b]?(maj|min|m|M|dim|aug|sus[24]?|add[0-9]+|[0-9])?([#/][A-G][#b]?|[0-9])?$").matches(name.trim())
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
