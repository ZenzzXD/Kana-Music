package zen.kana.app.data.chords

/**
 * A musical chord with its position in the song timeline.
 */
data class ChordLine(
    val timeMs: Long,
    val chord: String,
    val section: String? = null
)

/**
 * Full chord sheet for a track.
 */
data class ChordSheet(
    val trackId: String,
    val title: String,
    val artist: String,
    val chords: List<ChordLine>,
    val originalKey: String? = null
) {
    fun getCurrentChordIndex(positionMs: Long): Int {
        if (chords.isEmpty()) return -1
        var left = 0
        var right = chords.size - 1
        var result = -1
        while (left <= right) {
            val mid = (left + right) / 2
            if (chords[mid].timeMs <= positionMs) {
                result = mid
                left = mid + 1
            } else {
                right = mid - 1
            }
        }
        return result
    }

    fun getCurrentChord(positionMs: Long): ChordLine? {
        val idx = getCurrentChordIndex(positionMs)
        return if (idx >= 0) chords[idx] else null
    }

    fun getNextChord(positionMs: Long): ChordLine? {
        val idx = getCurrentChordIndex(positionMs)
        return if (idx >= 0 && idx + 1 < chords.size) chords[idx + 1] else null
    }
}

/**
 * Guitar chord fingering positions.
 * Strings ordered from low E (6th) to high e (1st): EADGBE.
 * fret value: -1 = muted (x), 0 = open, 1+ = fret number.
 */
data class ChordDiagram(
    val name: String,
    /** fret positions for strings low-E to high-e. */
    val frets: List<Int>,
    val fingers: List<Int> = emptyList()
) {
    companion object {
        val CHORDS: Map<String, ChordDiagram> = mapOf(
            "C" to ChordDiagram("C", listOf(-1, 3, 2, 0, 1, 0), listOf(0, 3, 2, 0, 1, 0)),
            "D" to ChordDiagram("D", listOf(-1, -1, 0, 2, 3, 2), listOf(0, 0, 0, 1, 3, 2)),
            "E" to ChordDiagram("E", listOf(0, 2, 2, 1, 0, 0), listOf(0, 2, 3, 1, 0, 0)),
            "F" to ChordDiagram("F", listOf(1, 3, 3, 2, 1, 1), listOf(1, 3, 4, 2, 1, 1)),
            "G" to ChordDiagram("G", listOf(3, 2, 0, 0, 0, 3), listOf(2, 1, 0, 0, 0, 3)),
            "A" to ChordDiagram("A", listOf(-1, 0, 2, 2, 2, 0), listOf(0, 0, 1, 2, 3, 0)),
            "B" to ChordDiagram("B", listOf(-1, 2, 4, 4, 4, 2), listOf(0, 1, 2, 3, 4, 1)),
            "Am" to ChordDiagram("Am", listOf(-1, 0, 2, 2, 1, 0), listOf(0, 0, 2, 3, 1, 0)),
            "Bm" to ChordDiagram("Bm", listOf(-1, 2, 4, 4, 3, 2), listOf(0, 1, 3, 4, 2, 1)),
            "Cm" to ChordDiagram("Cm", listOf(-1, 3, 5, 5, 4, 3), listOf(0, 3, 1, 2, 1, 1)),
            "Dm" to ChordDiagram("Dm", listOf(-1, -1, 0, 2, 3, 1), listOf(0, 0, 0, 2, 3, 1)),
            "Em" to ChordDiagram("Em", listOf(0, 2, 2, 0, 0, 0), listOf(0, 2, 3, 0, 0, 0)),
            "Fm" to ChordDiagram("Fm", listOf(1, 3, 3, 1, 1, 1), listOf(1, 3, 4, 1, 1, 1)),
            "Gm" to ChordDiagram("Gm", listOf(3, 5, 5, 3, 3, 3), listOf(1, 3, 4, 1, 1, 1)),
            "C#" to ChordDiagram("C#", listOf(-1, 4, 6, 6, 6, 4), listOf(0, 1, 3, 4, 2, 1)),
            "D#" to ChordDiagram("D#", listOf(-1, 6, 8, 8, 8, 6), listOf(0, 1, 3, 4, 2, 1)),
            "F#" to ChordDiagram("F#", listOf(2, 4, 4, 3, 1, 1), listOf(1, 3, 4, 2, 1, 1)),
            "G#" to ChordDiagram("G#", listOf(4, 6, 6, 5, 4, 4), listOf(1, 3, 4, 2, 1, 1)),
            "A#" to ChordDiagram("A#", listOf(-1, 1, 3, 3, 3, 1), listOf(0, 1, 2, 3, 4, 1)),
            "C7" to ChordDiagram("C7", listOf(-1, 3, 2, 3, 1, 0), listOf(0, 3, 2, 4, 1, 0)),
            "D7" to ChordDiagram("D7", listOf(-1, -1, 0, 2, 1, 2), listOf(0, 0, 0, 2, 1, 3)),
            "E7" to ChordDiagram("E7", listOf(0, 2, 0, 1, 0, 0), listOf(0, 2, 0, 1, 0, 0)),
            "G7" to ChordDiagram("G7", listOf(3, 2, 0, 0, 0, 1), listOf(3, 2, 0, 0, 0, 1)),
            "A7" to ChordDiagram("A7", listOf(-1, 0, 2, 0, 2, 0), listOf(0, 0, 1, 0, 2, 0))
        )

        /** Chord families for filtering and grouping. */
        val MAJOR_CHORDS = listOf("C", "D", "E", "F", "G", "A", "B")
        val MINOR_CHORDS = listOf("Am", "Bm", "Cm", "Dm", "Em", "Fm", "Gm")
    }
}

/**
 * Parse a chord from text, normalizing notation.
 */
object ChordParser {
    private val CHORD_LINE_REGEX = Regex("""\[?(\d{1,2}:\d{2}(?:[.:]\d{1,3})?)\]?\s*([A-G][#b]?[a-z0-9]*)""")
    private val TIME_TAG_REGEX = Regex("""\[(\d{1,2}):(\d{2}(?:[.:]\d{1,3})?)\]""")

    fun parse(chordSheet: String, trackId: String, title: String, artist: String): ChordSheet? {
        val lines = mutableListOf<ChordLine>()
        var currentSection: String? = null

        for (raw in chordSheet.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue

            // Section markers like [Verse], [Chorus], etc.
            if (line.matches(Regex("""^\[.*\]$""")) && !TIME_TAG_REGEX.containsMatchIn(line)) {
                currentSection = line.trim('[', ']')
                continue
            }

            val matches = CHORD_LINE_REGEX.findAll(line).toList()
            if (matches.isNotEmpty()) {
                for (m in matches) {
                    val timeTag = m.groupValues[1]
                    val chord = m.groupValues[2]
                    val parts = timeTag.split(":")
                    val min = parts[0].toLongOrNull() ?: 0L
                    val secParts = parts[1].split(".")
                    val sec = secParts[0].toLongOrNull() ?: 0L
                    val ms = if (secParts.size > 1) secParts[1].padEnd(3, '0').take(3).toLongOrNull() ?: 0L else 0L
                    val timeMs = min * 60_000 + sec * 1_000 + ms
                    lines.add(ChordLine(timeMs, chord, currentSection))
                }
            }
        }

        if (lines.isEmpty()) return null
        val sorted = lines.sortedBy { it.timeMs }
        return ChordSheet(trackId, title, artist, sorted, originalKey = detectKey(sorted))
    }

    private fun detectKey(chords: List<ChordLine>): String? {
        if (chords.isEmpty()) return null
        val first = chords.first().chord
        return Regex("""^([A-G][#b]?)""").find(first)?.groupValues?.get(1)
    }

    /**
     * Transpose all chords in a sheet by the given number of semitones.
     */
    fun transpose(sheet: ChordSheet, semitones: Int): ChordSheet {
        if (semitones == 0) return sheet
        val transposedChords = sheet.chords.map { line ->
            line.copy(chord = transposeChord(line.chord, semitones))
        }
        return sheet.copy(
            chords = transposedChords,
            originalKey = sheet.originalKey?.let { transposeChord(it, semitones) }
        )
    }

    private val SHARP_NOTES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    private val FLAT_NOTES = listOf("C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B")

    fun transposeChord(chord: String, semitones: Int): String {
        val match = Regex("""^([A-G][#b]?)(.*)$""").find(chord) ?: return chord
        val root = match.groupValues[1]
        val suffix = match.groupValues[2]

        val normalized = when (root) {
            "Db" -> "C#"; "Eb" -> "D#"; "Gb" -> "F#"; "Ab" -> "G#"; "Bb" -> "A#"
            else -> root
        }
        val idx = SHARP_NOTES.indexOf(normalized)
        if (idx < 0) return chord
        val newIdx = ((idx + semitones) % 12 + 12) % 12
        return SHARP_NOTES[newIdx] + suffix
    }

    /**
     * Get chord suggestion based on a melody note or key context.
     * Returns a list of chord names that fit the given context.
     */
    fun suggestChords(key: String, position: String): List<String> {
        return when (position.lowercase()) {
            "start" -> listOf(key, "${key}m", "C", "Am", "F", "G")
            "end" -> listOf(key, "F", "G", "Am", "Dm", "E7")
            "chorus" -> listOf(key, "F", "G", "Am", "Dm", "Em")
            else -> listOf(key, "${key}m", "C", "F", "G", "Am")
        }
    }
}
