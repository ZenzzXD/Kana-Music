package zen.kana.app.data.island

import android.app.Activity
import android.app.Application
import android.os.Bundle

/**
 * Pelacak visibilitas aplikasi, port dari GemaAppVisibility:
 * island mengambang hanya ditampilkan saat Kana tidak berada di depan.
 */
object AppVisibility {
    private var registered = false
    private var startedCount = 0
    private val listeners = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()

    val isForeground: Boolean
        get() = startedCount > 0

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun register(application: Application) {
        if (registered) return
        registered = true
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {
                startedCount++
                notifyChanged()
            }

            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {
                startedCount = (startedCount - 1).coerceAtLeast(0)
                notifyChanged()
            }

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    private fun notifyChanged() {
        listeners.forEach { listener ->
            runCatching { listener() }
        }
    }
}
