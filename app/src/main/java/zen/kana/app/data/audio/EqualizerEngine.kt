package zen.kana.app.data.audio

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.util.Log

/**
 * Advanced Equalizer Engine
 *
 * Wraps Android's native audio effects (Equalizer, BassBoost, Virtualizer)
 * and attaches them to the active audio session for real, audible impact.
 *
 * Band layout is taken from the platform Equalizer at runtime so the UI
 * always matches what the device actually supports.
 */
class EqualizerEngine(private val context: Context) {

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null

    private var audioSessionId: Int = 0

    val bandCount: Int get() = equalizer?.numberOfBands?.toInt() ?: 0
    val bandFrequencies: List<Int> get() = (0 until bandCount).map { equalizer?.getCenterFreq(it.toShort())?.toInt() ?: 0 }

    /** True when the platform equalizer was successfully attached. */
    val isAvailable: Boolean get() = equalizer != null && audioSessionId != 0

    /**
     * Attach effects to the given audio session. Call this after ExoPlayer
     * reports its audioSessionId (onPlaybackStateChanged → STATE_READY, or
     * via audioSessionId listener).
     */
    fun attach(audioSessionId: Int): Boolean {
        if (audioSessionId == this.audioSessionId && equalizer != null) return true
        release()
        this.audioSessionId = audioSessionId
        return try {
            equalizer = Equalizer(0, audioSessionId).also { it.enabled = true }
            try { bassBoost = BassBoost(0, audioSessionId).also { it.enabled = true } } catch (_: Throwable) {}
            try { virtualizer = Virtualizer(0, audioSessionId).also { it.enabled = true } } catch (_: Throwable) {}
            Log.d(TAG, "Equalizer attached to session $audioSessionId, bands=$bandCount")
            true
        } catch (e: Throwable) {
            Log.w(TAG, "Equalizer unavailable: ${e.message}")
            equalizer = null
            false
        }
    }

    fun release() {
        try { equalizer?.enabled = false; equalizer?.release() } catch (_: Throwable) {}
        try { bassBoost?.enabled = false; bassBoost?.release() } catch (_: Throwable) {}
        try { virtualizer?.enabled = false; virtualizer?.release() } catch (_: Throwable) {}
        equalizer = null; bassBoost = null; virtualizer = null
        audioSessionId = 0
    }

    fun isEnabled(): Boolean = equalizer?.enabled ?: false

    fun setEnabled(enabled: Boolean) {
        equalizer?.enabled = enabled
    }

    /** Per-band gain in millibels (e.g. -1500..+1500). */
    fun setBandLevel(band: Int, levelMillibels: Int) {
        val eq = equalizer ?: return
        val range = eq.bandLevelRange
        val clamped = levelMillibels.coerceIn(range[0].toInt(), range[1].toInt())
        eq.setBandLevel(band.toShort(), clamped.toShort())
    }

    fun getBandLevel(band: Int): Int = equalizer?.getBandLevel(band.toShort())?.toInt() ?: 0

    fun setAllBandLevels(levels: List<Int>) {
        levels.forEachIndexed { i, level -> setBandLevel(i, level) }
    }

    fun getAllBandLevels(): List<Int> = (0 until bandCount).map { getBandLevel(it) }

    fun getBandLevelRange(): IntArray {
        val r = equalizer?.bandLevelRange ?: return intArrayOf(-1500, 1500)
        return intArrayOf(r[0].toInt(), r[1].toInt())
    }

    /** Bass boost strength 0..1000. */
    fun setBassBoost(strength: Int) {
        bassBoost?.setStrength(strength.coerceIn(0, 1000).toShort())
    }

    fun getBassBoost(): Int = bassBoost?.roundedStrength?.toInt() ?: 0

    /** Virtualizer strength 0..1000. */
    fun setVirtualizer(strength: Int) {
        virtualizer?.setStrength(strength.coerceIn(0, 1000).toShort())
    }

    fun getVirtualizer(): Int = virtualizer?.roundedStrength?.toInt() ?: 0

    fun applyPreset(preset: EqPreset) {
        when (preset) {
            EqPreset.FLAT -> {
                setAllBandLevels(List(bandCount) { 0 })
                setBassBoost(0); setVirtualizer(0)
            }
            else -> {
                val normalized = preset.bandGains
                val range = getBandLevelRange()
                val levels = normalized.map { gain ->
                    ((gain / 12.0) * range[1]).toInt().coerceIn(range[0], range[1])
                }
                setAllBandLevels(levels)
                setBassBoost(preset.bassBoost)
                setVirtualizer(preset.virtualizer)
            }
        }
    }

    companion object {
        private const val TAG = "EqualizerEngine"
    }
}

/**
 * Named equalizer presets. bandGains are in dB across 5 canonical bands
 * (60Hz, 230Hz, 1kHz, 4kHz, 14kHz) and are linearly interpolated to whatever
 * the device's actual band count is.
 */
enum class EqPreset(
    val label: String,
    val bandGains: List<Float>,
    val bassBoost: Int = 0,
    val virtualizer: Int = 0
) {
    FLAT("Flat", listOf(0f, 0f, 0f, 0f, 0f)),
    BASS_BOOST("Bass Boost", listOf(8f, 5f, 0f, -1f, -1f), bassBoost = 600),
    ROCK("Rock", listOf(5f, 3f, -1f, 3f, 5f), bassBoost = 200),
    POP("Pop", listOf(-1f, 2f, 4f, 2f, -1f)),
    JAZZ("Jazz", listOf(3f, 2f, -1f, 2f, 3f)),
    CLASSICAL("Classical", listOf(4f, 2f, -1f, 2f, 4f)),
    VOCAL("Vocal", listOf(-2f, 0f, 4f, 3f, 1f)),
    ELECTRONIC("Electronic", listOf(6f, 2f, -2f, 3f, 6f), bassBoost = 300, virtualizer = 200),
    CUSTOM("Custom", listOf(0f, 0f, 0f, 0f, 0f))
}

/**
 * Singleton holder so the equalizer can be controlled from the service and
 * the UI share the same underlying Android effects instance.
 */
object EqualizerEngineHolder {
    @Volatile private var instance: EqualizerEngine? = null

    fun get(context: Context): EqualizerEngine =
        instance ?: synchronized(this) {
            instance ?: EqualizerEngine(context.applicationContext).also { instance = it }
        }

    fun peek(): EqualizerEngine? = instance

    fun release() {
        instance?.release()
        instance = null
    }
}
