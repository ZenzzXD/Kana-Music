package zen.kana.app.data.lyrics

/**
 * One timed word (or syllable) inside a line — powers karaoke word-highlight.
 */
data class LyricWord(
    val timeMs: Long,
    val durationMs: Long,
    val text: String
)

private val WORD_CHUNK_REGEX = Regex("\\S+\\s*")
private val VOWEL_REGEX = Regex("[aeiouy]+")

/**
 * Kata-kata berwaktu untuk karaoke. Memakai word timing dari provider bila ada;
 * kalau tidak, timing diperkirakan dari rentang baris (dibagi per suku kata)
 * sehingga highlight tetap mengikuti tiap kata sesuai lirik.
 */
fun LyricLine.karaokeWords(nextLineStartMs: Long? = null): List<LyricWord> {
    if (words.isNotEmpty() && words.any { it.timeMs > 0L }) return words
    val chunks = WORD_CHUNK_REGEX.findAll(text).map { it.value }.toList()
    if (chunks.isEmpty()) return emptyList()
    val end = (endTimeMs ?: nextLineStartMs ?: (timeMs + 4000L)).coerceAtLeast(timeMs + 400L)
    val weights = chunks.map { chunk ->
        val trimmed = chunk.trim()
        VOWEL_REGEX.findAll(trimmed).count().coerceAtLeast(1) + 0.07f * trimmed.length
    }
    val total = weights.sum().coerceAtLeast(0.0001f)
    var acc = 0f
    return chunks.mapIndexed { i, chunk ->
        val a = timeMs + ((acc / total) * (end - timeMs)).toLong()
        acc += weights[i]
        val b = timeMs + ((acc / total) * (end - timeMs)).toLong()
        LyricWord(a, (b - a).coerceAtLeast(1L), chunk)
    }
}

/** Index kata terakhir yang sudah dinyanyikan pada [positionMs], atau -1. */
fun List<LyricWord>.sungWordIndexAt(positionMs: Long): Int {
    var lo = 0
    var hi = lastIndex
    var result = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (this[mid].timeMs <= positionMs) {
            result = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    return result
}

data class LyricLine(
    val timeMs: Long,
    val text: String,
    var translation: String? = null,
    /** Transliterasi teks asli (mis. romaji/pinyin/latin) bila tersedia. */
    var romanization: String? = null,
    val endTimeMs: Long? = null,
    /** Word-level timing when the provider supplies it (LyricsPlus word mode). */
    val words: List<LyricWord> = emptyList()
) {
    /** Index of the word active at [positionMs], or -1. */
    fun getCurrentWordIndex(positionMs: Long): Int {
        if (words.isEmpty()) return -1
        var result = -1
        for (i in words.indices) {
            if (words[i].timeMs <= positionMs) result = i else break
        }
        return result
    }
}

private val INTRO_TOKEN_REGEX = Regex("^[♪♫🎶\\s\\-\\.\\(\\)\\[\\]]*(?:instrumental|intro|music)?[♪♫🎶\\s\\-\\.\\(\\)\\[\\]]*$")
private val INTRO_STATIC_SET = setOf("♪", "♫", "🎶", "(instrumental)", "[instrumental]", "(intro)", "[intro]", "intro", "...", "---", "--", "null")

internal fun isIntroToken(text: String): Boolean {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return true
    val lower = trimmed.lowercase()
    if (lower in INTRO_STATIC_SET) {
        return true
    }
    return INTRO_TOKEN_REGEX.matches(lower)
}

data class LyricsData(
    val trackId: String,
    val title: String,
    val artist: String,
    val lines: List<LyricLine>,
    val isSynced: Boolean = true,
    /** Human-readable provider name (e.g. "LRCLib") when known. */
    val providerName: String? = null
) {
    fun getCurrentLineIndex(positionMs: Long): Int {
        if (!isSynced || lines.isEmpty()) return -1

        val effectivePos = positionMs.coerceAtLeast(0L)
        val firstLine = lines[0]

        if (effectivePos < firstLine.timeMs) {
            return -1
        }

        if (firstLine.timeMs == 0L) {
            if (isIntroToken(firstLine.text)) {
                val nextTime = if (lines.size > 1) lines[1].timeMs else Long.MAX_VALUE
                if (effectivePos < nextTime) {
                    return -1
                }
            }
            if (positionMs < 0L) {
                return -1
            }
            if (isIntroToken(firstLine.text) && lines.size > 1 && lines[1].timeMs >= 3000L && effectivePos < minOf(lines[1].timeMs / 2, 2000L)) {
                return -1
            }
        }

        var left = 0
        var right = lines.size - 1
        var result = -1

        while (left <= right) {
            val mid = (left + right) / 2
            if (lines[mid].timeMs <= effectivePos) {
                result = mid
                left = mid + 1
            } else {
                right = mid - 1
            }
        }

        if (result == 0 && lines[0].timeMs == 0L && isIntroToken(lines[0].text)) {
            return -1
        }

        if (result >= 0) {
            val activeLine = lines[result]
            val end = activeLine.endTimeMs
            val nextLineStart = if (result + 1 < lines.size) lines[result + 1].timeMs else Long.MAX_VALUE
            if (end != null && nextLineStart - end > 5000L && effectivePos > end) {
                return -1
            }
            if (activeLine.text.isBlank()) {
                return -1
            }
        }

        return result
    }
}
