package city.bengaluru.mapviewer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import java.util.UUID

/**
 * Foreground service that shares the device's location as a crowdsourced bus ping.
 *
 * Strictly opt-in: started only when the user taps "Start Sharing Bus Location" in the UI.
 * Anonymous: uses a random ephemeral session UUID rotated per trip, no PII or device IDs.
 * Persistent notification with a one-tap "Stop Sharing" action.
 *
 * Modes:
 *   GPS      - FusedLocationProviderClient high-accuracy updates
 *   CELL_TOWER - TelephonyManager.getAllCellInfo() serving cell + OpenCellId lookup
 *
 * Updates are throttled to every 15-20 seconds while active.
 */
class BusCrowdsourceService : Service() {

    companion object {
        const val ACTION_START_SHARING = "city.bengaluru.mapviewer.ACTION_START_SHARING"
        const val ACTION_STOP_SHARING = "city.bengaluru.mapviewer.ACTION_STOP_SHARING"
        const val EXTRA_ROUTE_NO = "routeNo"
        const val EXTRA_DIRECTION = "direction"
        const val EXTRA_MODE = "mode" // "GPS" or "CELL_TOWER"
        const val NOTIFICATION_ID = 1001
        const val CHANNEL_ID = "bus_crowdsource_channel"
        const val CHANNEL_NAME = "Inside the Bus - Live Location Sharing"
        const val UPDATE_INTERVAL_MS = 18_000L // 18 seconds (within 15-20s range)
    }

    private lateinit var repository: CrowdsourceBusRepository
    private lateinit var cellTowerLocator: CellTowerLocator
    private lateinit var cellGeolocationProvider: CellGeolocationProvider

    private var sessionId: String = UUID.randomUUID().toString()
    private var routeNo: String = ""
    private var direction: String? = null
    private var mode: String = BusPing.SOURCE_GPS

    private val workerThread = HandlerThread("bus-crowdsource-worker").apply { start() }
    private val worker = Handler(workerThread.looper)

    // GPS mode
    private lateinit var fusedClient: FusedLocationProviderClient
    private lateinit var locationCallback: LocationCallback

    // Cell tower mode
    private var updateHandler: Handler? = null
    private var updateRunnable: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        repository = CrowdsourceRepositoryHolder.repository
        cellTowerLocator = CellTowerLocator(this)
        cellGeolocationProvider = OpenCellIdProvider(
            this,
            BuildConfig.OPENCELLID_API_KEY,
            externalCacheDirs.firstOrNull() ?: cacheDir
        )
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        setupLocationCallback()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        when {
            ACTION_START_SHARING == action -> {
                routeNo = intent.getStringExtra(EXTRA_ROUTE_NO) ?: ""
                direction = intent.getStringExtra(EXTRA_DIRECTION)
                mode = intent.getStringExtra(EXTRA_MODE) ?: BusPing.SOURCE_GPS
                sessionId = UUID.randomUUID().toString() // rotate per trip
                startSharing()
            }
            ACTION_STOP_SHARING == action -> {
                stopSharing()
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopSharing()
        workerThread.quitSafely()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Persistent notification while sharing live bus location"
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun startSharing() {
        stopSharing() // clean any previous session

        val stopIntent = Intent(this, BusCrowdsourceService::class.java).apply {
            action = ACTION_STOP_SHARING
        }
        val stopPendingIntent = PendingIntent.getService(
            this, 0, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.bus_symbol)
            .setContentTitle("Sharing live location for Bus $routeNo ($mode)")
            .setContentText("Tap to stop sharing")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.bus_symbol,
                    "Stop Sharing",
                    stopPendingIntent
                ).build()
            )
            .build()

        startForeground(NOTIFICATION_ID, notification)

        when (mode) {
            BusPing.SOURCE_GPS -> startGpsUpdates()
            BusPing.SOURCE_CELL_TOWER -> startCellTowerUpdates()
        }
    }

    private fun stopSharing() {
        stopGpsUpdates()
        stopCellTowerUpdates()
        updateRunnable?.let { updateHandler?.removeCallbacks(it) }
        updateRunnable = null
        try { stopForeground(true) } catch (e: Exception) { /* already stopped */ }
        stopSelf()
    }

    private fun setupLocationCallback() {
        locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { loc ->
                    worker.post {
                        publishPing(loc)
                    }
                }
            }
        }
    }

    private fun startGpsUpdates() {
        val permission = ContextCompat.checkSelfPermission(
            this, android.Manifest.permission.ACCESS_FINE_LOCATION
        )
        if (permission != PackageManager.PERMISSION_GRANTED) return

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, UPDATE_INTERVAL_MS)
            .setMinUpdateIntervalMillis(UPDATE_INTERVAL_MS)
            .setMaxUpdateDelayMillis(0)
            .build()

        fusedClient.requestLocationUpdates(request, locationCallback, workerThread.looper)
    }

    private fun stopGpsUpdates() {
        fusedClient.removeLocationUpdates(locationCallback)
    }

    private fun startCellTowerUpdates() {
        updateHandler = Handler(workerThread.looper)
        val runnable = object : Runnable {
            override fun run() {
                worker.post { publishCellTowerPing() }
                updateHandler?.postDelayed(this, UPDATE_INTERVAL_MS)
            }
        }
        updateRunnable = runnable
        updateHandler?.post(runnable)
    }

    private fun stopCellTowerUpdates() {
        updateRunnable?.let { updateHandler?.removeCallbacks(it) }
        updateRunnable = null
    }

    private fun publishPing(location: Location) {
        val ping = BusPing(
            sessionId = sessionId,
            routeNo = routeNo,
            direction = direction,
            lat = location.latitude,
            lng = location.longitude,
            accuracyMeters = location.accuracy,
            source = BusPing.SOURCE_GPS,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        repository.publishBusPing(ping)
    }

    private fun publishCellTowerPing() {
        val servingCell = cellTowerLocator.getServingCell() ?: return
        val location = cellGeolocationProvider.locate(
            servingCell.mcc, servingCell.mnc, servingCell.lacOrTac, servingCell.cid
        ) ?: return

        val ping = BusPing(
            sessionId = sessionId,
            routeNo = routeNo,
            direction = direction,
            lat = location.lat,
            lng = location.lng,
            accuracyMeters = location.accuracyMeters,
            source = BusPing.SOURCE_CELL_TOWER,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        repository.publishBusPing(ping)
    }

    /** Holder so the service can share a single repository instance with MapActivity. */
    object CrowdsourceRepositoryHolder {
        @JvmField @Volatile var repository: CrowdsourceBusRepository = UnconfiguredCrowdsourceBusRepository
    }
}
