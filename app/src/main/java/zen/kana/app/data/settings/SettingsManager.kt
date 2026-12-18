package zen.kana.app.data.settings

import android.app.LocaleManager
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes
import zen.kana.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import zen.kana.app.data.lyrics.providers.LyricsProviderId
import zen.kana.app.data.lyrics.providers.LyricsSelectionMode
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

enum class ThemeMode {
    SYSTEM, DARK, LIGHT
}

/**
 * Warna aksen antarmuka (elemen "biru" seperti tombol, ikon, dan highlight).
 * Setiap opsi punya varian terang/gelap agar tetap terbaca di kedua tema.
 */
enum class AccentColor(
    val displayName: String,
    val darkColor: Long,
    val lightColor: Long
) {
    BLUE("Biru", 0xFF0A84FF, 0xFF0A84FF),
    LIGHT_BLUE("Biru Muda", 0xFF64D2FF, 0xFF0071A4),
    PURPLE("Ungu", 0xFFBF5AF2, 0xFF9B30D9),
    WHITE("Putih", 0xFFFFFFFF, 0xFF1C1C1E),
    GRAY("Abu-abu", 0xFF8E8E93, 0xFF6E6E73),
    RED("Merah", 0xFFFF453A, 0xFFD70015),
    PINK("Pink", 0xFFFF375F, 0xFFD7004C),
    ORANGE("Oranye", 0xFFFF9F0A, 0xFFC76A00),
    YELLOW("Kuning", 0xFFFFD60A, 0xFF9A7B00),
    GREEN("Hijau", 0xFF30D158, 0xFF00875A)
}

/** Gaya antarmuka: monokrom Kuro asli, atau Liquid Glass modern. */
enum class InterfaceStyle(val displayName: String) {
    KURO("Kuro Original"),
    LIQUID_GLASS("Liquid Glass")
}

enum class AppLanguage(val code: String, val displayName: String, val hlCode: String, val glCode: String) {
    SYSTEM("", "System Default", "", ""),
    INDONESIAN("in", "Bahasa Indonesia", "id", "ID"),
    ENGLISH("en", "English", "en", "US"),
    JAPANESE("ja", "日本語 (Japanese)", "ja", "JP"),
    KOREAN("ko", "한국어 (Korean)", "ko", "KR"),
    CHINESE("zh", "中文 (Chinese)", "zh-CN", "SG"),
    SPANISH("es", "Español (Spanish)", "es", "ES"),
    FRENCH("fr", "Français (French)", "fr", "FR"),
    GERMAN("de", "Deutsch (German)", "de", "DE"),
    PORTUGUESE("pt", "Português (Portuguese)", "pt", "BR"),
    RUSSIAN("ru", "Русский (Russian)", "ru", "RU"),
    ARABIC("ar", "العربية (Arabic)", "ar", "SA")
}

enum class LyricsLanguage(val deeplCode: String, val googleCode: String, val displayName: String) {
    INDONESIAN("id", "id", "Bahasa Indonesia"),
    ENGLISH("en", "en", "English"),
    JAPANESE("ja", "ja", "日本語 (Japanese)"),
    KOREAN("ko", "ko", "한국어 (Korean)"),
    CHINESE("zh", "zh-CN", "中文 (Chinese)"),
    SPANISH("es", "es", "Español (Spanish)"),
    FRENCH("fr", "fr", "Français (French)"),
    GERMAN("de", "de", "Deutsch (German)"),
    PORTUGUESE("pt", "pt", "Português (Portuguese)"),
    RUSSIAN("ru", "ru", "Русский (Russian)"),
    ARABIC("ar", "ar", "العربية (Arabic)"),
    TURKISH("tr", "tr", "Türkçe (Turkish)"),
    ITALIAN("it", "it", "Italiano (Italian)"),
    DUTCH("nl", "nl", "Nederlands (Dutch)"),
    POLISH("pl", "pl", "Polski (Polish)"),
    SWEDISH("sv", "sv", "Svenska (Swedish)"),
    UKRAINIAN("uk", "uk", "Українська (Ukrainian)"),
    VIETNAMESE("vi", "vi", "Tiếng Việt (Vietnamese)"),
    THAI("th", "th", "ไทย (Thai)")
}

enum class AudioQuality(
    val title: String,
    val description: String,
    @StringRes val titleRes: Int,
    @StringRes val descRes: Int
) {
    HIGH(
        "High Quality (Opus 160 / M4A 256 kbps)",
        "Crisp sound, best audio fidelity",
        R.string.settings_quality_high_title,
        R.string.settings_quality_high_desc
    ),
    MEDIUM(
        "Normal Quality (128 kbps)",
        "Balanced speed & data usage",
        R.string.settings_quality_med_title,
        R.string.settings_quality_med_desc
    ),
    LOW(
        "Data Saver (48 - 70 kbps)",
        "Fastest buffer, minimal data usage",
        R.string.settings_quality_low_title,
        R.string.settings_quality_low_desc
    )
}

enum class AudioSubQuality(
    val parent: AudioQuality,
    val badge: String,
    val subtitleId: String,
    val subtitleEn: String,
    val targetBitrate: Int,
    val preferOpus: Boolean
) {
    HIGH_OPUS_160(
        AudioQuality.HIGH,
        "WebM Opus • ~160 kbps",
        "Kualitas tertinggi YouTube Music (setara 256 kbps AAC)",
        "Highest YouTube Music clarity (itag 251 / 774)",
        160,
        true
    ),
    HIGH_M4A_256(
        AudioQuality.HIGH,
        "M4A AAC • 128–256 kbps",
        "Hardware decoder ramah TWS & hemat baterai (itag 141 / 140)",
        "Hardware decoder friendly & low battery usage (itag 141 / 140)",
        256,
        false
    ),
    MED_M4A_128(
        AudioQuality.MEDIUM,
        "M4A AAC • 128 kbps",
        "Standar seimbang & kompatibilitas tinggi (itag 140)",
        "Balanced standard AAC stream (itag 140)",
        128,
        false
    ),
    MED_OPUS_128(
        AudioQuality.MEDIUM,
        "WebM Opus • ~128 kbps",
        "Karakter vokal & separasi instrumen lebih tajam",
        "Crisp vocal & instrument separation",
        128,
        true
    ),
    LOW_OPUS_70(
        AudioQuality.LOW,
        "WebM Opus • ~70 kbps",
        "Hemat kuota dengan suara tetap jernih (itag 250)",
        "Data saver with clean vocals (itag 250)",
        70,
        true
    ),
    LOW_OPUS_50(
        AudioQuality.LOW,
        "WebM Opus • ~50 kbps",
        "Ultra hemat kuota (itag 249)",
        "Ultra data saver (itag 249)",
        50,
        true
    ),
    LOW_M4A_48(
        AudioQuality.LOW,
        "M4A HE-AAC • ~48 kbps",
        "Buffer paling cepat di sinyal lemah (itag 139)",
        "Fastest buffer on weak mobile signal (itag 139)",
        48,
        false
    );

    companion object {
        fun optionsFor(quality: AudioQuality): List<AudioSubQuality> =
            values().filter { it.parent == quality }

        fun defaultFor(quality: AudioQuality): AudioSubQuality = when (quality) {
            AudioQuality.HIGH -> HIGH_OPUS_160
            AudioQuality.MEDIUM -> MED_M4A_128
            AudioQuality.LOW -> LOW_OPUS_70
        }
    }
}

class SettingsManager private constructor(private val context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(loadThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _accentColor = MutableStateFlow(loadAccentColor())
    val accentColor: StateFlow<AccentColor> = _accentColor.asStateFlow()

    fun setAccentColor(accent: AccentColor) {
        _accentColor.value = accent
        prefs.edit().putString(KEY_ACCENT_COLOR, accent.name).apply()
    }

    private fun loadAccentColor(): AccentColor {
        val name = prefs.getString(KEY_ACCENT_COLOR, AccentColor.BLUE.name) ?: AccentColor.BLUE.name
        return try { AccentColor.valueOf(name) } catch (_: Exception) { AccentColor.BLUE }
    }

    private val _interfaceStyle = MutableStateFlow(loadInterfaceStyle())
    val interfaceStyle: StateFlow<InterfaceStyle> = _interfaceStyle.asStateFlow()

    fun setInterfaceStyle(style: InterfaceStyle) {
        _interfaceStyle.value = style
        prefs.edit().putString(KEY_INTERFACE_STYLE, style.name).apply()
    }

    private fun loadInterfaceStyle(): InterfaceStyle {
        val name = prefs.getString(KEY_INTERFACE_STYLE, InterfaceStyle.LIQUID_GLASS.name) ?: InterfaceStyle.LIQUID_GLASS.name
        return try { InterfaceStyle.valueOf(name) } catch (_: Exception) { InterfaceStyle.LIQUID_GLASS }
    }

    private val _language = MutableStateFlow(loadLanguage())
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val _lyricsLanguage = MutableStateFlow(loadLyricsLanguage())
    val lyricsLanguage: StateFlow<LyricsLanguage> = _lyricsLanguage.asStateFlow()

    private val _audioQuality = MutableStateFlow(loadAudioQuality())
    val audioQuality: StateFlow<AudioQuality> = _audioQuality.asStateFlow()

    private val _audioSubQuality = MutableStateFlow(loadAudioSubQuality())
    val audioSubQuality: StateFlow<AudioSubQuality> = _audioSubQuality.asStateFlow()

    private val _autoTranslate = MutableStateFlow(prefs.getBoolean(KEY_AUTO_TRANSLATE, true))
    val autoTranslate: StateFlow<Boolean> = _autoTranslate.asStateFlow()

    private val _showStreamInfo = MutableStateFlow(prefs.getBoolean(KEY_SHOW_STREAM_INFO, true))
    val showStreamInfo: StateFlow<Boolean> = _showStreamInfo.asStateFlow()

    private val _islandEnabled = MutableStateFlow(prefs.getBoolean(KEY_ISLAND_ENABLED, true))
    val islandEnabled: StateFlow<Boolean> = _islandEnabled.asStateFlow()

    private val _islandOverlayEnabled = MutableStateFlow(prefs.getBoolean(KEY_ISLAND_OVERLAY_ENABLED, true))
    val islandOverlayEnabled: StateFlow<Boolean> = _islandOverlayEnabled.asStateFlow()

    private val _islandMode = MutableStateFlow(prefs.getString(KEY_ISLAND_MODE, "player") ?: "player")
    val islandMode: StateFlow<String> = _islandMode.asStateFlow()

    /* Offset lirik (ms). Diadaptasi dari Auvalys: offset disimpan PER-LAGU
       (lyrics.offsetMs di DB Auvalys), default 0, digeser live lalu tersimpan.
       Positif = lirik maju. */
    private val _lyricsOffsetMs = MutableStateFlow(prefs.getInt(KEY_LYRICS_OFFSET_MS, 0))
    val lyricsOffsetMs: StateFlow<Int> = _lyricsOffsetMs.asStateFlow()
    fun setLyricsOffsetMs(offsetMs: Int) {
        val clamped = offsetMs.coerceIn(-15000, 15000)
        _lyricsOffsetMs.value = clamped
        prefs.edit().putInt(KEY_LYRICS_OFFSET_MS, clamped).apply()
    }

    /* ── Offset lirik per-lagu (gaya Auvalys) ── */
    fun getTrackLyricsOffset(trackId: String): Int =
        prefs.getInt("lyrics_offset_track_$trackId", 0)

    fun setTrackLyricsOffset(trackId: String, offsetMs: Int) {
        val clamped = offsetMs.coerceIn(-15000, 15000)
        prefs.edit().putInt("lyrics_offset_track_$trackId", clamped).apply()
    }

    private val _downloadTreeUri = MutableStateFlow(prefs.getString(KEY_DOWNLOAD_TREE_URI, null))
    val downloadTreeUri: StateFlow<String?> = _downloadTreeUri.asStateFlow()

    private val _downloadSubQuality = MutableStateFlow(loadDownloadSubQuality())
    val downloadSubQuality: StateFlow<AudioSubQuality> = _downloadSubQuality.asStateFlow()

    private val _lyricsSelectionMode = MutableStateFlow(loadLyricsSelectionMode())
    val lyricsSelectionMode: StateFlow<LyricsSelectionMode> = _lyricsSelectionMode.asStateFlow()

    private val _lyricsManualProvider = MutableStateFlow(loadLyricsManualProvider())
    val lyricsManualProvider: StateFlow<LyricsProviderId?> = _lyricsManualProvider.asStateFlow()

    private val _lyricsAutoOrder = MutableStateFlow(loadLyricsAutoOrder())
    val lyricsAutoOrder: StateFlow<List<LyricsProviderId>> = _lyricsAutoOrder.asStateFlow()

    private val _lyricsProviderEnabled = MutableStateFlow(loadLyricsProviderEnabled())
    val lyricsProviderEnabled: StateFlow<Map<LyricsProviderId, Boolean>> = _lyricsProviderEnabled.asStateFlow()

    fun setLyricsSelectionMode(mode: LyricsSelectionMode) {
        _lyricsSelectionMode.value = mode
        prefs.edit().putString(KEY_LYRICS_SELECTION_MODE, mode.name).apply()
    }

    fun setLyricsManualProvider(id: LyricsProviderId?) {
        _lyricsManualProvider.value = id
        prefs.edit().putString(KEY_LYRICS_MANUAL_PROVIDER, id?.key).apply()
    }

    fun setLyricsAutoOrder(order: List<LyricsProviderId>) {
        _lyricsAutoOrder.value = order
        prefs.edit().putString(KEY_LYRICS_AUTO_ORDER, order.joinToString(",") { it.key }).apply()
    }

    fun setLyricsProviderEnabled(id: LyricsProviderId, enabled: Boolean) {
        val next = _lyricsProviderEnabled.value.toMutableMap()
        next[id] = enabled
        _lyricsProviderEnabled.value = next
        prefs.edit().putString(KEY_LYRICS_PROVIDER_ENABLED, next.entries.joinToString(",") { "${it.key.key}:${if (it.value) "1" else "0"}" }).apply()
    }

    fun moveLyricsProviderUp(id: LyricsProviderId) {
        val order = _lyricsAutoOrder.value.toMutableList()
        val idx = order.indexOfFirst { it == id }
        if (idx > 0) {
            order.removeAt(idx)
            order.add(idx - 1, id)
            setLyricsAutoOrder(order)
        }
    }

    fun moveLyricsProviderDown(id: LyricsProviderId) {
        val order = _lyricsAutoOrder.value.toMutableList()
        val idx = order.indexOfFirst { it == id }
        if (idx in 0 until order.size - 1) {
            order.removeAt(idx)
            order.add(idx + 1, id)
            setLyricsAutoOrder(order)
        }
    }

    fun resetLyricsProviderOrder() {
        setLyricsAutoOrder(LyricsProviderId.defaultOrder())
    }

    private fun loadLyricsSelectionMode(): LyricsSelectionMode {
        val name = prefs.getString(KEY_LYRICS_SELECTION_MODE, LyricsSelectionMode.AUTO.name) ?: LyricsSelectionMode.AUTO.name
        return try { LyricsSelectionMode.valueOf(name) } catch (_: Exception) { LyricsSelectionMode.AUTO }
    }

    private fun loadLyricsManualProvider(): LyricsProviderId? {
        val key = prefs.getString(KEY_LYRICS_MANUAL_PROVIDER, null) ?: return null
        return LyricsProviderId.fromKey(key)
    }

    private fun loadLyricsAutoOrder(): List<LyricsProviderId> {
        val raw = prefs.getString(KEY_LYRICS_AUTO_ORDER, null) ?: return LyricsProviderId.defaultOrder()
        val parsed = raw.split(",").mapNotNull { LyricsProviderId.fromKey(it.trim()) }
        val missing = LyricsProviderId.defaultOrder().filter { def -> parsed.none { it.key == def.key } }
        return parsed + missing
    }

    private fun loadLyricsProviderEnabled(): Map<LyricsProviderId, Boolean> {
        val raw = prefs.getString(KEY_LYRICS_PROVIDER_ENABLED, null)
        val map = mutableMapOf<LyricsProviderId, Boolean>()
        if (raw != null) {
            for (entry in raw.split(",")) {
                val parts = entry.split(":")
                if (parts.size == 2) {
                    val id = LyricsProviderId.fromKey(parts[0].trim())
                    if (id != null) map[id] = parts[1].trim() == "1"
                }
            }
        }
        for (def in LyricsProviderId.defaultOrder()) if (!map.containsKey(def)) map[def] = true
        return map
    }

    private fun loadDownloadSubQuality(): AudioSubQuality {
        val name = prefs.getString(KEY_DOWNLOAD_SUB_QUALITY, AudioSubQuality.HIGH_M4A_256.name) ?: AudioSubQuality.HIGH_M4A_256.name
        return try {
            AudioSubQuality.valueOf(name)
        } catch (_: Exception) {
            AudioSubQuality.HIGH_M4A_256
        }
    }

    fun setDownloadTreeUri(uri: String?) {
        _downloadTreeUri.value = uri
        prefs.edit().putString(KEY_DOWNLOAD_TREE_URI, uri).apply()
    }

    fun setDownloadSubQuality(subQuality: AudioSubQuality) {
        _downloadSubQuality.value = subQuality
        prefs.edit().putString(KEY_DOWNLOAD_SUB_QUALITY, subQuality.name).apply()
    }

    private fun loadThemeMode(): ThemeMode {
        val name = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name
        return try {
            ThemeMode.valueOf(name)
        } catch (_: Exception) {
            ThemeMode.SYSTEM
        }
    }

    private fun loadLanguage(): AppLanguage {
        val code = prefs.getString(KEY_LANGUAGE, "") ?: ""
        if (code == "id") return AppLanguage.INDONESIAN
        return AppLanguage.values().firstOrNull { it.code == code } ?: AppLanguage.SYSTEM
    }

    private fun loadLyricsLanguage(): LyricsLanguage {
        val code = prefs.getString(KEY_LYRICS_LANGUAGE, "id") ?: "id"
        return LyricsLanguage.values().firstOrNull { it.deeplCode.equals(code, ignoreCase = true) }
            ?: LyricsLanguage.INDONESIAN
    }

    private fun loadAudioQuality(): AudioQuality {
        val name = prefs.getString(KEY_AUDIO_QUALITY, AudioQuality.HIGH.name) ?: AudioQuality.HIGH.name
        return try {
            AudioQuality.valueOf(name)
        } catch (_: Exception) {
            AudioQuality.HIGH
        }
    }

    private fun loadAudioSubQuality(): AudioSubQuality {
        /* Read the quality once: loadAudioQuality() is also invoked for _audioQuality*/
        /* in the constructor; reading it again here was a double prefs round-trip.*/
        val q = _audioQuality.value
        val defaultSub = AudioSubQuality.defaultFor(q)
        val name = prefs.getString(KEY_AUDIO_SUB_QUALITY, defaultSub.name) ?: defaultSub.name
        return try {
            val parsed = AudioSubQuality.valueOf(name)
            if (parsed.parent == q) parsed else defaultSub
        } catch (_: Exception) {
            defaultSub
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    fun setLanguage(lang: AppLanguage) {
        _language.value = lang
        prefs.edit().putString(KEY_LANGUAGE, lang.code).commit()
        try {
            val locale = resolveEffectiveLocale(lang)
            Locale.setDefault(locale)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val localeManager = context.getSystemService(LocaleManager::class.java)
                if (lang.code.isEmpty()) {
                    localeManager?.applicationLocales = LocaleList.getEmptyLocaleList()
                } else {
                    val tag = if (lang.code == "in") "id" else lang.code
                    localeManager?.applicationLocales = LocaleList.forLanguageTags(tag)
                }
            }
        } catch (_: Throwable) {}
    }

    fun setLyricsLanguage(lang: LyricsLanguage) {
        _lyricsLanguage.value = lang
        prefs.edit().putString(KEY_LYRICS_LANGUAGE, lang.deeplCode).apply()
    }

    fun setAudioQuality(quality: AudioQuality) {
        _audioQuality.value = quality
        val nextSub = if (_audioSubQuality.value.parent == quality) {
            _audioSubQuality.value
        } else {
            AudioSubQuality.defaultFor(quality)
        }
        _audioSubQuality.value = nextSub
        prefs.edit()
            .putString(KEY_AUDIO_QUALITY, quality.name)
            .putString(KEY_AUDIO_SUB_QUALITY, nextSub.name)
            .apply()
    }

    fun setAudioSubQuality(subQuality: AudioSubQuality) {
        _audioQuality.value = subQuality.parent
        _audioSubQuality.value = subQuality
        prefs.edit()
            .putString(KEY_AUDIO_QUALITY, subQuality.parent.name)
            .putString(KEY_AUDIO_SUB_QUALITY, subQuality.name)
            .apply()
    }

    fun setAutoTranslate(enabled: Boolean) {
        _autoTranslate.value = enabled
        prefs.edit().putBoolean(KEY_AUTO_TRANSLATE, enabled).apply()
    }

    fun setShowStreamInfo(enabled: Boolean) {
        _showStreamInfo.value = enabled
        prefs.edit().putBoolean(KEY_SHOW_STREAM_INFO, enabled).apply()
    }

    fun setIslandEnabled(enabled: Boolean) {
        _islandEnabled.value = enabled
        prefs.edit().putBoolean(KEY_ISLAND_ENABLED, enabled).apply()
    }

    fun setIslandOverlayEnabled(enabled: Boolean) {
        _islandOverlayEnabled.value = enabled
        prefs.edit().putBoolean(KEY_ISLAND_OVERLAY_ENABLED, enabled).apply()
    }

    fun setIslandMode(mode: String) {
        _islandMode.value = mode
        prefs.edit().putString(KEY_ISLAND_MODE, mode).apply()
    }

    fun resolveEffectiveLocale(lang: AppLanguage = _language.value): Locale {
        if (lang == AppLanguage.SYSTEM || lang.code.isEmpty()) {
            val locales = android.content.res.Resources.getSystem().configuration.locales
            val sysLoc = if (!locales.isEmpty) locales.get(0) else null
            return sysLoc ?: Locale.getDefault()
        }
        return if (lang.code == "in" || lang.code == "id") {
            Locale("in", "ID")
        } else {
            Locale(lang.code)
        }
    }

    fun createLocalizedContext(base: Context, lang: AppLanguage = _language.value): Context {
        return try {
            val locale = resolveEffectiveLocale(lang)
            val config = Configuration(base.resources.configuration)
            config.setLocale(locale)
            base.createConfigurationContext(config)
        } catch (_: Throwable) {
            base
        }
    }

    fun getLocalizedString(@StringRes resId: Int, vararg formatArgs: Any): String {
        val localizedCtx = createLocalizedContext(context)
        return try {
            if (formatArgs.isEmpty()) {
                localizedCtx.getString(resId)
            } else {
                localizedCtx.getString(resId, *formatArgs)
            }
        } catch (_: Throwable) {
            context.getString(resId)
        }
    }

    fun getEffectiveHlAndGl(): Pair<String, String> {
        val lang = _language.value
        if (lang != AppLanguage.SYSTEM && lang.hlCode.isNotEmpty()) {
            return Pair(lang.hlCode, lang.glCode)
        }
        val sys = resolveEffectiveLocale(AppLanguage.SYSTEM)
        val l = sys.language.lowercase()
        return when (l) {
            "in", "id" -> Pair("id", "ID")
            "ja" -> Pair("ja", "JP")
            "ko" -> Pair("ko", "KR")
            "zh" -> Pair("zh-CN", "SG")
            "es" -> Pair("es", "ES")
            "fr" -> Pair("fr", "FR")
            "de" -> Pair("de", "DE")
            "pt" -> Pair("pt", "BR")
            "ru" -> Pair("ru", "RU")
            "ar" -> Pair("ar", "SA")
            else -> Pair("en", "US")
        }
    }

    fun getCacheSizeBytes(): Long {
        var total = 0L
        try {
            val cacheDirs = listOf(
                File(context.cacheDir, "lyrics_cache_v8"),
                File(context.cacheDir, "lyrics_cache_v7"),
                File(context.cacheDir, "lyrics_cache_v6"),
                File(context.cacheDir, "lyrics_cache_v5"),
                File(context.cacheDir, "lyrics_cache_v4"),
                File(context.cacheDir, "lyrics_cache_v3"),
                File(context.cacheDir, "lyrics_cache_v2"),
                File(context.cacheDir, "lyrics_cache"),
                File(context.cacheDir, "http_cache"),
                File(context.cacheDir, "image_cache")
            )
            cacheDirs.forEach { dir ->
                if (dir.exists()) {
                    total += calculateDirSize(dir)
                }
            }
        } catch (_: Exception) {}
        return total
    }

    private fun calculateDirSize(dir: File): Long {
        var bytes = 0L
        dir.listFiles()?.forEach { file ->
            bytes += if (file.isDirectory) calculateDirSize(file) else file.length()
        }
        return bytes
    }

    suspend fun getFormattedCacheSizeAsync(): String = withContext(Dispatchers.IO) {
        val bytes = getCacheSizeBytes()
        if (bytes <= 0) return@withContext "0.0 MB"
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        String.format("%.1f MB", mb)
    }

    fun getFormattedCacheSize(): String {
        val bytes = getCacheSizeBytes()
        if (bytes <= 0) return "0.0 MB"
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return String.format("%.1f MB", mb)
    }

    suspend fun clearCacheAsync(): Boolean = withContext(Dispatchers.IO) {
        try {
            val cacheDirs = listOf(
                File(context.cacheDir, "lyrics_cache_v8"),
                File(context.cacheDir, "lyrics_cache_v7"),
                File(context.cacheDir, "lyrics_cache_v6"),
                File(context.cacheDir, "lyrics_cache_v5"),
                File(context.cacheDir, "lyrics_cache_v4"),
                File(context.cacheDir, "lyrics_cache_v3"),
                File(context.cacheDir, "lyrics_cache_v2"),
                File(context.cacheDir, "lyrics_cache")
            )
            cacheDirs.forEach { dir ->
                if (dir.exists()) {
                    dir.listFiles()?.forEach { file ->
                        if (file.name != "journal" && !file.name.endsWith(".lock")) {
                            file.deleteRecursively()
                        }
                    }
                }
            }
            runCatching {
                val loader = coil.Coil.imageLoader(context)
                loader.memoryCache?.clear()
                loader.diskCache?.clear()
            }
            runCatching {
                zen.kana.app.data.remote.KanaDownloader.getInstance().clearHttpCache()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun clearCache(): Boolean {
        /* Synchronous variant kept for compatibility. Prefer clearCacheAsync() from*/
        /* callers: this performs disk I/O (listFiles/deleteRecursively) and Coil cache*/
        /* clearing and should not run on the main thread.*/
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            android.util.Log.w("SettingsManager", "clearCache() called on main thread; prefer clearCacheAsync()")
        }
        return try {
            val cacheDirs = listOf(
                File(context.cacheDir, "lyrics_cache_v8"),
                File(context.cacheDir, "lyrics_cache_v7"),
                File(context.cacheDir, "lyrics_cache_v6"),
                File(context.cacheDir, "lyrics_cache_v5"),
                File(context.cacheDir, "lyrics_cache_v4"),
                File(context.cacheDir, "lyrics_cache_v3"),
                File(context.cacheDir, "lyrics_cache_v2"),
                File(context.cacheDir, "lyrics_cache")
            )
            cacheDirs.forEach { dir ->
                if (dir.exists()) {
                    dir.listFiles()?.forEach { file ->
                        if (file.name != "journal" && !file.name.endsWith(".lock")) {
                            file.deleteRecursively()
                        }
                    }
                }
            }
            runCatching {
                val loader = coil.Coil.imageLoader(context)
                loader.memoryCache?.clear()
                loader.diskCache?.clear()
            }
            runCatching {
                zen.kana.app.data.remote.KanaDownloader.getInstance().clearHttpCache()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        private const val PREF_NAME = "kana_settings"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_ACCENT_COLOR = "accent_color"
        private const val KEY_INTERFACE_STYLE = "interface_style"
        private const val KEY_LANGUAGE = "app_language"
        private const val KEY_LYRICS_LANGUAGE = "lyrics_target_language"
        private const val KEY_AUDIO_QUALITY = "audio_quality"
        private const val KEY_AUDIO_SUB_QUALITY = "audio_sub_quality"
        private const val KEY_AUTO_TRANSLATE = "lyrics_auto_translate"
        private const val KEY_SHOW_STREAM_INFO = "show_stream_info"
        private const val KEY_ISLAND_ENABLED = "island_enabled"
        private const val KEY_ISLAND_OVERLAY_ENABLED = "island_overlay_enabled"
        private const val KEY_ISLAND_MODE = "island_mode"
        private const val KEY_DOWNLOAD_TREE_URI = "download_tree_uri"
        private const val KEY_DOWNLOAD_SUB_QUALITY = "download_sub_quality"
        private const val KEY_LYRICS_SELECTION_MODE = "lyrics_selection_mode"
        private const val KEY_LYRICS_MANUAL_PROVIDER = "lyrics_manual_provider"
        private const val KEY_LYRICS_AUTO_ORDER = "lyrics_auto_order"
        private const val KEY_LYRICS_PROVIDER_ENABLED = "lyrics_provider_enabled"
        private const val KEY_LYRICS_OFFSET_MS = "lyrics_offset_ms"
        /** Koreksi default: lirik maju 3 detik (sumber lirik umumnya telat ~3s). */
        private const val DEFAULT_LYRICS_OFFSET_MS = 3000

        @Volatile
        private var instance: SettingsManager? = null

        fun init(context: Context): SettingsManager {
            return instance ?: synchronized(this) {
                val safeCtx = context.applicationContext ?: context
                instance ?: SettingsManager(safeCtx).also { instance = it }
            }
        }

        fun getInstance(): SettingsManager {
            return checkNotNull(instance) { "SettingsManager must be initialized before use" }
        }
    }
}
