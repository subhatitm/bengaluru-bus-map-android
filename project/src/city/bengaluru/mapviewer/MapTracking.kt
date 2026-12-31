package city.bengaluru.mapviewer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import androidx.core.net.toUri
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebView
import android.os.Build
import java.util.concurrent.Executors

/** Owns the main-frame channel, permission/settings flow and foreground GPS subscription. */
internal class MapTracking(private val activity: MapActivity) {
    private val manager = activity.getSystemService(LocationManager::class.java)
    private val source by lazy {
        listOf(R.raw.satellite, R.raw.departures, R.raw.map_tracking).joinToString("\n", "(() => {\n", "\n})();") { id ->
            activity.resources.openRawResource(id).bufferedReader().use { it.readText() }
        }
    }
    private val connectivity = activity.getSystemService(ConnectivityManager::class.java)
    private var networkRegistered = false
    private val main = Handler(Looper.getMainLooper())
    private var online: Boolean? = null
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = checkNetwork()
        override fun onLost(network: Network) = checkNetwork()
    }
    private fun checkNetwork() {
        main.post {
            if (!foreground) return@post
            val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            if (validated && online == false) send("online")
            online = validated
        }
    }
    private val clock = object : Runnable {
        override fun run() {
            if (!foreground || !ready) return
            port?.postMessage(WebMessage("""{"type":"clock","now":${SystemClock.elapsedRealtime()}}"""))
            main.postDelayed(this, 5000)
        }
    }
    private fun syncClock() {
        main.removeCallbacks(clock)
        clock.run()
    }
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
    private var crowdsourceRepository: CrowdsourceBusRepository? = null
    private var crowdshareActive = false
    private var crowdshareHandler: Handler? = null
    private var crowdshareRunnable: Runnable? = null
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
                        syncClock()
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
                    else -> handleCrowdshareMessage(message.data)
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

    fun setCrowdsourceRepository(repo: CrowdsourceBusRepository) {
        crowdsourceRepository = repo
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
            send("acquiring")
            tracker.start(since)
        }
    }
    private fun stop() {
        if (running) tracker.stop()
        running = false
        awaitingDraw = false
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
        if (!networkRegistered) {
            try {
                if (Build.VERSION.SDK_INT >= 24) {
                    connectivity.registerDefaultNetworkCallback(networkCallback)
                } else {
                    connectivity.registerNetworkCallback(
                        NetworkRequest.Builder()
                            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
                        networkCallback
                    )
                }
                networkRegistered = true
            } catch (_: IllegalArgumentException) { networkRegistered = false }
        }
        checkNetwork()
        syncClock()
        if (!activity.hasLocation()) { stop(); tracker.heading(false); send("reset") }
        providersChanged()
        reconcile()
    }
    fun pause() {
        foreground = false
        if (networkRegistered) {
            try { connectivity.unregisterNetworkCallback(networkCallback) } catch (_: IllegalArgumentException) { }
            networkRegistered = false
        }
        main.removeCallbacks(clock)
        stop()
    }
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
        stopCrowdshareBusUpdates()
        activity.unregisterReceiver(receiver)
        tracker.destroy()
    }

    private fun handleCrowdshareMessage(data: String) {
        val msg = tryParseJson(data) ?: return
        when (msg["type"]) {
            "startSharing" -> {
                val route = msg["routeNo"] as? String ?: ""
                val dir = msg["direction"] as? String
                val mode = msg["mode"] as? String ?: BusPing.SOURCE_GPS
                crowdshareActive = true
                activity.startCrowdsourceSharing(route, dir, mode)
                startCrowdshareBusUpdates()
                send("crowdshare:started")
            }
            "stopSharing" -> {
                crowdshareActive = false
                activity.stopCrowdsourceSharing()
                stopCrowdshareBusUpdates()
                send("crowdshare:stopped")
            }
        }
    }

    private fun tryParseJson(json: String): Map<String, Any>? {
        return try {
            val obj = org.json.JSONObject(json)
            val map = mutableMapOf<String, Any>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                map[key] = obj.get(key)
            }
            map
        } catch (_: Exception) {
            null
        }
    }

    private fun startCrowdshareBusUpdates() {
        stopCrowdshareBusUpdates()
        crowdshareHandler = Handler(Looper.getMainLooper())
        val runnable = object : Runnable {
            override fun run() {
                sendActiveBuses()
                crowdshareHandler?.postDelayed(this, 10_000)
            }
        }
        crowdshareRunnable = runnable
        crowdshareHandler?.post(runnable)
    }

    private fun stopCrowdshareBusUpdates() {
        crowdshareRunnable?.let { crowdshareHandler?.removeCallbacks(it) }
        crowdshareRunnable = null
        crowdshareHandler = null
    }

    private val crowdshareExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()

    private fun sendActiveBuses() {
        crowdshareExecutor.execute {
            val buses = crowdsourceRepository?.fetchActiveBuses(System.currentTimeMillis()) ?: emptyList()
            val jsonArray = org.json.JSONArray()
            for (bus in buses) {
                val obj = org.json.JSONObject()
                obj.put("sessionId", bus.sessionId)
                obj.put("routeNo", bus.routeNo)
                obj.put("direction", bus.direction)
                obj.put("lat", bus.lat)
                obj.put("lng", bus.lng)
                obj.put("accuracyMeters", bus.accuracyMeters)
                obj.put("source", bus.source)
                obj.put("updatedAtEpochMs", bus.updatedAtEpochMs)
                jsonArray.put(obj)
            }
            val json = "{\"type\":\"crowdsourceBuses\",\"buses\":$jsonArray}"
            main.post {
                if (ready) port?.postMessage(WebMessage(json))
            }
        }
    }

    companion object {
        @JvmStatic fun isMap(url: String?): Boolean {
            if (!MapActivity.trusted(url)) return false
            return url?.toUri()?.path in setOf("/bmtc/", "/bmtc", "/bmtc/index.html")
        }
    }
}
