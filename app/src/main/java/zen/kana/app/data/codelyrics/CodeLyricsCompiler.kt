package zen.kana.app.data.codelyrics

import java.text.Normalizer
import zen.kana.app.data.lyrics.LyricsData
import zen.kana.app.data.model.Track

/**
 * Compiler lirik ke kode bergaya Rust.
 *
 * Port dari konsep "IDE Lyric 3": tiap baris lirik diubah menjadi satu unit
 * kode Rust pendek (statement, comment untuk ad-lib/baris berulang, dan
 * `Err(...)` untuk baris terakhir) memakai template deterministik yang dipilih
 * dari hash judul + artis. Setiap token membawa rentang waktu (ms) hasil
 * penurunan dari timestamp LRC (dan word timing bila provider menyediakannya)
 * sehingga UI dapat mengetik kodenya sinkron dengan lirik.
 *
 * Sumber lirik tetap memakai provider aplikasi (LRCLIB, dll.) yang sama
 * dengan halaman lirik biasa; tidak ada API YouTube di sini.
 */
object CodeLyricsCompiler {

    enum class Role { KW, TY, FN, VAR, STR, ERR, CM, CMT, PUN, SP }

    data class Token(
        val text: String,
        val role: Role,
        val startMs: Long,
        val endMs: Long,
        val squiggle: Boolean,
        val isError: Boolean
    )

    data class Line(
        val indent: Int,
        val tokens: List<Token>,
        val unit: Int,
        val ghost: String?,
        val startMs: Long,
        val endMs: Long
    ) {
        val text: String
            get() = tokens.joinToString("") { it.text }
    }

    enum class UnitKind { STATEMENT, COMMENT, ERROR }

    data class Unit(
        val timeMs: Long,
        val endMs: Long,
        val kind: UnitKind
    )

    data class Meta(
        val fnName: String,
        val fileName: String,
        val artistSlug: String,
        val typeA: String,
        val typeB: String
    )

    data class Doc(
        val lines: List<Line>,
        val units: List<Unit>,
        val meta: Meta,
        val durationMs: Long,
        val firstUnitMs: Long,
        val providerName: String?
    ) {
        fun plainText(): String = lines.joinToString("\n") { line ->
            val ghost = line.ghost?.let { "  /* $it */" }.orEmpty()
            "    ".repeat(line.indent) + line.text + ghost
        }
    }

    private data class Word(val raw: String, val id: String, val display: String)

    private data class RawToken(
        val text: String,
        val role: String,
        val parts: List<Pair<Int, Int>>? = null
    )

    private data class TemplateLine(var indent: Int, val tokens: MutableList<RawToken>)

    private data class BuiltToken(
        val text: String,
        val role: Role,
        val parts: List<Pair<Int, Int>>?,
        val squiggle: Boolean,
        val isError: Boolean,
        var startMs: Long = 0L,
        var endMs: Long = 0L
    )

    private data class BuiltLine(
        val indent: Int,
        val tokens: List<BuiltToken>,
        val unit: Int,
        val ghost: String?
    )

    private data class WorkLine(
        val timeSec: Double,
        val endSec: Double,
        val text: String,
        val givenSec: List<Double>?
    )

    private data class CompiledUnit(
        val timeSec: Double,
        val endSec: Double,
        val kind: UnitKind,
        val words: List<Word>,
        val givenSec: List<Double>?,
        val startLine: Int
    )

    private data class Statement(val minWords: Int, val maxWords: Int, val template: String)

    /**
     * Mulberry32, sama dengan RNG di referensi, supaya hasil kode untuk lagu
     * yang sama selalu identik.
     */
    private class Rng(seed: Int) {
        private var state: Int = seed

        fun next(): Double {
            state += 0x6d2b79f5
            var t = state
            t = (t xor (t ushr 15)) * (1 or t)
            t = (t + (t xor (t ushr 7)) * (61 or t)) xor t
            return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toDouble() / 4294967296.0
        }
    }

    private val ADLIB = setOf(
        "oh", "ooh", "ohh", "ooo", "oooh", "yeah", "yea", "hey", "la", "na", "nah",
        "uh", "uhh", "ah", "aah", "ahh", "mm", "mmm", "mmmm", "hmm", "woah", "whoa",
        "ay", "ayy", "yo", "ha", "eh", "huh", "woo", "doo", "da", "du"
    )

    private val RUST_KW = setOf(
        "fn", "let", "mut", "pub", "use", "mod", "struct", "enum", "impl", "trait",
        "match", "if", "else", "while", "for", "in", "loop", "return", "async",
        "await", "move", "ref", "self", "Self", "super", "crate", "type", "where",
        "true", "false", "as", "break", "continue"
    )

    private val CTRL_IF = setOf(
        "if", "when", "whenever", "once", "unless", "since", "because", "cause",
        "jika", "bila", "kalau"
    )

    private val CTRL_WHILE = setOf("while", "until", "till", "during", "selama", "hingga")

    private val GHOST_HINTS = listOf(
        "still vivid",
        "only in my mind",
        "never forgot you",
        "somewhere quiet",
        "hard to let go",
        "still here",
        "echoes remain",
        "unresolved memory"
    )

    private val STATEMENTS = listOf(
        Statement(1, 1, "fn:{0} pun:( pun:) pun:;"),
        Statement(1, 1, "kw:let _ var:{0} _ pun:= _ var:{0} pun:;"),
        Statement(1, 1, "pun:. fn:{0} pun:( pun:) pun:;"),
        Statement(2, 2, "kw:let _ var:{0} _ pun:= _ fn:{1} pun:( pun:) pun:;"),
        Statement(2, 2, "var:{0} pun:. fn:{1} pun:( pun:) pun:;"),
        Statement(2, 2, "fn:{0} pun:( NL > var:{1} pun:) pun:;"),
        Statement(2, 2, "pun:. fn:{0} pun:( NL > err:{\"1} pun:) pun:;"),
        Statement(3, 3, "var:{0} pun:. fn:{1} pun:( NL > var:{2} pun:) pun:;"),
        Statement(3, 3, "fn:{0} pun:( var:{1} pun:) NL > pun:. fn:{2} pun:( pun:) pun:;"),
        Statement(3, 3, "kw:let _ var:{0} _ pun:= _ var:{1} pun:. fn:{2} pun:( pun:) pun:;"),
        Statement(3, 3, "pun:. fn:{0} pun:( NL > var:{1} pun:. err:{2} pun:) pun:;"),
        Statement(4, 4, "fn:{0} pun:( var:{1} pun:) NL > pun:. fn:{2} pun:( NL > err:{\"3} pun:) pun:;"),
        Statement(4, 4, "var:{0} pun:. fn:{1} pun:( NL > var:{2} pun:. err:{3} pun:) pun:;"),
        Statement(4, 99, "fn:{0..1} pun:( NL > var:{2..} pun:) pun:;"),
        Statement(5, 99, "var:{0} pun:. fn:{1..2} pun:( NL > var:{3..} pun:) pun:;"),
        Statement(5, 99, "fn:{0..1} pun:( var:{2} pun:) NL > pun:. fn:{3} pun:( NL > err:{\"4..} pun:) pun:;"),
        Statement(6, 99, "var:{0..1} pun:. fn:{2..3} pun:( NL > var:{4} pun:. err:{5..} pun:) pun:;")
    )

    private val DIACRITICS = Regex("[\\u0300-\\u036f]")
    private val WORD_DECOR = Regex("[()\\[\\]{}\"\u201c\u201d]")
    private val EDGE_PUNCT = Regex("^[^\\p{L}\\p{N}']+|[^\\p{L}\\p{N}']+$")
    private val WHITESPACE = Regex("\\s+")
    private val NOTE_CHARS = Regex("[\\u266a\\u266b\\uD83C\\uDFB6]+")
    private val PLACEHOLDER = Regex("^\\{([\"=^]?)(\\d+)(?:(\\.\\.)(\\d*))?(\\^?)\\}$")
    private val AT_SUFFIX = Regex("@(\\d+)(?:\\.\\.(\\d+))?$")

    fun compile(lyrics: LyricsData, track: Track): Doc {
        val work = buildWorkLines(lyrics)
        val prepared = work.mapNotNull { line ->
            val words = prepWords(line.text)
            if (words.isEmpty()) null else line to words
        }
        val seed = hashStr("${track.title}|${track.artist}|0")
        val rng = Rng(seed)
        val meta = nameParts(track.title, track.artist)
        val seenKeys = HashSet<String>()
        var lastTemplate = ""

        val builtLines = ArrayList<BuiltLine>()
        builtLines += headerLines(meta)

        val units = ArrayList<CompiledUnit>()
        val unitInfos = ArrayList<Unit>()

        prepared.forEachIndexed { index, (line, words) ->
            val isLast = index == prepared.lastIndex
            val gap = if (index > 0) line.timeSec - prepared[index - 1].first.endSec else 99.0
            val key = words.joinToString(" ") { it.id }
            val duplicate = seenKeys.contains(key)
            seenKeys.add(key)
            val adlib = words.all { it.id in ADLIB } ||
                (line.text.trim().startsWith("(") && line.text.trim().endsWith(")"))
            var kind = UnitKind.STATEMENT
            val template: String
            if (isLast) {
                template = "err:Err pun:( err:{\"0..} pun:)"
                kind = UnitKind.ERROR
            } else if (adlib || (duplicate && rng.next() < 0.55)) {
                template = "cm:// _ cmt:{=0..}"
                kind = UnitKind.COMMENT
            } else if (words.size >= 2 && (words[0].id in CTRL_IF || words[0].id in CTRL_WHILE)) {
                template = if (words.size == 2) {
                    "var:{0} pun:. fn:{1} pun:( pun:)"
                } else {
                    "var:{0} pun:. fn:{1} pun:( NL > err:{\"2..} pun:) pun:;"
                }
            } else {
                val pool = STATEMENTS.filter {
                    words.size >= it.minWords && words.size <= it.maxWords && it.template != lastTemplate
                }
                val list = pool.ifEmpty {
                    STATEMENTS.filter { words.size >= it.minWords && words.size <= it.maxWords }
                }
                template = list[(rng.next() * list.size).toInt().coerceIn(0, list.lastIndex)].template
            }
            lastTemplate = template

            val body = expandRust(template, words).map { TemplateLine(1 + it.indent, it.tokens) }
            val startLine = builtLines.size
            body.forEachIndexed { lineIndex, templateLine ->
                val tokens = templateLine.tokens.map { raw ->
                    val squiggle = when {
                        raw.role == "err" && raw.text != "Err" -> true
                        raw.role == "fn" && raw.text.length >= 5 && rng.next() < 0.35 -> true
                        else -> false
                    }
                    val isError = raw.role == "var" && raw.text in RUST_KW
                    BuiltToken(raw.text, roleOf(raw.role), raw.parts, squiggle, isError)
                }
                val ghost = if (lineIndex == body.lastIndex &&
                    (isLast || (kind != UnitKind.COMMENT && gap > 1.2) || rng.next() < 0.28)
                ) {
                    GHOST_HINTS[(index + (rng.next() * GHOST_HINTS.size).toInt()) % GHOST_HINTS.size]
                } else {
                    null
                }
                builtLines += BuiltLine(templateLine.indent, tokens, units.size, ghost)
            }
            units += CompiledUnit(line.timeSec, line.endSec, kind, words, line.givenSec, startLine)
            unitInfos += Unit((line.timeSec * 1000).toLong(), (line.endSec * 1000).toLong(), kind)
        }

        val footerIndex = builtLines.size
        builtLines += BuiltLine(
            indent = 0,
            tokens = listOf(BuiltToken("}", Role.PUN, null, false, false)),
            unit = -2,
            ghost = null
        )

        assignTimings(builtLines, units, unitInfos, footerIndex)

        val lines = builtLines.map { built ->
            val tokens = built.tokens.map { Token(it.text, it.role, it.startMs, it.endMs, it.squiggle, it.isError) }
            Line(
                indent = built.indent,
                tokens = tokens,
                unit = built.unit,
                ghost = built.ghost,
                startMs = tokens.minOfOrNull { it.startMs } ?: 0L,
                endMs = tokens.maxOfOrNull { it.endMs } ?: 0L
            )
        }

        val durationMs = (lines.maxOfOrNull { it.endMs } ?: 0L).coerceAtLeast(
            unitInfos.lastOrNull()?.endMs ?: 0L
        ) + 900L

        return Doc(
            lines = lines,
            units = unitInfos,
            meta = meta,
            durationMs = durationMs,
            firstUnitMs = unitInfos.firstOrNull()?.timeMs ?: 0L,
            providerName = lyrics.providerName
        )
    }

    private fun headerLines(meta: Meta): List<BuiltLine> = listOf(
        BuiltLine(
            0,
            listOf(
                BuiltToken("use", Role.KW, null, false, false),
                BuiltToken(" ", Role.SP, null, false, false),
                BuiltToken("memory::", Role.PUN, null, false, false),
                BuiltToken("{", Role.PUN, null, false, false),
                BuiltToken(meta.typeA, Role.TY, null, false, false),
                BuiltToken(", ", Role.PUN, null, false, false),
                BuiltToken(meta.typeB, Role.TY, null, false, false),
                BuiltToken("};", Role.PUN, null, false, false)
            ),
            -1,
            null
        ),
        BuiltLine(
            0,
            listOf(BuiltToken("// status: forgetting -> failed", Role.CMT, null, false, false)),
            -1,
            null
        ),
        BuiltLine(
            0,
            listOf(
                BuiltToken("async fn", Role.KW, null, false, false),
                BuiltToken(" ", Role.SP, null, false, false),
                BuiltToken(meta.fnName, Role.FN, null, false, false),
                BuiltToken("() -> ", Role.PUN, null, false, false),
                BuiltToken("Result", Role.TY, null, false, false),
                BuiltToken("<(), ", Role.PUN, null, false, false),
                BuiltToken("Memory", Role.TY, null, false, false),
                BuiltToken("> {", Role.PUN, null, false, false)
            ),
            -1,
            null
        )
    )

    private fun assignTimings(
        lines: MutableList<BuiltLine>,
        units: List<CompiledUnit>,
        unitInfos: List<Unit>,
        footerIndex: Int
    ) {
        lines.forEach { line ->
            if (line.unit < 0) {
                line.tokens.forEach {
                    it.startMs = -10_000L
                    it.endMs = -9_000L
                }
            }
        }

        units.forEachIndexed { index, unit ->
            val windows = wordWindows(unit)
            val endLine = units.getOrNull(index + 1)?.startLine ?: footerIndex
            var previous = unit.timeSec + 0.02
            for (lineIndex in unit.startLine until endLine) {
                for (token in lines[lineIndex].tokens) {
                    val parts = token.parts
                    if (parts != null && parts.isNotEmpty()) {
                        val first = windows[parts.first().first]
                        val last = windows[parts.last().first]
                        val start = maxOf(first.first, previous + 0.012)
                        val end = maxOf(start + 0.06, last.second)
                        token.startMs = (start * 1000).toLong()
                        token.endMs = (end * 1000).toLong()
                        previous = end
                    } else {
                        val start = previous + 0.035
                        val end = start + (0.03 * token.text.length).coerceIn(0.05, 0.25)
                        token.startMs = (start * 1000).toLong()
                        token.endMs = (end * 1000).toLong()
                        previous = end
                    }
                }
            }
        }

        val footerStart = (unitInfos.lastOrNull()?.endMs ?: 0L) + 350L
        lines[footerIndex].tokens.forEachIndexed { i, token ->
            token.startMs = footerStart + i * 60L
            token.endMs = token.startMs + 120L
        }
    }

    private fun wordWindows(unit: CompiledUnit): List<Pair<Double, Double>> {
        val n = unit.words.size
        val given = unit.givenSec
        if (given != null && given.size == n) {
            return given.mapIndexed { i, t ->
                t to if (i + 1 < n) maxOf(t + 0.08, given[i + 1]) else minOf(unit.endSec, t + 1.1)
            }
        }
        val weights = unit.words.mapIndexed { i, word ->
            (syllables(word.raw) + 0.07 * word.raw.length) * (if (i == n - 1) 1.4 else 1.0)
        }
        val total = weights.sum().coerceAtLeast(1e-6)
        val syllablesTotal = unit.words.sumOf { syllables(it.raw) }
        val span = (unit.endSec - unit.timeSec - 0.15)
            .coerceIn(0.4, maxOf(1.2, syllablesTotal * 0.55 + 0.6))
        var acc = 0.0
        return weights.map { weight ->
            val a = unit.timeSec + (acc / total) * span
            acc += weight
            a to unit.timeSec + (acc / total) * span
        }
    }

    private fun buildWorkLines(lyrics: LyricsData): List<WorkLine> {
        val cleaned = lyrics.lines.mapNotNull { line ->
            val text = line.text.replace(NOTE_CHARS, "").trim()
            if (text.isEmpty() || (text.startsWith("[") && text.endsWith("]"))) return@mapNotNull null
            text to line
        }
        return cleaned.mapIndexed { index, (text, line) ->
            val time = line.timeMs / 1000.0
            val next = cleaned.getOrNull(index + 1)?.second?.timeMs?.let { it / 1000.0 }
            val stop = next ?: (time + 5.0)
            val end = minOf(stop, time + 9.0, line.endTimeMs?.let { it / 1000.0 } ?: Double.MAX_VALUE)
                .coerceAtLeast(time + 0.6)
            val given = line.words.takeIf { it.isNotEmpty() }?.map { it.timeMs / 1000.0 }
            WorkLine(time, end, text, given)
        }
    }

    private fun prepWords(text: String): List<Word> {
        val out = ArrayList<Word>()
        for (part in text.replace(WORD_DECOR, " ").split(WHITESPACE)) {
            if (part.isEmpty()) continue
            val id = cleanId(part)
            if (id.isEmpty()) continue
            val raw = part
                .replace('\u2019', '\'')
                .replace('`', '\'')
                .replace(EDGE_PUNCT, "")
                .lowercase()
                .ifEmpty { id }
            val safe = if (id.first().isDigit()) "_$id" else id
            out += Word(raw = raw, id = safe, display = safe.replaceFirstChar { it.uppercase() })
        }
        return out
    }

    private fun cleanId(value: String): String {
        val base = Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(DIACRITICS, "")
            .lowercase()
            .filter { it in 'a'..'z' || it in '0'..'9' }
        if (base.isNotEmpty()) return base
        return value.lowercase().filter { Character.isLetterOrDigit(it) }
    }

    private fun expandRust(template: String, words: List<Word>): List<TemplateLine> {
        val n = words.size
        val lines = arrayListOf(TemplateLine(0, arrayListOf()))
        var indent = 0
        fun current() = lines[lines.size - 1]

        for (part in template.split(' ')) {
            if (part.isEmpty()) continue
            when (part) {
                "NL" -> lines += TemplateLine(indent, arrayListOf())
                ">" -> {
                    indent += 1
                    current().indent = indent
                }
                "<" -> {
                    indent -= 1
                    current().indent = indent
                }
                "_" -> current().tokens += RawToken(" ", "sp")
                else -> {
                    val colon = part.indexOf(':')
                    val role = part.substring(0, colon)
                    var body = part.substring(colon + 1)
                    val at = AT_SUFFIX.find(body)
                    if (at != null) body = body.substring(0, at.range.first)
                    val match = PLACEHOLDER.matchEntire(body)
                    if (match == null) {
                        current().tokens += RawToken(body, role)
                        continue
                    }
                    val prefix = match.groupValues[1]
                    val a = match.groupValues[2].toInt()
                    val hasRange = match.groupValues[3] == ".."
                    val bRaw = match.groupValues[4]
                    val capitalize = match.groupValues[5] == "^"
                    val b = when {
                        !hasRange -> a
                        bRaw.isNotEmpty() -> bRaw.toInt()
                        else -> n - 1
                    }
                    if (n == 0 || a > n - 1 || b > n - 1 || b < a) continue
                    val slice = words.subList(a, b + 1)
                    var text: String
                    var parts: List<Pair<Int, Int>>
                    when {
                        prefix == "\"" -> {
                            val pieces = slice.map { it.id }
                            text = "\"${pieces.joinToString("_")}\""
                            parts = pieces.mapIndexed { k, piece ->
                                val extra = (if (k < pieces.size - 1) 1 else 0) +
                                    (if (k == 0) 1 else 0) +
                                    (if (k == pieces.size - 1) 1 else 0)
                                (a + k) to (piece.length + extra)
                            }
                        }
                        prefix == "=" -> {
                            text = slice.joinToString(" ") { it.raw }
                            parts = slice.mapIndexed { k, word ->
                                (a + k) to (word.raw.length + if (k < slice.size - 1) 1 else 0)
                            }
                        }
                        a == b -> {
                            text = if (capitalize) slice[0].display else slice[0].id
                            parts = listOf(a to text.length)
                        }
                        else -> {
                            val pieces = slice.map { it.id }
                            text = pieces.joinToString("_")
                            parts = pieces.mapIndexed { k, piece ->
                                (a + k) to (piece.length + if (k < pieces.size - 1) 1 else 0)
                            }
                        }
                    }
                    current().tokens += RawToken(text, role, parts)
                }
            }
        }
        return lines
    }

    private fun nameParts(track: String, artist: String): Meta {
        val trackWords = prepWords(track).take(4)
        val artistWords = prepWords(artist).take(2)
        val slug = if (trackWords.isEmpty()) "about_you" else trackWords.joinToString("_") { it.id }
        val artistSlug = if (artistWords.isEmpty()) "memories" else artistWords.joinToString("") { it.id }
        return Meta(
            fnName = slug,
            fileName = "$slug.rs",
            artistSlug = artistSlug,
            typeA = trackWords.getOrNull(0)?.display ?: "Memory",
            typeB = trackWords.getOrNull(1)?.display ?: "Echo"
        )
    }

    private fun syllables(value: String): Int =
        Regex("[aeiouy]+").findAll(value).count().coerceAtLeast(1)

    private fun hashStr(value: String): Int {
        var hash = 2166136261L.toInt()
        for (ch in value) {
            hash = (hash xor ch.code) * 16777619
        }
        return hash
    }

    private fun roleOf(role: String): Role = when (role) {
        "kw" -> Role.KW
        "ty" -> Role.TY
        "fn" -> Role.FN
        "var" -> Role.VAR
        "str" -> Role.STR
        "err" -> Role.ERR
        "cm" -> Role.CM
        "cmt" -> Role.CMT
        "sp" -> Role.SP
        else -> Role.PUN
    }
}
