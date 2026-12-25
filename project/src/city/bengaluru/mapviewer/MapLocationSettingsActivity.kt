package city.bengaluru.mapviewer

import android.content.ActivityNotFoundException
import android.location.LocationManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.LocationSettingsStatusCodes
import com.google.android.gms.location.Priority

abstract class MapLocationSettingsActivity : ComponentActivity() {
    protected abstract fun hasLocation(): Boolean
    protected abstract fun hasPendingMapRequest(): Boolean
    protected abstract fun answerLocation(allow: Boolean)

    private val highAccuracy = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5_000L).build()
    // The map also accepts approximate, network-based positions.
    private val networkLocation = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 5_000L).build()
    private var activeCheck: LocationSettingsRequest? = null
    private var inForeground = false
    private var resolving = false
    private var mayOfferResolution = true

    private val resolutionLauncher: ActivityResultLauncher<IntentSenderRequest> =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            resolving = false
            if (!hasPendingMapRequest()) return@registerForActivityResult
            when (result.resultCode) {
                RESULT_OK -> {
                    // Settings or app permission can change while the system dialog is open.
                    mayOfferResolution = false
                    if (hasLocation()) checkMapLocationSettings() else finishRequest(false)
                }
                RESULT_CANCELED -> finishRequest(false, R.string.browse_without_location)
                else -> finishRequest(false, R.string.location_unavailable)
            }
        }

    protected fun checkMapLocationSettings() {
        if (!inForeground || !hasPendingMapRequest() || !hasLocation() || resolving || activeCheck != null) return

        if (GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(this) != ConnectionResult.SUCCESS) {
            val manager = getSystemService(LocationManager::class.java)
            if (manager != null && LocationManagerCompat.isLocationEnabled(manager)) startLocationUpdates()
            else finishRequest(false, R.string.location_unavailable)
            return
        }

        val request = LocationSettingsRequest.Builder()
            .addLocationRequest(highAccuracy)
            .addLocationRequest(networkLocation)
            .setAlwaysShow(true)
            .build()
        activeCheck = request
        val client = LocationServices.getSettingsClient(this)
        client.checkLocationSettings(request)
            .addOnSuccessListener {
                if (activeCheck !== request) return@addOnSuccessListener
                // SettingsClient can accept GPS alone. Check Google's separate accuracy switch explicitly.
                client.isGoogleLocationAccuracyEnabled.addOnCompleteListener { accuracy ->
                    if (activeCheck !== request) return@addOnCompleteListener
                    when {
                        !accuracy.isSuccessful -> finishRequest(false, R.string.location_unavailable)
                        // checkLocationSettings already confirmed hardware GPS is on, so don't block
                        // GPS-only users just because Google's separate accuracy switch is off.
                        else -> startLocationUpdates()
                    }
                }
            }
            .addOnFailureListener { exception ->
                if (activeCheck !== request) return@addOnFailureListener
                if (mayOfferResolution && exception is ResolvableApiException &&
                    exception.statusCode == LocationSettingsStatusCodes.RESOLUTION_REQUIRED
                ) {
                    activeCheck = null
                    resolving = true
                    try {
                        resolutionLauncher.launch(IntentSenderRequest.Builder(exception.resolution.intentSender).build())
                    } catch (_: ActivityNotFoundException) {
                        resolving = false
                        finishRequest(false, R.string.location_unavailable)
                    }
                } else {
                    finishRequest(false, R.string.location_unavailable)
                }
            }
    }

    private fun startLocationUpdates() {
        // Grant the waiting getCurrentPosition/watchPosition call. On /bmtc/, native
        // MapTracking/DeviceTracker manages foreground tracking.
        finishRequest(hasLocation())
    }

    protected fun clearMapSettingsCheck() {
        activeCheck = null
        mayOfferResolution = true
    }

    private fun finishRequest(allow: Boolean, message: Int? = null) {
        clearMapSettingsCheck()
        if (!hasPendingMapRequest()) return
        if (message != null) Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        answerLocation(allow)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        resolving = savedInstanceState?.getBoolean("location_resolution_in_flight") == true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("location_resolution_in_flight", resolving)
    }

    override fun onResume() {
        super.onResume()
        inForeground = true
        // Only check location settings if:
        // 1. We have a pending geolocation request from the WebView
        // 2. Location permission is already granted
        // 3. We're not already resolving
        if (hasPendingMapRequest() && hasLocation() && !resolving && activeCheck == null) {
            checkMapLocationSettings()
        }
    }

    override fun onPause() {
        inForeground = false
        activeCheck = null
        super.onPause()
    }
}
