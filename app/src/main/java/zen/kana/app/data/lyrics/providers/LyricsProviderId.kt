package zen.kana.app.data.lyrics.providers

/**
 * Unique stable identifier for a lyrics provider. Persisted in Settings, so
 * never rename an entry — only add new ones.
 */
enum class LyricsProviderId(val key: String, val displayName: String) {
    LRCRED("lrc_red", "LRCRed"),
    LRCLIB("lrclib", "LRCLib"),
    KUGOU("kugou", "KuGou"),
    BINILYRICS("bini_lyrics", "BiniLyrics"),
    UNISON("unison", "Unison"),
    SIMPMUSIC("simpmusic", "SimpMusic"),
    LYRICSPLUS("lyrics_plus", "LyricsPlus"),
    PAXSENIX("paxsenix", "Paxsenix"),
    ZEMER("zemer", "Zemer"),
    YTMUSIC("yt_music", "YouTube Music"),
    YT_SUBTITLE("yt_subtitle", "YouTube Subtitle");

    companion object {
        fun fromKey(key: String): LyricsProviderId? = entries.firstOrNull { it.key == key }

        /**
         * Default priority order used in AUTO mode when the user has not
         * customized it. Word-timed providers come first so lyrics follow the
         * vocal with per-word precision; plain providers fall to the end.
         */
        fun defaultOrder(): List<LyricsProviderId> = listOf(
            LYRICSPLUS,   // word-timed (syllabus)
            LRCRED,       // TTML line-timed
            LRCLIB,       // synced LRC
            KUGOU,        // synced LRC
            BINILYRICS,   // TTML / plain
            UNISON,       // TTML / plain
            SIMPMUSIC,    // synced
            PAXSENIX,     // TTML
            ZEMER,        // synced
            YTMUSIC,      // plain
            YT_SUBTITLE   // plain
        )
    }
}

/** How the provider chain is selected. */
enum class LyricsSelectionMode {
    /** Walk providers by priority order until one returns a usable result. */
    AUTO,

    /** Only the single selected provider is used. No silent provider switching. */
    MANUAL
}
