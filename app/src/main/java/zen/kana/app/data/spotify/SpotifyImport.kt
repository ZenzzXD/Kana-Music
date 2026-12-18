package zen.kana.app.data.spotify

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import zen.kana.app.data.remote.HttpClientProvider

/**
 * Model import playlist Spotify (mekanisme ala Auvalys: scrape halaman publik
 * Spotify via WebView headless, tanpa login/API key).
 */
data class SpotifyRow(
    val title: String,
    val artists: List<String>,
    val durationSec: Int?
) {
    fun query(): String = buildString {
        append(title)
        if (artists.isNotEmpty()) { append(' '); append(artists.joinToString(" ")) }
    }
}

data class SpotifyPlaylistInfo(
    val name: String?,
    val rows: List<SpotifyRow>
)

object SpotifyImport {

    /**
     * Ambil ID playlist/album (22 char base62) dari berbagai bentuk link:
     *  - https://open.spotify.com/playlist/{id}
     *  - https://open.spotify.com/intl-id/album/{id}
     *  - spotify:playlist:{id}
     */
    private val URL_REGEX = Regex("""open\.spotify\.com/(?:[a-z-]+/)*(?:playlist|album)/([A-Za-z0-9]{22})""", RegexOption.IGNORE_CASE)
    private val URI_REGEX = Regex("""spotify:(?:playlist|album):([A-Za-z0-9]{22})""", RegexOption.IGNORE_CASE)

    fun parsePlaylistId(input: String): String? {
        val s = input.trim()
        if (s.isEmpty()) return null
        URL_REGEX.find(s)?.let { return it.groupValues[1] }
        URI_REGEX.find(s)?.let { return it.groupValues[1] }
        // Kalau user hanya menempel ID 22 karakter.
        if (Regex("^[A-Za-z0-9]{22}$").matches(s)) return s
        return null
    }

    fun playlistUrl(id: String): String = "https://open.spotify.com/playlist/$id"

    /**
     * JS scraper (ditulis sendiri, fungsi setara dengan pendekatan Auvalys):
     * membaca grid tracklist Spotify, kumpulkan baris (judul/artis/durasi),
     * auto-scroll bertahap, dan laporkan `done` saat habis.
     */
    val SCRAPER_JS: String = """
        (function(){
          var S = window.__kanaImp || (window.__kanaImp = {seen:{}, sweep:0, idle:0});
          function txt(e){ return e ? (e.textContent||'').replace(/\s+/g,' ').trim() : ''; }
          var grid = document.querySelector('[data-testid="playlist-tracklist"]')
                  || document.querySelector('[role="grid"]');
          if(!grid) return JSON.stringify({rows:[], done:false});
          var rr = grid.querySelectorAll('[role="row"]');
          var fresh = [];
          for(var i=0;i<rr.length;i++){
            var r=rr[i];
            var idx=parseInt(r.getAttribute('aria-rowindex')||'0',10);
            var link=r.querySelector('a[href*="/track/"]');
            if(!idx||!link||S.seen[idx]) continue;
            var title=txt(link.querySelector('div'))||txt(link);
            var as=r.querySelectorAll('a[href*="/artist/"]');
            var artists=[];
            for(var j=0;j<as.length;j++){var t=txt(as[j]); if(t&&artists.indexOf(t)<0)artists.push(t);}
            var dur=null;
            var cells=r.querySelectorAll('[role="gridcell"]');
            for(var c=cells.length-1;c>=0;c--){var mm=txt(cells[c]).match(/^(\d+):(\d\d)$/); if(mm){dur=parseInt(mm[1],10)*60+parseInt(mm[2],10); break;}}
            S.seen[idx]=1;
            fresh.push({t:title,a:artists,d:dur});
          }
          var sc=grid;
          while(sc&&sc!==document.body&&sc!==document.documentElement){
            var st=window.getComputedStyle(sc);
            if((st.overflowY==='auto'||st.overflowY==='scroll')&&sc.scrollHeight>sc.clientHeight+10) break;
            sc=sc.parentElement;
          }
          if(!sc||sc===document.body||sc===document.documentElement) sc=document.scrollingElement;
          var done=false;
          if(sc&&sc.scrollHeight>sc.clientHeight+10){
            var atEnd=sc.scrollTop+sc.clientHeight>=sc.scrollHeight-4;
            if(fresh.length===0&&atEnd) S.idle++; else S.idle=0;
            if(S.idle>=2){ S.idle=0; S.sweep++; if(S.sweep>=4) done=true; else sc.scrollTop=0; }
            else { var steps=[0.8,0.5,0.35,0.25]; sc.scrollTop=sc.scrollTop+Math.max(80,Math.floor(sc.clientHeight*steps[Math.min(S.sweep,3)])); }
          } else { done=true; }
          return JSON.stringify({rows:fresh, done:done});
        })()
    """.trimIndent()

    /**
     * Ambil daftar lagu playlist via halaman EMBED publik Spotify (server-rendered
     * `__NEXT_DATA__` berisi trackList) — tanpa login, tanpa WebView.
     */
    suspend fun fetchPlaylist(id: String): SpotifyPlaylistInfo? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("https://open.spotify.com/embed/playlist/$id")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36")
                .header("Accept-Language", "en-US,en;q=0.8")
                .header("Accept", "text/html")
                .get().build()
            val html = HttpClientProvider.client.newCall(req).execute().use { resp ->
                if (resp.code != 200) return@withContext null
                resp.body?.string() ?: return@withContext null
            }
            val m = Regex("""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(html)
                ?: return@withContext null
            val data = JSONObject(m.groupValues[1])
            val entity = data.optJSONObject("props")?.optJSONObject("pageProps")
                ?.optJSONObject("state")?.optJSONObject("data")?.optJSONObject("entity")
                ?: return@withContext null
            val name = entity.optString("name", "").ifBlank { null }
            val trackList = entity.optJSONArray("trackList") ?: return@withContext SpotifyPlaylistInfo(name, emptyList())
            val rows = mutableListOf<SpotifyRow>()
            val seen = HashSet<String>()
            for (i in 0 until trackList.length()) {
                val t = trackList.optJSONObject(i) ?: continue
                val title = t.optString("title", "").trim()
                if (title.isEmpty()) continue
                val subtitle = t.optString("subtitle", "").trim()
                val key = title.lowercase() + "|" + subtitle.lowercase()
                if (!seen.add(key)) continue
                val durMs = if (t.has("duration") && !t.isNull("duration")) t.optLong("duration", 0L) else 0L
                val artists = if (subtitle.isEmpty()) emptyList()
                    else subtitle.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                rows.add(SpotifyRow(title, artists, if (durMs > 0) (durMs / 1000).toInt() else null))
            }
            SpotifyPlaylistInfo(name, rows)
        } catch (_: Exception) {
            null
        }
    }

}
