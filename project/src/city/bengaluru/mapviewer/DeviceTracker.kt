package city.bengaluru.mapviewer

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import android.view.animation.LinearInterpolator
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.android.gms.location.*
import com.google.android.gms.tasks.CancellationTokenSource
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.*

internal fun freshFix(timestamp: Long, now: Long, since: Long) =
    timestamp > 0 && timestamp >= since && now - timestamp in 0L until 120_000_000_000L

internal fun angularDelta(from: Double, to: Double) = ((to - from) % 360 + 540) % 360 - 180

/** Each foreground subscription owns its callbacks, animation clock and sensor listener. */
internal class DeviceTracker(
    private val context: Context,
    private val rotation: () -> Int,
    private val frame: (String) -> Unit,
    private val availability: () -> Unit,
    private val failure: () -> Unit
) {
    private val thread = HandlerThread("map-location").apply { start() }
    private val worker = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executor { worker.post(it) }
    private val sensors : SensorManager?= context.getSystemService(SensorManager::class.java)
    private val sensor = sensors?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelerometer = sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetometer = sensors?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    val hasHeading get() = sensor != null || (accelerometer != null && magnetometer != null)
    private val manager : LocationManager?= context.getSystemService(LocationManager::class.java)
    private var subscription: Subscription? = null
    @Volatile private var generation = 0
    private var compass = false

    fun start(since: Long) {
        val id = ++generation
        worker.post {
            subscription?.close()
            if (generation == id) {
                subscription = Subscription(id, since).also { it.start() }
            }
        }
    }

    fun stop() {
        generation++
        worker.post { subscription?.close(); subscription = null }
    }

    fun heading(enabled: Boolean) = worker.post {
        compass = enabled
        subscription?.listen(enabled)
    }

    fun destroy() {
        stop()
        thread.quitSafely()
    }

    private inner class Subscription(val id: Int, val since: Long) : SensorEventListener {
        private var lastNanos = 0L
        private var fixTime = 0L
        private var weakSignal = false
        private var latitude = Double.NaN
        private var longitude = 0.0
        private var accuracy = 0.0
        private var heading = Double.NaN
        private var declination = 0f
        private var movement: ValueAnimator? = null
        private var turn: ValueAnimator? = null
        private var lastHeadingAt = 0L
        private var lastTarget = Double.NaN
        private val matrix = FloatArray(9)
        private val adjusted = FloatArray(9)
        private val angles = FloatArray(3)
        private var gravity: FloatArray? = null
        private var magnetic: FloatArray? = null
        private val latest = AtomicReference<String>()
        private val queued = AtomicBoolean(false)
        private var fused: FusedLocationProviderClient? = null
        private val token = CancellationTokenSource()
        private val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) { result.lastLocation?.let(::fix) }
            override fun onLocationAvailability(value: LocationAvailability) {
                if (!value.isLocationAvailable) {
                    weakSignal = true
                    emit()
                    main.post { if (id == generation) availability() }
                }
            }
        }
        private val platform = object : LocationListener {
            override fun onLocationChanged(location: Location) = fix(location)
            override fun onProviderDisabled(provider: String) {
                main.post { if (id == generation) availability() }
            }
            override fun onProviderEnabled(provider: String) {}
            @Deprecated("Legacy provider callback")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }

        // Permission is checked by MapTracking at every start. Revocation can still race registration.
        @SuppressLint("MissingPermission")
        fun start() {
            try {
                if (GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS) {
                    val client = LocationServices.getFusedLocationProviderClient(context)
                    fused = client
                    client.lastLocation.addOnSuccessListener(executor) { it?.let(::fix) }
                    client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, token.token)
                        .addOnSuccessListener(executor) { it?.let(::fix) }
                    val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
                        .setMinUpdateIntervalMillis(500L).setMaxUpdateDelayMillis(0).build()
                    client.requestLocationUpdates(request, callback, thread.looper)
                        .addOnFailureListener(executor) { if (id == generation) platformUpdates() }
                } else platformUpdates()
                listen(compass)
            } catch (_: SecurityException) { failed() }
        }

        @SuppressLint("MissingPermission")
        private fun platformUpdates() {
if (manager == null) { failed(); return }
            try {
                val provider = if (context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED) LocationManager.GPS_PROVIDER else LocationManager.NETWORK_PROVIDER
                if (!manager.isProviderEnabled(provider)) { failed(); return }
                manager.getLastKnownLocation(provider)?.let(::fix)
                manager.requestLocationUpdates(provider, 1000L, 0f, platform, thread.looper)
            } catch (_: SecurityException) { failed() }
            catch (_: IllegalArgumentException) { failed() }
        }
        private fun failed() = main.post { if (id == generation) failure() }

        fun close() {
            token.cancel()
            fused?.removeLocationUpdates(callback)
            try { manager?.removeUpdates(platform) } catch (_: SecurityException) { }
            sensors?.unregisterListener(this)
            movement?.cancel()
            turn?.cancel()
            latest.set(null)
        }

        private fun fix(loc: Location) {
            val t = loc.elapsedRealtimeNanos
            if (id != generation || t <= lastNanos || !freshFix(t, SystemClock.elapsedRealtimeNanos(), since)) return
            if (!loc.latitude.isFinite() || !loc.longitude.isFinite() || !loc.accuracy.isFinite()) return
            lastNanos = t
            fixTime = loc.time
            weakSignal = !loc.hasAccuracy() || loc.accuracy > 100f
            declination = GeomagneticField(loc.latitude.toFloat(), loc.longitude.toFloat(), loc.altitude.toFloat(), loc.time).declination
            movement?.cancel()
            val lat = latitude
            val lon = longitude
            val acc = accuracy
            if (!lat.isFinite()) {
                latitude = loc.latitude; longitude = loc.longitude; accuracy = loc.accuracy.toDouble()
                emit()
            } else {
                val delta = angularDelta(lon, loc.longitude)
                movement = animate { f ->
                    latitude = lat + (loc.latitude - lat) * f
                    longitude = ((lon + delta * f + 540) % 360) - 180
                    accuracy = acc + (loc.accuracy - acc) * f
                    emit()
                }
            }
        }
        private fun animate(step: (Double) -> Unit) = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 500
            interpolator = LinearInterpolator()
            addUpdateListener { step((it.animatedValue as Float).toDouble()) }
            start()
        }

        fun listen(enabled: Boolean) {
if (sensors == null) return
            if (enabled && sensor != null) sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME, worker)
            else if (enabled && hasHeading) {
                sensors.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME, worker)
                sensors.registerListener(this, magnetometer, SensorManager.SENSOR_DELAY_GAME, worker)
            } else {
                gravity = null
                magnetic = null
                sensors.unregisterListener(this)
                turn?.cancel(); heading = Double.NaN; lastTarget = Double.NaN
            }
        }

        override fun onSensorChanged(event: SensorEvent) {
            if (!compass || id != generation || event.accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE) return
            if (sensor == null) {
                when (event.sensor.type) {
                    Sensor.TYPE_ACCELEROMETER -> gravity = event.values.clone()
                    Sensor.TYPE_MAGNETIC_FIELD -> magnetic = event.values.clone()
                }
            }
            if (event.timestamp - lastHeadingAt < 50_000_000L) return
            if (sensor != null) SensorManager.getRotationMatrixFromVector(matrix, event.values)
            else if (!SensorManager.getRotationMatrix(matrix, null, gravity ?: return, magnetic ?: return)) return
            lastHeadingAt = event.timestamp
            val (x, y) = when (rotation()) {
                Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
            }
            SensorManager.remapCoordinateSystem(matrix, x, y, adjusted)
            SensorManager.getOrientation(adjusted, angles)
            val target = (Math.toDegrees(angles[0].toDouble()) + declination + 360) % 360
            if (lastTarget.isFinite() && abs(angularDelta(lastTarget, target)) < 0.8) return
            lastTarget = target
            turn?.cancel()
            val from = heading
            if (!from.isFinite()) { heading = target; emit() }
            else {
                val delta = angularDelta(from, target)
                turn = animate { f -> heading = (from + f * delta + 360) % 360; emit() }
            }
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

        private fun emit() {
            if (!latitude.isFinite() || id != generation) return
            // Diameter in screen pixels at Mercator zoom zero. The page scales this with its camera.
            val diameter = 1024 * accuracy / (40_075_016.686 * cos(Math.toRadians(latitude)).coerceAtLeast(0.01))
            val h = if (heading.isFinite()) heading.toString() else "null"
            latest.set("""{"type":"fix","lat":$latitude,"lon":$longitude,"radiusScale":$diameter,"accuracy":$accuracy,"heading":$h,"fixTime":$fixTime,"fixElapsedMs":${lastNanos / 1_000_000},"weakSignal":$weakSignal}""")
            if (queued.compareAndSet(false, true)) main.post {
                queued.set(false)
                if (id == generation) latest.getAndSet(null)?.let(frame)
            }
        }
    }
}
