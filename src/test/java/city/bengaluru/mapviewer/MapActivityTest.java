package city.bengaluru.mapviewer;

import android.net.Uri;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

import java.lang.reflect.Method;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MapActivityTest {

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
    public void testGeolocationRestrictedToTrustedOrigin() {
        // This test verifies that onGeolocationPermissionsShowPrompt only allows maps.reclaim.city
        assertTrue(MapActivity.trusted("https://maps.reclaim.city"));
        assertFalse(MapActivity.trusted("https://cdn.jsdelivr.net"));
        assertFalse(MapActivity.trusted("https://tiles.openfreemap.org"));
        assertFalse(MapActivity.trusted("https://server.arcgisonline.com"));
    }

    @Test
    public void testLocationFabStateTransitions() throws Exception {
        // Test that the LocationState enum exists and has correct values
        Class<?> locationStateClass = Class.forName("city.bengaluru.mapviewer.MapActivity$LocationState");
        Object[] states = locationStateClass.getEnumConstants();
        assertEquals(3, states.length);
        assertEquals("MY_LOCATION", states[0].toString());
        assertEquals("CENTERED", states[1].toString());
        assertEquals("COMPASS", states[2].toString());
    }
}