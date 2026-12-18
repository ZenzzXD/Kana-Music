package zen.kana.app.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zen.kana.app.MainActivity
import zen.kana.app.data.island.AppVisibility
import zen.kana.app.data.island.IslandLyricsData
import zen.kana.app.data.lyrics.LyricsRepository
import zen.kana.app.data.model.Track
import zen.kana.app.data.player.PlayerQueueManager
import zen.kana.app.data.settings.SettingsManager
import zen.kana.app.ui.island.IslandOverlayState
import zen.kana.app.ui.island.OverlayIslandContent
import zen.kana.app.ui.theme.KanaTheme

/**
 * Dynamic Island sebagai overlay sistem di luar aplikasi. Memakai ulang
 * komponen Compose [OverlayIslandContent] supaya desainnya identik dengan
 * island di dalam aplikasi, bisa digeser, dan posisinya tersimpan.
 */
class IslandOverlayController(
    private val service: Service,
    private val player: Player,
    private val scope: CoroutineScope,
    private val lyricsRepository: LyricsRepository
) : Player.Listener {

    private companion object {
        const val PREFS = "island_overlay"
        const val KEY_X = "x"
        const val KEY_Y = "y"
        const val COLLAPSED_W = 262
        const val COLLAPSED_H = 50
        const val EXPANDED_W = 380
        const val EXPANDED_H = 268
        const val COLLAPSE_SHRINK_DELAY_MS = 340L
    }

    private val settings = SettingsManager.getInstance()
    private val windowManager =
        service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val metrics = service.resources.displayMetrics
    private val density = metrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val prefs = service.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val holder = IslandOverlayState()
    private var composeView: ComposeView? = null
    private var params: WindowManager.LayoutParams? = null
    private var owner: OverlayLifecycleOwner? = null
    private var lyricsTrackId: String? = null
    private val visibilityListener: () -> Unit = { refresh() }

    init {
        holder.onTogglePlayPause = { runCatching { if (player.isPlaying) player.pause() else player.play() } }
        holder.onNext = { runCatching { player.seekToNext() } }
        holder.onPrevious = { runCatching { player.seekToPrevious() } }
        holder.onSeek = { position -> runCatching { player.seekTo(position) } }
        player.addListener(this)
        AppVisibility.addListener(visibilityListener)
        scope.launch {
            settings.islandOverlayEnabled.collect { refresh() }
        }
        refresh()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        refresh()
    }

    override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
        refresh()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        refresh()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        refresh()
    }

    fun refresh() {
        val track = PlayerQueueManager.currentTrack.value
        val shouldShow = track != null &&
            settings.islandOverlayEnabled.value &&
            Settings.canDrawOverlays(service) &&
            !AppVisibility.isForeground
        if (!shouldShow || track == null) {
            hide()
            return
        }
        show()
        update(track)
    }

    private fun show() {
        if (composeView != null) return
        val lifecycleOwner = OverlayLifecycleOwner().also { it.onCreate() }
        val view = ComposeView(service).apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setContent {
                KanaTheme {
                    OverlayIslandContent(
                        holder = holder,
                        onDrag = ::moveIsland,
                        onDragEnd = ::persistPosition,
                        onExpandChange = ::resizeIsland
                    )
                }
            }
        }
        val layoutParams = WindowManager.LayoutParams(
            dp(COLLAPSED_W),
            dp(COLLAPSED_H),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt(KEY_X, ((metrics.widthPixels - dp(COLLAPSED_W)) / 2).coerceAtLeast(0))
            y = prefs.getInt(KEY_Y, dp(44))
        }
        val added = runCatching { windowManager.addView(view, layoutParams) }.isSuccess
        if (added) {
            composeView = view
            params = layoutParams
            owner = lifecycleOwner
        } else {
            runCatching { lifecycleOwner.onDestroy() }
        }
    }

    private fun update(track: Track) {
        holder.track = track
        holder.isPlaying = player.isPlaying
        holder.isBuffering = player.playbackState == Player.STATE_BUFFERING && player.playWhenReady
        holder.durationMs = if (player.duration > 0L) player.duration else track.durationSeconds * 1000L
        holder.positionProvider = { player.currentPosition }
        holder.positionMs = player.currentPosition
        loadLyricsIfNeeded(track)
    }

    private fun loadLyricsIfNeeded(track: Track) {
        if (lyricsTrackId == track.id) return
        lyricsTrackId = track.id
        holder.lyrics = null
        scope.launch(Dispatchers.IO) {
            val data = runCatching {
                lyricsRepository.getLyrics(
                    trackId = track.id,
                    title = track.title,
                    artist = track.artist,
                    durationSeconds = track.durationSeconds,
                    autoTranslate = false
                )
            }.getOrNull()
            withContext(Dispatchers.Main) {
                if (lyricsTrackId == track.id) {
                    holder.lyrics = data
                }
            }
        }
    }

    private fun moveIsland(dx: Float, dy: Float) {
        val view = composeView ?: return
        val layoutParams = params ?: return
        layoutParams.x = (layoutParams.x + dx).roundToInt()
            .coerceIn(0, (metrics.widthPixels - layoutParams.width).coerceAtLeast(0))
        layoutParams.y = (layoutParams.y + dy).roundToInt()
            .coerceIn(0, (metrics.heightPixels - layoutParams.height).coerceAtLeast(0))
        runCatching { windowManager.updateViewLayout(view, layoutParams) }
    }

    private fun persistPosition() {
        val layoutParams = params ?: return
        prefs.edit().putInt(KEY_X, layoutParams.x).putInt(KEY_Y, layoutParams.y).apply()
    }

    private fun resizeIsland(expanded: Boolean) {
        val view = composeView ?: return
        val layoutParams = params ?: return
        val targetW = if (expanded) minOf(dp(EXPANDED_W), metrics.widthPixels) else dp(COLLAPSED_W)
        val targetH = if (expanded) dp(EXPANDED_H) else dp(COLLAPSED_H)
        if (expanded) {
            layoutParams.width = targetW
            layoutParams.height = targetH
            layoutParams.x = layoutParams.x.coerceIn(0, (metrics.widthPixels - targetW).coerceAtLeast(0))
            layoutParams.y = layoutParams.y.coerceIn(0, (metrics.heightPixels - targetH).coerceAtLeast(0))
            runCatching { windowManager.updateViewLayout(view, layoutParams) }
        } else {
            handler.postDelayed({
                val currentParams = params ?: return@postDelayed
                val currentView = composeView ?: return@postDelayed
                currentParams.width = targetW
                currentParams.height = targetH
                currentParams.x = currentParams.x.coerceIn(0, (metrics.widthPixels - targetW).coerceAtLeast(0))
                currentParams.y = currentParams.y.coerceIn(0, (metrics.heightPixels - targetH).coerceAtLeast(0))
                runCatching { windowManager.updateViewLayout(currentView, currentParams) }
            }, COLLAPSE_SHRINK_DELAY_MS)
        }
    }

    private fun hide() {
        handler.removeCallbacksAndMessages(null)
        val view = composeView ?: return
        composeView = null
        params = null
        lyricsTrackId = null
        holder.track = null
        holder.lyrics = null
        holder.expanded = false
        runCatching { windowManager.removeView(view) }
        owner?.onDestroy()
        owner = null
    }

    fun release() {
        hide()
        runCatching { player.removeListener(this) }
        AppVisibility.removeListener(visibilityListener)
    }

    private fun dp(value: Int): Int = (value * density).toInt()
}

private class OverlayLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {

    private val registry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle
        get() = registry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    override val viewModelStore: ViewModelStore = ViewModelStore()

    fun onCreate() {
        savedStateController.performRestore(null)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun onDestroy() {
        registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
    }
}
