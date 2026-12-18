package zen.kana.app.data.island

import zen.kana.app.data.lyrics.LyricsData

/**
 * Model lirik untuk Dynamic Island, port dari GemaLyricsData:
 * pencarian baris aktif per waktu, progres fill karaoke per baris,
 * dan waktu efektif dengan LEAD 0.28 detik.
 */
data class IslandLyricLine(
    val timeSec: Double,
    val text: String,
    val isInterlude: Boolean = false
) {
    val isBlank: Boolean
        get() = isInterlude || text.isBlank()
}

class IslandLyricsData(
    val trackId: String,
    val lines: List<IslandLyricLine>,
    val synced: Boolean,
    var offsetSec: Double = 0.0
) {
    val isEmpty: Boolean
        get() = lines.isEmpty()

    /** Index baris terakhir dengan waktu <= [t], atau -1. */
    fun indexAt(t: Double): Int {
        var lo = 0
        var hi = lines.size - 1
        var result = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeSec <= t) {
                result = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return result
    }

    /** Fraksi 0..1 teks baris yang sudah "dinyanyikan" pada waktu efektif [eff]. */
    fun fillFor(idx: Int, eff: Double): Float {
        if (idx < 0 || idx >= lines.size) return 0f
        val line = lines[idx]
        val nextTime = if (idx + 1 < lines.size) lines[idx + 1].timeSec else line.timeSec + 5.0
        val spanPart = maxOf(0.4, nextTime - line.timeSec) * 0.92
        val lengthPart = maxOf(1.4, line.text.trim().length * 0.12)
        val denominator = maxOf(0.5, minOf(spanPart, lengthPart))
        return ((eff - line.timeSec) / denominator).coerceIn(0.0, 1.0).toFloat()
    }

    fun effectiveSec(positionMs: Long): Double = positionMs / 1000.0 + offsetSec + LEAD

    companion object {
        const val LEAD = 0.28

        private val NOTE_ONLY = Regex("^[\\u266a\\u266b\\u266c\\s\\-\u2013.()\\[\\]]+$")
        private val INTERLUDE_LABELS = setOf(
            "(instrumental)", "[instrumental]", "(intro)", "[intro]",
            "(music)", "[music]", "(instrumental break)", "instrumental"
        )

        fun from(lyrics: LyricsData): IslandLyricsData = IslandLyricsData(
            trackId = lyrics.trackId,
            lines = lyrics.lines.map { line ->
                val trimmed = line.text.trim()
                IslandLyricLine(
                    timeSec = line.timeMs / 1000.0,
                    text = line.text,
                    isInterlude = trimmed.isEmpty() ||
                        NOTE_ONLY.matches(trimmed) ||
                        trimmed.lowercase() in INTERLUDE_LABELS
                )
            },
            synced = lyrics.isSynced
        )
    }
}
