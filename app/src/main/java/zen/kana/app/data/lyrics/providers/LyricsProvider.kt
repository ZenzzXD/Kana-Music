package zen.kana.app.data.lyrics.providers

import okhttp3.Request
import org.json.JSONObject
import zen.kana.app.data.lyrics.LrcParser
import zen.kana.app.data.lyrics.LyricsData
import zen.kana.app.data.lyrics.LyricLine
import zen.kana.app.data.remote.HttpClientProvider
import java.net.URLEncoder
import kotlin.math.abs

/**
 * What a single provider returned for one lookup.
 *
 * Success always carries lyrics that already parsed into [LyricsData] so the
 * orchestrator never has to re-derive sync state from raw text.
 */
sealed interface ProviderResult {
    data class Success(
        val data: LyricsData,
        val provider: LyricsProviderId,
        /** true when the lyrics carry real timestamps. */
        val synced: Boolean,
        /** Short human-readable note about which candidate/matching was used. */
        val detail: String? = null
    ) : ProviderResult

    /** Provider responded fine but has nothing for this track. */
    data object Empty : ProviderResult

    /** Provider could not be reached / errored. Caller may retry or fall through. */
    data class Error(val message: String? = null) : ProviderResult
}

/** Search identity passed to every provider lookup. */
data class LyricsQuery(
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    /** seconds, 0 when unknown. */
    val durationSeconds: Long = 0L,
    /** YouTube video id when known — required by videoId-keyed providers. */
    val videoId: String? = null,
    val isrc: String? = null
)

/**
 * A single lyrics provider. Implementations must never throw; every failure
 * becomes [ProviderResult.Error]. All network work happens on the caller's
 * dispatcher (the repository already runs on IO).
 */
interface LyricsProvider {
    val id: LyricsProviderId
    suspend fun fetch(query: LyricsQuery): ProviderResult
}

internal object ProviderHttp {
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

    fun get(url: String, headers: Map<String, String> = emptyMap()): Pair<Int, String?> {
        return try {
            val builder = Request.Builder().url(url).header("User-Agent", UA).get()
            headers.forEach { (k, v) -> builder.header(k, v) }
            HttpClientProvider.client.newCall(builder.build()).execute().use { resp ->
                resp.code to resp.body?.string()
            }
        } catch (_: Exception) {
            -1 to null
        }
    }

    fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}

/**
 * Same scoring idea as the Auralys reference `best()`: prefer exact normalized
 * title, then artist, then duration proximity. Returns the index of the best
 * candidate or -1.
 */
internal object CandidatePicker {

    fun norm(value: String?): String =
        (value ?: "").lowercase()
            .replace(Regex("""\(.*?\)|\[.*?\]|feat\.?|ft\.?"""), "")
            .replace(Regex("""[^a-z0-9]+"""), " ")
            .trim()

    fun <T> pickBest(
        list: List<T>,
        title: (T) -> String?,
        artist: (T) -> String?,
        durationSeconds: (T) -> Long,
        queryTitle: String,
        queryArtist: String,
        queryDurationSec: Long
    ): T? {
        var bestIdx = -1
        var bestScore = -Double.MAX_VALUE
        val qTitle = norm(queryTitle)
        val qArtist = norm(queryArtist)
        for ((i, item) in list.withIndex()) {
            var score = 0.0
            val t = norm(title(item))
            val a = norm(artist(item))
            var d = durationSeconds(item)
            if (d > 10000) d /= 1000
            if (qTitle.isNotEmpty() && t.isNotEmpty()) {
                score += when {
                    t == qTitle -> 4.0
                    t.contains(qTitle) || qTitle.contains(t) -> 2.0
                    else -> 0.0
                }
            }
            if (qArtist.isNotEmpty() && a.isNotEmpty()) {
                score += when {
                    a == qArtist -> 2.0
                    a.contains(qArtist) || qArtist.contains(a) -> 1.0
                    else -> 0.0
                }
            }
            if (d > 0 && queryDurationSec > 0) {
                val diff = abs(d - queryDurationSec)
                score += when {
                    diff <= 3 -> 3.0
                    diff <= 10 -> 1.0
                    else -> -(diff / 60.0)
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestIdx = i
            }
        }
        return if (bestIdx >= 0) list[bestIdx] else null
    }
}

/**
 * Parses raw provider text into a [LyricsData], auto-detecting synced vs plain.
 * Handles LRC lines, TTML blocks, and plain text; tolerates HTML entities/tags.
 */
internal object ProviderTextParser {

    private val HTML_ENTITY = Regex("""&(amp|lt|gt|quot|#0?39;|nbsp);""")
    private val HTML_TAG = Regex("""<[^>]+>""")

    fun decodeHtml(text: String): String = text
        .replace(Regex("""<br\s*/?>"""), "\n")
        .replace(HTML_TAG, "")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#0?39;".toRegex(), "'")
        .replace("&nbsp;", " ")

    fun isSynced(raw: String): Boolean =
        raw.lineSequence().any { it.contains(Regex("""\[\s*\d{1,3}:\d{2}(?:[.:]\d{1,3})?\s*\]""")) }

    /** Convert TTML to LRC text. Falls back to stripping tags when no <p begin=. */
    fun ttmlToLrc(xml: String): String {
        val out = StringBuilder()
        val block = Regex("""<p\b[^>]*\bbegin="([^"]+)"[^>]*>([\s\S]*?)</p>""", RegexOption.IGNORE_CASE)
        var matched = false
        for (m in block.findAll(xml)) {
            matched = true
            val text = decodeHtml(m.groupValues[2]).replace(Regex("""\s+"""), " ").trim()
            if (text.isEmpty()) continue
            val seconds = parseTimestampToSeconds(m.groupValues[1])
            out.append(lrcTimeTag(seconds)).append(text).append('\n')
        }
        if (!matched) {
            val stripped = decodeHtml(xml)
            return stripped
        }
        return out.toString().trim()
    }

    fun parseTimestampToSeconds(value: String): Double {
        val t = value.trim()
        if (t.endsWith("ms")) return (t.dropLast(2).toDoubleOrNull() ?: 0.0) / 1000.0
        if (t.endsWith("s")) return t.dropLast(1).toDoubleOrNull() ?: 0.0
        val parts = t.split(":")
        return parts.fold(0.0) { acc, p -> acc * 60 + (p.toDoubleOrNull() ?: 0.0) }
    }

    fun lrcTimeTag(seconds: Double): String {
        val v = seconds.coerceAtLeast(0.0)
        val minute = (v / 60).toInt()
        val second = (v % 60).toInt()
        val centi = ((v % 1) * 100).toInt()
        return "[%02d:%02d.%02d]".format(minute, second, centi)
    }

    /**
     * Build LyricsData from raw text. When synced, delegates to [LrcParser.parse]
     * to keep one canonical parser for timestamped content.
     */
    fun toLyricsData(
        trackId: String,
        title: String,
        artist: String,
        raw: String,
        forcedSynced: Boolean? = null
    ): LyricsData? {
        val cleaned = decodeHtml(raw).trim()
        if (cleaned.isEmpty()) return null
        val synced = forcedSynced ?: isSynced(cleaned)
        return if (synced) {
            val lines = LrcParser.parse(cleaned)
            if (lines.isEmpty()) return null
            LyricsData(trackId, title, artist, lines, isSynced = true)
        } else {
            val lines = LrcParser.parsePlain(cleaned)
            val sanitized = LrcParser.sanitizeLines(lines)
            if (sanitized.isEmpty()) return null
            LyricsData(trackId, title, artist, sanitized.map { it.copy(timeMs = 0L) }, isSynced = false)
        }
    }
}
