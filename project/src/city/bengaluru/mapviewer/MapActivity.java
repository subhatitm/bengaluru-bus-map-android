package city.bengaluru.mapviewer;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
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
import java.util.ArrayList;

public final class MapActivity extends MapLocationSettingsActivity {
    private static final String HOME_URL = "https://maps.reclaim.city/bmtc/";
    private static final String MAP_SETTINGS = "map_location_blocked";
    private static final int REQUEST_LOCATION = 41;
    private static final int OPEN_SETTINGS = 42;

    private FrameLayout host;
    private View errorPanel;
    private WebView map;
    private MapTracking tracking;

    WebView trackingView() { return map; }
    private String retryUrl = HOME_URL;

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
            View root = findViewById(android.R.id.content);
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets edges = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(edges.left, edges.top, edges.right, edges.bottom);
                return insets;
            });
            root.requestApplyInsets();
        }
        tracking = new MapTracking(this);
        host = findViewById(R.id.map_host);
        errorPanel = findViewById(R.id.connection_error);
        findViewById(R.id.retry).setOnClickListener(v -> loadMap());
        findViewById(R.id.open_browser).setOnClickListener(v -> openExternal(Uri.parse(retryUrl)));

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

    // MapLibre needs JavaScript. The map uses HTTPS with mixed content and local file access disabled.
    @SuppressLint("SetJavaScriptEnabled")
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

    private void loadMap() {
        if (map == null && !createMap()) return;
        errorPanel.setVisibility(View.GONE);
        map.setVisibility(View.VISIBLE);
        map.loadUrl(retryUrl);
    }

    private void showError() {
        if (tracking != null) tracking.detach();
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
            tracking.detach();
            clearLocationRequests();
            if (trusted(url)) retryUrl = url;
            errorPanel.setVisibility(View.GONE);
            view.setVisibility(View.VISIBLE);
        }

        @Override public void onPageFinished(WebView view, String url) {
            if (trusted(url)) {
                installSatelliteMenuOption(view);
                tracking.attach(view, url);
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
                tracking.detach();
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
            if (!trusted(origin) || map == null || !trusted(map.getUrl()) || MapTracking.isMap(map.getUrl())) {
                callback.invoke(origin, false, false);
                return;
            }
            pending.add(new PendingLocation(origin, callback));
            requestMapAccess();
        }

        @Override public void onGeolocationPermissionsHidePrompt() {
            if (!pending.isEmpty()) clearLocationRequests();
        }

        @Override public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
            if (trusted(url) && "User denied Geolocation".equalsIgnoreCase(message)) {
                result.confirm();
                return true;
            }
            return super.onJsAlert(view, url, message, result);
        }
    }

    void requestMapAccess() {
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
        return !pending.isEmpty() || (tracking != null && tracking.getPending());
    }

    @Override protected void answerLocation(boolean allow) {
        if (tracking != null) tracking.answer(allow);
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
        tracking.resume();
    }

    @Override protected void onPause() {
        tracking.pause();
        if (map != null) map.onPause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        tracking.destroy();
        clearLocationRequests();
        if (map != null) {
            host.removeView(map);
            map.destroy();
            map = null;
        }
        super.onDestroy();
    }
}
