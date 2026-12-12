package city.bengaluru.mapviewer;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.GeolocationPermissions;
import android.webkit.JsResult;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleObserver;
import androidx.lifecycle.OnLifecycleEvent;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.location.LocationSettingsRequest;
import com.google.android.gms.location.LocationSettingsResponse;
import com.google.android.gms.location.LocationSettingsStatusCodes;
import com.google.android.gms.location.SettingsClient;
import com.google.android.gms.tasks.CancellationTokenSource;
import com.google.android.gms.tasks.OnFailureListener;
import com.google.android.gms.tasks.OnSuccessListener;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.gms.common.api.ResolvableApiException;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

public final class MapActivity extends MapLocationSettingsActivity implements SensorEventListener, LifecycleObserver {

    private static final String HOME_URL = "https://maps.reclaim.city/bmtc/";
    private static final String MAP_SETTINGS = "map_location_blocked";
    private static final int REQUEST_LOCATION = 41;
    private static final int OPEN_SETTINGS = 42;

    // Location FAB States
    private enum LocationState {
        MY_LOCATION,      // State 1: Uncentered/Idle - crosshair icon
        CENTERED,         // State 2: Centered/North-Up - highlighted with blue ring
        COMPASS           // State 3: Compass/Heading-Up - compass needle, follows device heading
    }

    private FrameLayout host;
    private View errorPanel;
    private WebView map;
    private String retryUrl = HOME_URL;

    // Location FAB
    private FloatingActionButton locationFab;
    private LocationState currentLocationState = LocationState.MY_LOCATION;
    private boolean isMapCenteredOnUser = false;
    private boolean isUserPanning = false;
    private boolean isGpsEnabled = true;

    // Location tracking
    private FusedLocationProviderClient fusedLocationClient;
    private LocationCallback locationCallback;
    private LocationRequest locationRequest;
    private SettingsClient settingsClient;
    private LocationSettingsRequest locationSettingsRequest;
    private CancellationTokenSource locationCancellationToken;
    private Location lastKnownLocation;
    private float currentHeading = 0f;
    private float targetHeading = 0f;
    private boolean isCompassActive = false;

    // Sensor for compass
    private SensorManager sensorManager;
    private Sensor rotationVectorSensor;
    private Sensor accelerometerSensor;
    private Sensor magnetometerSensor;
    private float[] rotationMatrix = new float[9];
    private float[] orientation = new float[3];
    private float[] accelerometerValues = new float[3];
    private float[] magnetometerValues = new float[3];
    private boolean hasAccelerometer = false;
    private boolean hasMagnetometer = false;

    // GPS Broadcast Receiver
    private GpsStateBroadcastReceiver gpsStateReceiver;
    private boolean isGpsDialogShowing = false;

    // Animation and interpolation
    private Handler animationHandler = new Handler(Looper.getMainLooper());
    private Runnable locationAnimationRunnable;
    private float interpolatedLat = 0, interpolatedLng = 0;
    private float targetLat = 0, targetLng = 0;
    private float interpolatedHeading = 0f;

    private final ArrayList<PendingLocation> pending = new ArrayList<>();
    private boolean requestingLocation;
    private boolean inSettings;
    private AlertDialog settingsDialog;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
        }
        setContentView(R.layout.map_screen);
        if (Build.VERSION.SDK_INT >= 30) {
            View root = findViewById(R.id.safe_area);
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets edges = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(edges.left, edges.top, edges.right, edges.bottom);
                return insets;
            });
            root.requestApplyInsets();
        }
        host = findViewById(R.id.map_host);
        errorPanel = findViewById(R.id.connection_error);
        findViewById(R.id.retry).setOnClickListener(v -> loadMap());
        findViewById(R.id.open_browser).setOnClickListener(v -> openExternal(Uri.parse(retryUrl)));

        // Initialize Location FAB
        locationFab = findViewById(R.id.location_fab);
        locationFab.setOnClickListener(v -> onLocationFabClick());

        // Initialize location services
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        settingsClient = LocationServices.getSettingsClient(this);
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        rotationVectorSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        accelerometerSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        magnetometerSensor = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
        hasAccelerometer = accelerometerSensor != null;
        hasMagnetometer = magnetometerSensor != null;

        // Setup GPS broadcast receiver
        gpsStateReceiver = new GpsStateBroadcastReceiver();
        IntentFilter filter = new IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION);
        registerReceiver(gpsStateReceiver, filter);

        // Initialize location request
        createLocationRequest();
        buildLocationSettingsRequest();

        // Location callback
        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                if (locationResult == null) return;
                for (Location location : locationResult.getLocations()) {
                    handleLocationUpdate(location);
                }
            }

            @Override
            public void onLocationAvailability(@NonNull com.google.android.gms.location.LocationAvailability locationAvailability) {
                if (!locationAvailability.isLocationAvailable()) {
                    handleGpsUnavailable();
                }
            }
        };

        if (state != null && trusted(state.getString("map_url"))) {
            retryUrl = state.getString("map_url");
        }
        if (createMap()) {
            Bundle history = state == null ? null : state.getBundle("history");
            if (history == null || map.restoreState(history) == null) {
                loadMap();
            }
        }
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { navigateBack(); }
        });

        // Start initial location acquisition after map loads
        getLifecycle().addObserver(this);
    }

    @OnLifecycleEvent(Lifecycle.Event.ON_START)
    public void onStart() {
        super.onStart();
        if (hasLocation()) {
            startLocationUpdates();
            startCompassSensor();
        }
        checkGpsStatus();
    }

    @OnLifecycleEvent(Lifecycle.Event.ON_STOP)
    public void onStop() {
        super.onStop();
        stopLocationUpdates();
        stopCompassSensor();
    }

    @Override
    protected void onDestroy() {
        clearLocationRequests();
        stopLocationUpdates();
        stopCompassSensor();
        if (gpsStateReceiver != null) {
            unregisterReceiver(gpsStateReceiver);
        }
        if (locationAnimationRunnable != null) {
            animationHandler.removeCallbacks(locationAnimationRunnable);
        }
        if (map != null) {
            host.removeView(map);
            map.destroy();
            map = null;
        }
        super.onDestroy();
    }

    private boolean createMap() {
        try {
            map = new WebView(this);
        } catch (RuntimeException unavailable) {
            showError();
            return false;
        }
        WebSettings settings = map.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setGeolocationEnabled(true);
        settings.setUseWideViewPort(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);

        // Disable dangerous/unnecessary WebView features
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);

        map.setBackgroundColor(getColor(R.color.page_background));
        map.setWebViewClient(new MapClient());
        map.setWebChromeClient(new MapChrome());
        map.setDownloadListener((url, agent, disposition, type, bytes) -> openExternal(Uri.parse(url)));
        host.addView(map, new FrameLayout.LayoutParams(-1, -1));
        return true;
    }

    // Web locations are granted only to the publisher's HTTPS origin.
    static boolean trusted(String address) {
        if (address == null) return false;
        Uri uri = Uri.parse(address);
        String authority = uri.getEncodedAuthority();
        return "https".equalsIgnoreCase(uri.getScheme())
                && ("maps.reclaim.city".equalsIgnoreCase(authority)
                    || "maps.reclaim.city:443".equalsIgnoreCase(authority));
    }

    private void createLocationRequest() {
        locationRequest = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000)
                .setMinUpdateIntervalMillis(500)
                .setMaxUpdateDelayMillis(1000)
                .build();
    }

    private void buildLocationSettingsRequest() {
        locationSettingsRequest = new LocationSettingsRequest.Builder()
                .addLocationRequest(locationRequest)
                .setAlwaysShow(true)
                .build();
    }

    private void startLocationUpdates() {
        if (!hasLocation()) return;
        
        locationCancellationToken = new CancellationTokenSource();
        
        // 1. Get last known location immediately (<200ms)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            fusedLocationClient.getLastLocation()
                    .addOnSuccessListener(this, location -> {
                    if (location != null) {
                        long locationAge = System.currentTimeMillis() - location.getTime();
                        if (locationAge < TimeUnit.MINUTES.toMillis(2)) {
                            handleLocationUpdate(location);
                            animateCameraToLocation(location.getLatitude(), location.getLongitude(), 17f, 0f, 0f);
                        }
                    }
                    // 2. Get current high-accuracy location
                    requestCurrentLocation();
                });
            }

        // 3. Start active location updates
        fusedLocationClient.requestLocationUpdates(
                locationRequest,
                locationCallback,
                Looper.getMainLooper());
    }

    private void requestCurrentLocation() {
        if (!hasLocation()) return;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, locationCancellationToken.getToken())
                    .addOnSuccessListener(this, location -> {
                        if (location != null) {
                            handleLocationUpdate(location);
                        }
                    });
        }
    }

    private void stopLocationUpdates() {
        if (locationCancellationToken != null) {
            locationCancellationToken.cancel();
        }
        fusedLocationClient.removeLocationUpdates(locationCallback);
    }

    private void handleLocationUpdate(Location location) {
        lastKnownLocation = location;
        double lat = location.getLatitude();
        double lng = location.getLongitude();
        float accuracy = location.getAccuracy();
        
        // Update target position for interpolation
        targetLat = (float) lat;
        targetLng = (float) lng;
        
        // If not yet interpolating, start interpolation
        if (interpolatedLat == 0 && interpolatedLng == 0) {
            interpolatedLat = (float) lat;
            interpolatedLng = (float) lng;
            startLocationAnimation();
        }
        
        // Update heading if available
        if (location.hasBearing()) {
            float bearing = location.getBearing();
            if (bearing >= 0) {
                targetHeading = bearing;
            }
        }
        
        // Send location to WebView map
        sendLocationToWebView(lat, lng, accuracy, location.getBearing());
        
        // Update accuracy halo
        sendAccuracyToWebView(accuracy);
        
        // If in CENTERED or COMPASS mode, keep camera centered
        if (currentLocationState == LocationState.CENTERED) {
            animateCameraToLocation(lat, lng, 17f, 0f, 0f);
        } else if (currentLocationState == LocationState.COMPASS) {
            animateCameraToLocation(lat, lng, 17f, targetHeading, 45f);
        }
        
        // If first location fix and in MY_LOCATION state, transition to CENTERED
        if (currentLocationState == LocationState.MY_LOCATION && !isMapCenteredOnUser) {
            isMapCenteredOnUser = true;
            updateLocationFabState(LocationState.CENTERED);
        }
    }

    private void startLocationAnimation() {
        if (locationAnimationRunnable != null) {
            animationHandler.removeCallbacks(locationAnimationRunnable);
        }
        locationAnimationRunnable = new Runnable() {
            @Override
            public void run() {
                // Interpolate position (500ms smooth interpolation)
                final long ANIMATION_DURATION = 500;
                final long startTime = System.currentTimeMillis();
                final float startLat = interpolatedLat;
                final float startLng = interpolatedLng;
                final float endLat = targetLat;
                final float endLng = targetLng;
                final float startHeading = interpolatedHeading;
                final float endHeading = targetHeading;

                Runnable animator = new Runnable() {
                    @Override
                    public void run() {
                        long elapsed = System.currentTimeMillis() - startTime;
                        float progress = Math.min(1.0f, elapsed / 500f);
                        // Ease-out interpolation
                        float eased = 1f - (1f - progress) * (1f - progress);
                        
                        interpolatedLat = startLat + (endLat - startLat) * eased;
                        interpolatedLng = startLng + (endLng - startLng) * eased;
                        interpolatedHeading = startHeading + (endHeading - startHeading) * eased;
                        
                        // Send interpolated position to WebView
                        sendLocationToWebView(interpolatedLat, interpolatedLng, 
                                lastKnownLocation != null ? lastKnownLocation.getAccuracy() : 0, 
                                interpolatedHeading);
                        
                        if (progress < 1.0f) {
                            animationHandler.postDelayed(this, 16); // ~60fps
                        } else {
                            interpolatedLat = endLat;
                            interpolatedLng = endLng;
                            interpolatedHeading = endHeading;
                        }
                    }
                };
                animationHandler.post(animator);
            }
        };
        animationHandler.post(locationAnimationRunnable);
    }

    private void sendLocationToWebView(double lat, double lng, float accuracy, float bearing) {
        if (map == null || !trusted(map.getUrl())) return;
        
        String js = String.format("(function() { " +
            "if (window.map && window.maplibregl && window.updateUserLocation) { " +
            "  window.updateUserLocation(%f, %f, %f, %f); " +
            "} " +
            "})();", lat, lng, accuracy, bearing);
        map.evaluateJavascript(js, null);
    }

    private void sendAccuracyToWebView(float accuracy) {
        if (map == null || !trusted(map.getUrl())) return;
        
        String js = String.format("(function() { " +
            "if (window.map && window.maplibregl && window.updateUserAccuracy) { " +
            "  window.updateUserAccuracy(%f); " +
            "} " +
            "})();", accuracy);
        map.evaluateJavascript(js, null);
    }

    private void animateCameraToLocation(double lat, double lng, float zoom, float bearing, float tilt) {
        if (map == null || !trusted(map.getUrl())) return;
        
        String js = String.format("(function() { " +
            "if (window.map && window.maplibregl) { " +
            "  window.map.easeTo({ center: [%f, %f], zoom: %f, bearing: %f, pitch: %f, duration: 500 }); " +
            "} " +
            "})();", lng, lat, zoom, bearing, tilt);
        map.evaluateJavascript(js, null);
    }

    private void loadMap() {
        if (map == null && !createMap()) return;
        errorPanel.setVisibility(View.GONE);
        map.setVisibility(View.VISIBLE);
        map.loadUrl(retryUrl);
    }

    private void showError() {
        if (map != null) map.setVisibility(View.INVISIBLE);
        errorPanel.setVisibility(View.VISIBLE);
    }

    private void openExternal(Uri destination) {
        String scheme = destination.getScheme();
        if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)
                && !"mailto".equalsIgnoreCase(scheme) && !"tel".equalsIgnoreCase(scheme)
                && !"geo".equalsIgnoreCase(scheme)) return;
        Intent intent = new Intent(Intent.ACTION_VIEW, destination);
        intent.addCategory(Intent.CATEGORY_BROWSABLE);
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException unavailable) {
            Toast.makeText(this, R.string.no_browser, Toast.LENGTH_SHORT).show();
        }
    }

    private final class MapClient extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            if (!req.isForMainFrame() || trusted(req.getUrl().toString())) return false;
            openExternal(req.getUrl());
            return true;
        }

        @SuppressWarnings("deprecation")
        @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
            if (trusted(url)) return false;
            openExternal(Uri.parse(url));
            return true;
        }

        @Override public void onPageStarted(WebView view, String url, Bitmap favicon) {
            clearLocationRequests();
            if (trusted(url)) retryUrl = url;
            errorPanel.setVisibility(View.GONE);
            view.setVisibility(View.VISIBLE);
        }

        @Override public void onPageFinished(WebView view, String url) {
            if (trusted(url)) {
                installSatelliteMenuOption(view);
                installLocationFabSync(view);
            }
        }

        @Override public void onReceivedError(WebView view, WebResourceRequest request,
                                              WebResourceError error) {
            if (request.isForMainFrame()) showError();
        }

        @Override public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                                  WebResourceResponse response) {
            if (request.isForMainFrame() && response.getStatusCode() >= 400) showError();
        }

        @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            if (view == map) {
                clearLocationRequests();
                host.removeView(view);
                view.destroy();
                map = null;
                showError();
            }
            return true;
        }
    }

    private void installSatelliteMenuOption(WebView view) {
        String js = "(function() { " +
            "if (window.__bmtcSatInstalled) return; " +
            "window.__bmtcSatInstalled = true; " +
            "var attempts = 0; " +
            "var maxAttempts = 50; " +
            "function waitForMapAndMenu() { " +
            "  if (window.map && document.getElementById('layer-menu')) { " +
            "    initSatelliteToggle(); " +
            "  } else if (attempts < maxAttempts) { " +
            "    attempts++; " +
            "    setTimeout(waitForMapAndMenu, 200); " +
            "  } " +
            "} " +
            "waitForMapAndMenu(); " +
            "function initSatelliteToggle() { " +
            "  var layerMenu = document.getElementById('layer-menu'); " +
            "  if (!layerMenu) return; " +
            "  if (document.querySelector('[data-satellite]')) return; " +
            "  var satOn = localStorage.getItem('busmapSatellite') === '1'; " +
            "  var btn = document.createElement('button'); " +
            "  btn.className = 'lyr' + (satOn ? ' on' : ''); " +
            "  btn.setAttribute('data-satellite', '1'); " +
            "  btn.innerHTML = '<svg width=\"24\" height=\"24\" viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"currentColor\" stroke-width=\"2\" stroke-linecap=\"round\" stroke-linejoin=\"round\"><path d=\"M21 10V7a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v3\"/><path d=\"M12 14v8\"/><path d=\"M8 18h8\"/><path d=\"M3 22h18\"/><circle cx=\"12\" cy=\"12\" r=\"2\"/></svg><span>Satellite</span>'; " +
            "  var firstLink = layerMenu.querySelector('a'); " +
            "  if (firstLink) { layerMenu.insertBefore(btn, firstLink); } else { layerMenu.appendChild(btn); } " +
            "  function applySatellite(on) { " +
            "    try { " +
            "      var style = window.map.getStyle(); " +
            "      if (!style || !style.layers) return false; " +
            "      if (on) { " +
            "        if (!window.map.getSource('bmtc-satellite')) { " +
            "          window.map.addSource('bmtc-satellite', { " +
            "            type: 'raster', " +
            "            tiles: ['https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}'], " +
            "            tileSize: 256, " +
            "            maxzoom: 19, " +
            "            attribution: 'Esri, Maxar, Earthstar Geographics' " +
            "          }); " +
            "        } " +
            "        if (!window.map.getLayer('bmtc-satellite-layer')) { " +
            "          var firstSymbol = style.layers.find(function(l) { return l.type === 'symbol'; }); " +
            "          var beforeId = firstSymbol ? firstSymbol.id : undefined; " +
            "          window.map.addLayer({ " +
            "            id: 'bmtc-satellite-layer', " +
            "            type: 'raster', " +
            "            source: 'bmtc-satellite' " +
            "          }, beforeId); " +
            "        } " +
            "        window.map.setLayoutProperty('bmtc-satellite-layer', 'visibility', 'visible'); " +
            "      } else { " +
            "        if (window.map.getLayer('bmtc-satellite-layer')) { " +
            "          window.map.setLayoutProperty('bmtc-satellite-layer', 'visibility', 'none'); " +
            "        } " +
            "      } " +
            "      window.map.triggerRepaint(); " +
            "      return true; " +
            "    } catch (e) { " +
            "      return false; " +
            "    } " +
            "  } " +
            "  var satOn = localStorage.getItem('busmapSatellite') === '1'; " +
            "  if (satOn) { " +
            "    if (!applySatellite(true)) { " +
            "      setTimeout(function() { applySatellite(true); }, 100); " +
            "    } " +
            "  } " +
            "  window.map.on('style.load', function() { " +
            "    setTimeout(function() { if (satOn) applySatellite(true); }, 0); " +
            "  }); " +
            "  btn.addEventListener('click', function() { " +
            "    satOn = !satOn; " +
            "    btn.classList.toggle('on', satOn); " +
            "    localStorage.setItem('busmapSatellite', satOn ? '1' : '0'); " +
            "    applySatellite(satOn); " +
            "  }); " +
            "} " +
            "})();";
        view.evaluateJavascript(js, null);
    }

    private void installLocationFabSync(WebView view) {
        // Sync the native FAB state to the web map
        String js = String.format("(function() { " +
            "if (window.map && window.maplibregl && window.setLocationFabState) { " +
            "  window.setLocationFabState('%s'); " +
            "} " +
            "})();", currentLocationState.name());
        view.evaluateJavascript(js, null);
    }

    private final class MapChrome extends WebChromeClient {
        @Override public void onGeolocationPermissionsShowPrompt(String origin,
                GeolocationPermissions.Callback callback) {
            if (!trusted(origin) || map == null || !trusted(map.getUrl())) {
                callback.invoke(origin, false, false);
                return;
            }
            pending.add(new PendingLocation(origin, callback));
            if (hasLocation()) {
                getPreferences(MODE_PRIVATE).edit().remove(MAP_SETTINGS).apply();
                checkMapLocationSettings();
                return;
            }
            if (requestingLocation || inSettings || settingsDialog != null) return;
            if (getPreferences(MODE_PRIVATE).getBoolean(MAP_SETTINGS, false)) {
                showLocationSettings();
                return;
            }
            requestingLocation = true;
            requestPermissions(new String[] { Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION }, REQUEST_LOCATION);
        }

        @Override public void onGeolocationPermissionsHidePrompt() {
            clearLocationRequests();
        }

        @Override public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
            if (trusted(url) && "User denied Geolocation".equalsIgnoreCase(message)) {
                result.confirm();
                return true;
            }
            return super.onJsAlert(view, url, message, result);
        }
    }

    private static final class PendingLocation {
        final String origin;
        final GeolocationPermissions.Callback callback;
        PendingLocation(String origin, GeolocationPermissions.Callback callback) {
            this.origin = origin;
            this.callback = callback;
        }
    }

    @Override protected boolean hasLocation() {
        return checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED;
    }

    @Override protected boolean hasPendingMapRequest() {
        return !pending.isEmpty();
    }

    @Override protected void answerLocation(boolean allow) {
        boolean permit = allow && map != null && trusted(map.getUrl());
        ArrayList<PendingLocation> requests = new ArrayList<>(pending);
        pending.clear();
        for (PendingLocation item : requests) {
            item.callback.invoke(item.origin, permit, false);
        }
    }

    private void clearLocationRequests() {
        ArrayList<PendingLocation> requests = new ArrayList<>(pending);
        pending.clear();
        for (PendingLocation item : requests) {
            item.callback.invoke(item.origin, false, false);
        }
        clearMapSettingsCheck();
        if (settingsDialog != null) settingsDialog.dismiss();
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != REQUEST_LOCATION) return;
        requestingLocation = false;
        boolean granted = hasLocation();
        boolean blocked = !granted && results.length > 0
                && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION)
                && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION);
        getPreferences(MODE_PRIVATE).edit().putBoolean(MAP_SETTINGS, blocked).apply();
        if (granted) checkMapLocationSettings();
        else answerLocation(false);
    }

    private void showLocationSettings() {
        settingsDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.location_settings_title)
                .setMessage(R.string.location_settings_hint)
                .setNegativeButton(R.string.keep_browsing, (dialog, which) -> answerLocation(false))
                .setPositiveButton(R.string.open_settings, (dialog, which) -> {
                    Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", getPackageName(), null));
                    try {
                        inSettings = true;
                        startActivityForResult(intent, OPEN_SETTINGS);
                    } catch (ActivityNotFoundException unavailable) {
                        inSettings = false;
                        answerLocation(false);
                    }
                })
                .setOnCancelListener(dialog -> answerLocation(false))
                .create();
        settingsDialog.setOnDismissListener(dialog -> settingsDialog = null);
        settingsDialog.show();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == OPEN_SETTINGS) {
            inSettings = false;
            boolean granted = hasLocation();
            if (granted) getPreferences(MODE_PRIVATE).edit().remove(MAP_SETTINGS).apply();
            if (granted) checkMapLocationSettings();
            else answerLocation(false);
        }
    }

    // Location FAB click handler - implements 3-state machine
    private void onLocationFabClick() {
        if (!hasLocation()) {
            requestPermissions(new String[] { Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION }, REQUEST_LOCATION);
            return;
        }

        switch (currentLocationState) {
            case MY_LOCATION:
                // State 1 -> State 2: Center on user location, North-up
                if (lastKnownLocation != null) {
                    animateCameraToLocation(
                        lastKnownLocation.getLatitude(),
                        lastKnownLocation.getLongitude(),
                        17f, 0f, 0f);
                } else {
                    // Trigger immediate location request
                    requestCurrentLocation();
                    // Also start listening for location
                    if (!isLocationUpdatesActive()) {
                        startLocationUpdates();
                    }
                }
                updateLocationFabState(LocationState.CENTERED);
                isMapCenteredOnUser = true;
                isUserPanning = false;
                break;

            case CENTERED:
                // State 2 -> State 3: Enable compass/heading-up mode
                updateLocationFabState(LocationState.COMPASS);
                isCompassActive = true;
                startCompassSensor();
                // Tilt camera and start following device heading
                if (lastKnownLocation != null) {
                    animateCameraToLocation(
                        lastKnownLocation.getLatitude(),
                        lastKnownLocation.getLongitude(),
                        17f, targetHeading, 45f);
                }
                break;

            case COMPASS:
                // State 3 -> State 2: Reset to North-up, disable compass
                updateLocationFabState(LocationState.CENTERED);
                isCompassActive = false;
                stopCompassSensor();
                // Reset camera to North-up
                if (lastKnownLocation != null) {
                    animateCameraToLocation(
                        lastKnownLocation.getLatitude(),
                        lastKnownLocation.getLongitude(),
                        17f, 0f, 0f);
                }
                break;
        }
    }

    private void updateLocationFabState(LocationState newState) {
        currentLocationState = newState;
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                switch (newState) {
                    case MY_LOCATION:
                        locationFab.setImageResource(R.drawable.ic_my_location);
                        locationFab.setBackgroundTintList(ContextCompat.getColorStateList(MapActivity.this, R.color.location_fab_bg));
                        locationFab.setImageTintList(ContextCompat.getColorStateList(MapActivity.this, R.color.location_fab_tint));
                        locationFab.setContentDescription(getString(R.string.location_fab_desc));
                        break;
                    case CENTERED:
                        locationFab.setImageResource(R.drawable.ic_my_location_centered);
                        locationFab.setBackgroundTintList(ContextCompat.getColorStateList(MapActivity.this, R.color.location_fab_bg_centered));
                        locationFab.setImageTintList(ContextCompat.getColorStateList(MapActivity.this, R.color.location_fab_tint_centered));
                        locationFab.setContentDescription(getString(R.string.location_fab_desc_centered));
                        break;
                    case COMPASS:
                        locationFab.setImageResource(R.drawable.ic_compass);
                        locationFab.setBackgroundTintList(ContextCompat.getColorStateList(MapActivity.this, R.color.location_fab_bg_compass));
                        locationFab.setImageTintList(ContextCompat.getColorStateList(MapActivity.this, R.color.location_fab_tint_compass));
                        locationFab.setContentDescription(getString(R.string.location_fab_desc_compass));
                        break;
                }
            }
        });
        // Sync with web map
        if (map != null && trusted(map.getUrl())) {
            installLocationFabSync(map);
        }
    }

    private boolean isLocationUpdatesActive() {
        return locationCallback != null && locationCallback != null;
    }

    // Compass Sensor Handling
    private void startCompassSensor() {
        if (rotationVectorSensor != null) {
            sensorManager.registerListener(this, rotationVectorSensor, SensorManager.SENSOR_DELAY_UI);
        } else if (hasAccelerometer && hasMagnetometer) {
            sensorManager.registerListener(this, accelerometerSensor, SensorManager.SENSOR_DELAY_UI);
            sensorManager.registerListener(this, magnetometerSensor, SensorManager.SENSOR_DELAY_UI);
        }
    }

    private void stopCompassSensor() {
        sensorManager.unregisterListener(this);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values);
            SensorManager.getOrientation(rotationMatrix, orientation);
            float azimuth = (float) Math.toDegrees(orientation[0]);
            if (azimuth < 0) azimuth += 360;
            targetHeading = azimuth;
            if (isCompassActive && currentLocationState == LocationState.COMPASS) {
                // Update compass needle rotation in WebView
                updateCompassRotation(azimuth);
            }
        } else if (event.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            System.arraycopy(event.values, 0, accelerometerValues, 0, 3);
            hasAccelerometer = true;
        } else if (event.sensor.getType() == Sensor.TYPE_MAGNETIC_FIELD) {
            System.arraycopy(event.values, 0, magnetometerValues, 0, 3);
            hasMagnetometer = true;
        }

        // If using accelerometer + magnetometer, compute orientation
        if (hasAccelerometer && hasMagnetometer && rotationVectorSensor == null) {
            if (SensorManager.getRotationMatrix(rotationMatrix, null, accelerometerValues, magnetometerValues)) {
                SensorManager.getOrientation(rotationMatrix, orientation);
                float azimuth = (float) Math.toDegrees(orientation[0]);
                if (azimuth < 0) azimuth += 360;
                targetHeading = azimuth;
                if (isCompassActive && currentLocationState == LocationState.COMPASS) {
                    updateCompassRotation(azimuth);
                }
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // Not used
    }

    private void updateCompassRotation(float azimuth) {
        if (map == null || !trusted(map.getUrl())) return;
        
        String js = String.format("(function() { " +
            "if (window.map && window.maplibregl && window.updateCompassRotation) { " +
            "  window.updateCompassRotation(%f); " +
            "} " +
            "})();", azimuth);
        map.evaluateJavascript(js, null);
    }

    // GPS State Broadcast Receiver
    private class GpsStateBroadcastReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (LocationManager.PROVIDERS_CHANGED_ACTION.equals(intent.getAction())) {
                checkGpsStatus();
            }
        }
    }

    private void checkGpsStatus() {
        LocationManager locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        boolean gpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);
        
        if (!gpsEnabled && isGpsEnabled) {
            // GPS was just turned off
            handleGpsTurnedOff();
        } else if (gpsEnabled && !isGpsEnabled) {
            // GPS was just turned on
            handleGpsTurnedOn();
        }
        isGpsEnabled = gpsEnabled;
    }

    private void handleGpsTurnedOff() {
        isGpsEnabled = false;
        
        // 1. Immediately remove/hide user's blue location marker
        removeUserMarkerFromWebView();
        
        // 2. Stop location updates
        stopLocationUpdates();
        
        // 3. Reset FAB to State 1 (Uncentered)
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                updateLocationFabState(LocationState.MY_LOCATION);
                isMapCenteredOnUser = false;
                isCompassActive = false;
                stopCompassSensor();
            }
        });
        
        // 4. Show GPS resolution dialog immediately
        showGpsResolutionDialog();
    }

    private void handleGpsTurnedOn() {
        isGpsEnabled = true;
        
        // 1. Re-trigger high-accuracy lock
        if (hasLocation()) {
            startLocationUpdates();
            requestCurrentLocation();
        }
        
        // 2. If we were in CENTERED or COMPASS mode before, restore that state
        if (currentLocationState != LocationState.MY_LOCATION) {
            isMapCenteredOnUser = true;
            if (lastKnownLocation != null) {
                animateCameraToLocation(
                    lastKnownLocation.getLatitude(),
                    lastKnownLocation.getLongitude(),
                    17f, 0f, 0f);
            }
        }
    }

    private void handleGpsUnavailable() {
        // Called from LocationCallback.onLocationAvailability()
        if (isGpsEnabled) {
            // GPS was available but now it's not
            handleGpsTurnedOff();
        }
    }

    private void removeUserMarkerFromWebView() {
        if (map == null || !trusted(map.getUrl())) return;
        
        String js = "(function() { " +
            "if (window.map && window.maplibregl && window.removeUserLocationMarker) { " +
            "  window.removeUserLocationMarker(); " +
            "} " +
            "})();";
        map.evaluateJavascript(js, null);
    }

    private void showGpsResolutionDialog() {
        if (isGpsDialogShowing) return;
        isGpsDialogShowing = true;
        
        settingsClient.checkLocationSettings(locationSettingsRequest)
                .addOnSuccessListener(new OnSuccessListener<LocationSettingsResponse>() {
                    @Override
                    public void onSuccess(LocationSettingsResponse locationSettingsResponse) {
                        isGpsDialogShowing = false;
                        // User already has location settings enabled
                    }
                })
                .addOnFailureListener(new OnFailureListener() {
                    @Override
                    public void onFailure(@NonNull Exception e) {
                        isGpsDialogShowing = false;
                        if (e instanceof com.google.android.gms.common.api.ResolvableApiException) {
                            try {
                                ResolvableApiException resolvable = (ResolvableApiException) e;
                                startIntentSenderForResult(resolvable.getResolution().getIntentSender(), OPEN_SETTINGS, null, 0, 0, 0);
                            } catch (Exception ex) {
                                Log.e("MapActivity", "Error showing GPS dialog", ex);
                            }
                        }
                    }
                });
    }

    private void navigateBack() {
        if (map != null && map.canGoBack()) map.goBack();
        else finish();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("map_url", retryUrl);
        state.putInt("location_state", currentLocationState.ordinal());
        if (map != null && errorPanel.getVisibility() != View.VISIBLE) {
            Bundle history = new Bundle();
            if (map.saveState(history) != null) state.putBundle("history", history);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (map != null) map.onResume();
    }

    @Override protected void onPause() {
        if (map != null) map.onPause();
        super.onPause();
    }
}