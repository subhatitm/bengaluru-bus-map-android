package city.bengaluru.mapviewer;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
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
import android.widget.ImageButton;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import java.util.ArrayList;

public final class MapActivity extends MapLocationSettingsActivity {
    private static final String HOME_URL = "https://maps.reclaim.city/bmtc/";
    private static final String MAP_SETTINGS = "map_location_blocked";
    private static final String PREFS_SATELLITE = "satellite_enabled";
    private static final int REQUEST_LOCATION = 41;
    private static final int OPEN_SETTINGS = 42;

    private FrameLayout host;
    private View errorPanel;
    private WebView map;
    private String retryUrl = HOME_URL;
    private ImageButton satelliteToggle;
    private SharedPreferences prefs;
    private boolean isSatelliteEnabled = false;

    private final ArrayList<PendingLocation> pending = new ArrayList<>();
    private boolean requestingLocation;
    private boolean inSettings;
    private AlertDialog settingsDialog;

    @Override public void onCreate(Bundle state) {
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

        // Initialize satellite toggle
        prefs = getPreferences(MODE_PRIVATE);
        isSatelliteEnabled = prefs.getBoolean(PREFS_SATELLITE, false);
        satelliteToggle = findViewById(R.id.satellite_toggle);
        if (satelliteToggle != null) {
            satelliteToggle.setSelected(isSatelliteEnabled);
            satelliteToggle.setOnClickListener(v -> toggleSatellite());
        }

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

        // PERFORMANCE: Enable hardware acceleration layer for WebView
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            map.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }

        // PERFORMANCE: Configure cache - use default disk cache, enable cache-first loading
        settings.setCacheMode(WebSettings.LOAD_CACHE_ELSE_NETWORK);
        settings.setGeolocationDatabasePath(getFilesDir().getAbsolutePath());

        // PERFORMANCE: Disable dangerous/unnecessary WebView features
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

    // Check if URL is from an allowed tile/CDN host (for satellite imagery, etc.)
    private static boolean isAllowedTileHost(String url) {
        if (url == null) return false;
        Uri uri = Uri.parse(url);
        String authority = uri.getEncodedAuthority();
        if (!"https".equalsIgnoreCase(uri.getScheme())) return false;
        return "cdn.jsdelivr.net".equalsIgnoreCase(authority)
            || "tiles.openfreemap.org".equalsIgnoreCase(authority)
            || "server.arcgisonline.com".equalsIgnoreCase(authority);
    }

    private void loadMap() {
        if (map == null && !createMap()) return;
        errorPanel.setVisibility(View.GONE);
        map.setVisibility(View.VISIBLE);

        // PERFORMANCE: Use cache-first mode for instant render on repeat visits
        map.getSettings().setCacheMode(WebSettings.LOAD_CACHE_ELSE_NETWORK);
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

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            String url = request.getUrl().toString();
            // Allow trusted origin + allowed tile/CDN hosts; block everything else
            if (!trusted(url) && !isAllowedTileHost(url) && !url.startsWith("data:") && !url.startsWith("blob:")) {
                return new WebResourceResponse("text/plain", "utf-8", new java.io.ByteArrayInputStream(new byte[0]));
            }
            return super.shouldInterceptRequest(view, request);
        }

        @SuppressWarnings("deprecation")
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, String url) {
            if (!trusted(url) && !isAllowedTileHost(url) && !url.startsWith("data:") && !url.startsWith("blob:")) {
                return new WebResourceResponse("text/plain", "utf-8", new java.io.ByteArrayInputStream(new byte[0]));
            }
            return super.shouldInterceptRequest(view, url);
        }

        @Override public void onPageStarted(WebView view, String url, Bitmap favicon) {
            clearLocationRequests();
            if (trusted(url)) retryUrl = url;
            errorPanel.setVisibility(View.GONE);
            view.setVisibility(View.VISIBLE);
            // After initial load, switch to normal cache mode for subsequent navigations
            view.getSettings().setCacheMode(WebSettings.LOAD_DEFAULT);
            // Re-apply satellite layer if enabled
            if (isSatelliteEnabled) {
                view.post(() -> injectSatelliteLayer(view, true));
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

    private final class MapChrome extends WebChromeClient {
        @Override public void onGeolocationPermissionsShowPrompt(String origin,
                GeolocationPermissions.Callback callback) {
            if (!trusted(origin) || map == null || !trusted(map.getUrl())) {
                callback.invoke(origin, false, false);
                return;
            }
            pending.add(new PendingLocation(origin, callback));
            if (hasLocation()) {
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

    private void toggleSatellite() {
        isSatelliteEnabled = !isSatelliteEnabled;
        prefs.edit().putBoolean(PREFS_SATELLITE, isSatelliteEnabled).apply();
        if (satelliteToggle != null) {
            satelliteToggle.setSelected(isSatelliteEnabled);
        }
        if (map != null) {
            injectSatelliteLayer(map, isSatelliteEnabled);
        }
    }

    private void injectSatelliteLayer(WebView webView, boolean enable) {
        String js = enable
            ? "(function() { try { if (window.map && window.maplibregl) { var style = window.map.getStyle(); if (style) { var sources = style.sources; var hasSatellite = sources['satellite']; if (!hasSatellite) { window.map.addSource('satellite', { type: 'raster', tiles: ['https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}'], tileSize: 256, maxzoom: 19, attribution: 'Esri, Maxar, Earthstar Geographics' }); window.map.addLayer({ id: 'satellite-layer', type: 'raster', source: 'satellite' }, 'road-label'); } } } } catch (e) { console.log('Satellite toggle error:', e); } })();"
            : "(function() { try { if (window.map && window.maplibregl) { var style = window.map.getStyle(); if (style && style.sources['satellite']) { window.map.removeLayer('satellite-layer'); window.map.removeSource('satellite'); } } } catch (e) { console.log('Satellite toggle error:', e); } })();";
        webView.evaluateJavascript(js, null);
    }

    private void navigateBack() {
        if (map != null && map.canGoBack()) map.goBack();
        else finish();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("map_url", retryUrl);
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

    @Override protected void onDestroy() {
        clearLocationRequests();
        if (map != null) {
            host.removeView(map);
            map.destroy();
            map = null;
        }
        super.onDestroy();
    }
}