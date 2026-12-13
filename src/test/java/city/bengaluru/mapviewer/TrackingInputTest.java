package city.bengaluru.mapviewer;

import org.junit.Test;
import static org.junit.Assert.*;

public class TrackingInputTest {
    @Test public void acceptsOnlyRecentMonotonicFixes() {
        long now = 200_000_000_000L;
        assertTrue(DeviceTrackerKt.freshFix(now - 119_999_999_999L, now, 0));
        assertFalse(DeviceTrackerKt.freshFix(now - 120_000_000_000L, now, 0));
        assertFalse(DeviceTrackerKt.freshFix(now + 1, now, 0));
    }
    @Test public void rejectsCachedCoordinatesFromBeforeGpsWasEnabled() {
        assertFalse(DeviceTrackerKt.freshFix(999, 1010, 1000));
        assertTrue(DeviceTrackerKt.freshFix(1001, 1010, 1000));
    }
    @Test public void interpolatesHeadingAndLongitudeAcrossTheirWrapPoints() {
        assertEquals(2, DeviceTrackerKt.angularDelta(359, 1), 0.0001);
        assertEquals(-2, DeviceTrackerKt.angularDelta(1, 359), 0.0001);
        assertEquals(1, DeviceTrackerKt.angularDelta(179.5, -179.5), 0.0001);
    }
}
