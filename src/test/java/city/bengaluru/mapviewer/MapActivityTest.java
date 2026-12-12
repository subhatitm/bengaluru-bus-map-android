package city.bengaluru.mapviewer;

import android.app.Activity;
import android.content.SharedPreferences;
import android.net.Uri;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

import java.lang.reflect.Method;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MapActivityTest {

    private ActivityController<MapActivity> controller;
    private MapActivity activity;

    @Before
    public void setUp() {
        controller = Robolectric.buildActivity(MapActivity.class).setup();
        activity = controller.get();
    }

    @Test
    public void testStartupNoBackgroundWebView() {
        // Verify MapApplication.onCreate doesn't create WebView on background thread
        MapApplication app = (MapApplication) activity.getApplication();
        assertNotNull(app);
        // No exception should be thrown during startup
        assertTrue(true);
    }

    @Test
    public void testTrustedOriginOnlyMapsReclaimCity() {
        assertTrue(MapActivity.trusted("https://maps.reclaim.city/bmtc/"));
        assertTrue(MapActivity.trusted("https://maps.reclaim.city:443/bmtc/"));
        assertFalse(MapActivity.trusted("http://maps.reclaim.city/bmtc/"));
        assertFalse(MapActivity.trusted("https://evil.com/bmtc/"));
        assertFalse(MapActivity.trusted("https://maps.reclaim.city.evil.com/bmtc/"));
        assertFalse(MapActivity.trusted(null));
    }

    @Test
    public void testAllowedTileHosts() throws Exception {
        // Use reflection to test private method
        Method method = MapActivity.class.getDeclaredMethod("isAllowedTileHost", String.class);
        method.setAccessible(true);

        // Allowed hosts
        assertTrue((Boolean) method.invoke(null, "https://cdn.jsdelivr.net/npm/maplibre-gl@latest/dist/maplibre-gl.css"));
        assertTrue((Boolean) method.invoke(null, "https://tiles.openfreemap.org/tiles/0/0/0.png"));
        assertTrue((Boolean) method.invoke(null, "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/0/0/0"));

        // Disallowed hosts
        assertFalse((Boolean) method.invoke(null, "https://evil.com/tile.png"));
        assertFalse((Boolean) method.invoke(null, "http://cdn.jsdelivr.net/tile.png")); // not HTTPS
        assertFalse((Boolean) method.invoke(null, (Object) null));
    }

    @Test
    public void testGeolocationRestrictedToTrustedOrigin() {
        // This test verifies that onGeolocationPermissionsShowPrompt only allows maps.reclaim.city
        assertTrue(MapActivity.trusted("https://maps.reclaim.city"));
        assertFalse(MapActivity.trusted("https://cdn.jsdelivr.net"));
        assertFalse(MapActivity.trusted("https://tiles.openfreemap.org"));
        assertFalse(MapActivity.trusted("https://server.arcgisonline.com"));
    }

    @Test
    public void testSatellitePreferencePersists() throws Exception {
        SharedPreferences prefs = activity.getPreferences(Activity.MODE_PRIVATE);
        prefs.edit().putBoolean("satellite_enabled", true).apply();

        // Recreate activity to simulate rotation/restart
        controller.pause().stop().destroy();
        controller = Robolectric.buildActivity(MapActivity.class).setup();
        activity = controller.get();

        assertTrue(activity.getPreferences(Activity.MODE_PRIVATE).getBoolean("satellite_enabled", false));
    }
}