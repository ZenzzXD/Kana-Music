package zen.kana.app.data.audio

import android.content.Context

/**
 * Persistensi pengaturan equalizer supaya tetap berlaku setelah service
 * dibuat ulang (effect audio hanya hidup selama sesi audio aktif).
 */
object EqualizerSettings {
    private const val PREFS = "kana_equalizer"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LEVELS = "band_levels"
    private const val KEY_BASS = "bass_boost"
    private const val KEY_VIRTUALIZER = "virtualizer"
    private const val KEY_PRESET = "preset"

    data class State(
        val enabled: Boolean,
        val levels: List<Int>,
        val bassBoost: Int,
        val virtualizer: Int,
        val preset: String
    )

    fun load(context: Context): State {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_LEVELS, "") ?: ""
        return State(
            enabled = prefs.getBoolean(KEY_ENABLED, true),
            levels = raw.split(',').mapNotNull { it.trim().toIntOrNull() },
            bassBoost = prefs.getInt(KEY_BASS, 0),
            virtualizer = prefs.getInt(KEY_VIRTUALIZER, 0),
            preset = prefs.getString(KEY_PRESET, "Flat") ?: "Flat"
        )
    }

    fun save(context: Context, state: State) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, state.enabled)
            .putString(KEY_LEVELS, state.levels.joinToString(","))
            .putInt(KEY_BASS, state.bassBoost)
            .putInt(KEY_VIRTUALIZER, state.virtualizer)
            .putString(KEY_PRESET, state.preset)
            .apply()
    }

    fun applyTo(engine: EqualizerEngine, context: Context) {
        val state = load(context)
        runCatching {
            engine.setEnabled(state.enabled)
            val count = minOf(state.levels.size, engine.bandCount)
            for (i in 0 until count) engine.setBandLevel(i, state.levels[i])
            engine.setBassBoost(state.bassBoost)
            engine.setVirtualizer(state.virtualizer)
        }
    }
}
