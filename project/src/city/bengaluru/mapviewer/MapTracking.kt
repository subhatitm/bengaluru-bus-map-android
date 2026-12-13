package city.bengaluru.mapviewer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import androidx.core.net.toUri
import android.os.SystemClock
import android.view.Surface
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebView
import android.os.Build

/** Owns the main-frame channel, permission/settings flow and foreground GPS subscription. */
internal class MapTracking(private val activity: MapActivity) {
    private val manager = activity.getSystemService(LocationManager::class.java)
    private val source by lazy { activity.resources.openRawResource(R.raw.map_tracking).bufferedReader().use { it.readText() } }
    private var view: WebView? = null
    private var port: WebMessagePort? = null
    private var ready = false
    private var foreground = false
    private var running = false
    private var dismissed = false
    var pending = false
        private set
    private var previousGps: Boolean? = null
    private var since = 0L
    private var awaitingDraw = false
    private var nextFrame: String? = null
    private val tracker = DeviceTracker(activity, {
        @Suppress("DEPRECATION")
        activity.windowManager.defaultDisplay?.rotation ?: Surface.ROTATION_0
    }, ::frame, ::providersChanged, {
        stop()
        send("unavailable")
    })
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = providersChanged()
    }

    init {
        val filter = IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION)
        if (Build.VERSION.SDK_INT >= 33) activity.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else activity.registerReceiver(receiver, filter) // GPS provider changes are a protected system broadcast.
    }

    fun attach(web: WebView, url: String?) {
        if (!isMap(url) || web !== activity.trackingView() || !isMap(web.url) || view === web) return
        view = web
        val ports = web.createWebMessageChannel()
        port = ports[0]
        ports[0].setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
            override fun onMessage(channel: WebMessagePort, message: WebMessage) {
                if (channel !== port || !isMap(web.url)) return
                when (message.data) {
                    "ready" -> {
                        ready = true
                        send(if (tracker.hasHeading) "sensor" else "noSensor")
                        reconcile()
                    }
                    "locate" -> if (foreground && ready) {
                        dismissed = false
                        if (!activity.hasLocation()) requestAccess() else reconcile()
                    }
                    "compass" -> if (running) tracker.heading(true)
                    "north" -> tracker.heading(false)
                    "drawn" -> {
                        awaitingDraw = false
                        nextFrame?.let { nextFrame = null; frame(it) }
                    }
                }
            }
        })
        web.evaluateJavascript(source) {
            if (port === ports[0] && isMap(web.url)) {
                web.postWebMessage(WebMessage("android-map-tracking", arrayOf(ports[1])), "https://maps.reclaim.city".toUri())
            } else ports[1].close()
        }
    }

    private fun requestAccess() {
        if (!pending) { pending = true; activity.requestMapAccess() }
    }
    fun answer(allow: Boolean) {
        if (!pending) return
        pending = false
        dismissed = !allow || !gps()
        if (dismissed) { stop(); send("unavailable") } else reconcile()
    }
    private fun gps() = manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
    private fun providersChanged() {
        val enabled = gps()
        val old = previousGps
        previousGps = enabled
        if (old == enabled) return
        dismissed = false
        if (enabled && old == false && activity.hasLocation()) pending = false
        if (!enabled || old == false) {
            since = SystemClock.elapsedRealtimeNanos()
            stop()
            tracker.heading(false)
            send("reset")
        }
        reconcile()
    }
    private fun reconcile() {
        if (!foreground || !ready || !isMap(view?.url) || !activity.hasLocation() || dismissed) return
        val enabled = gps()
        if (previousGps != enabled) { providersChanged(); return }
        if (!enabled) { requestAccess(); return }
        if (!running) {
            running = true
            tracker.start(since)
        }
    }
    private fun stop() {
        if (running) tracker.stop()
        running = false
        nextFrame = null
    }
    private fun send(event: String) {
        if (ready) port?.postMessage(WebMessage("""{"type":"$event"}"""))
    }
    private fun frame(payload: String) {
        if (!running || !ready || !isMap(view?.url)) return
        if (awaitingDraw) nextFrame = payload
        else {
            awaitingDraw = true
            port?.postMessage(WebMessage(payload))
        }
    }
    fun resume() {
        foreground = true
        if (!activity.hasLocation()) { stop(); tracker.heading(false); send("reset") }
        providersChanged()
        reconcile()
    }
    fun pause() { foreground = false; stop() }
    fun detach() {
        stop()
        tracker.heading(false)
        ready = false
        pending = false
        dismissed = false
        awaitingDraw = false
        port?.close()
        port = null
        view = null
    }
    fun destroy() {
        detach()
        activity.unregisterReceiver(receiver)
        tracker.destroy()
    }

    companion object {
        @JvmStatic fun isMap(url: String?): Boolean {
            if (!MapActivity.trusted(url)) return false
            return url?.toUri()?.path in setOf("/bmtc/", "/bmtc", "/bmtc/index.html")
        }
    }
}
