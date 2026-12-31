package city.bengaluru.mapviewer;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

public class CrowdsourceBusRepositoryTest {

    private InMemoryCrowdsourceBusRepository repo;

    @Before
    public void setUp() {
        repo = new InMemoryCrowdsourceBusRepository();
    }

    @Test
    public void publishesAndFetchesActivePing() {
        long now = System.currentTimeMillis();
        BusPing ping = new BusPing(
            "session-1", "500D", "North",
            12.9716, 77.5946, 10f, BusPing.SOURCE_GPS, now
        );
        repo.publishBusPing(ping);
        java.util.List<BusPing> buses = repo.fetchActiveBuses(now);
        assertEquals(1, buses.size());
        assertEquals("session-1", buses.get(0).getSessionId());
        assertEquals("500D", buses.get(0).getRouteNo());
    }

    @Test
    public void filtersStalePings() {
        long now = System.currentTimeMillis();
        BusPing fresh = new BusPing(
            "session-1", "500D", "North",
            12.9716, 77.5946, 10f, BusPing.SOURCE_GPS, now
        );
        BusPing stale = new BusPing(
            "session-2", "335E", "South",
            12.9716, 77.5946, 10f, BusPing.SOURCE_GPS,
            now - 300000L - 1
        );
        repo.publishBusPing(fresh);
        repo.publishBusPing(stale);
        java.util.List<BusPing> buses = repo.fetchActiveBuses(now);
        assertEquals(1, buses.size());
        assertEquals("session-1", buses.get(0).getSessionId());
    }

    @Test
    public void pingAtExactly5MinutesIsStale() {
        long now = System.currentTimeMillis();
        BusPing boundary = new BusPing(
            "session-1", "500D", null,
            12.9716, 77.5946, 10f, BusPing.SOURCE_GPS,
            now - 300000L
        );
        assertTrue(boundary.isStale(now));
    }

    @Test
    public void pingJustUnder5MinutesIsFresh() {
        long now = System.currentTimeMillis();
        BusPing fresh = new BusPing(
            "session-1", "500D", null,
            12.9716, 77.5946, 10f, BusPing.SOURCE_GPS,
            now - 300000L + 1
        );
        assertFalse(fresh.isStale(now));
    }

    @Test
    public void unconfiguredRepositoryReturnsEmpty() {
        long now = System.currentTimeMillis();
        assertFalse(UnconfiguredCrowdsourceBusRepository.INSTANCE.isConfigured());
        assertTrue(UnconfiguredCrowdsourceBusRepository.INSTANCE.fetchActiveBuses(now).isEmpty());
        // Should not crash
        UnconfiguredCrowdsourceBusRepository.INSTANCE.publishBusPing(
            new BusPing("s1", "500D", null, 12.9716, 77.5946, 10f, BusPing.SOURCE_GPS, now)
        );
    }

    @Test
    public void cellTowerSourceIsPreserved() {
        long now = System.currentTimeMillis();
        BusPing ping = new BusPing(
            "session-1", "500D", null,
            12.9716, 77.5946, 500f, BusPing.SOURCE_CELL_TOWER, now
        );
        repo.publishBusPing(ping);
        java.util.List<BusPing> buses = repo.fetchActiveBuses(now);
        assertEquals(1, buses.size());
        assertEquals(BusPing.SOURCE_CELL_TOWER, buses.get(0).getSource());
    }

    @Test
    public void fromJSONObjectParsesNestedFirebasePayload() throws Exception {
        // Simulates Firebase RTDB response: { "sessionId": { routeNo, lat, lng, ... } }
        long now = System.currentTimeMillis();
        String json = "{\"session-abc\":{\"routeNo\":\"500D\",\"direction\":\"North\",\"lat\":12.9716,\"lng\":77.5946,\"accuracyMeters\":10.0,\"source\":\"GPS\",\"updatedAtEpochMs\":" + now + "},\"session-def\":{\"routeNo\":\"335E\",\"lat\":12.9716,\"lng\":77.5946,\"accuracyMeters\":10.0,\"source\":\"CELL_TOWER\",\"updatedAtEpochMs\":" + (now - 600000L) + "}}";
        JSONObject root = new JSONObject(json);

        java.util.List<BusPing> buses = new java.util.ArrayList<>();
        java.util.Iterator<String> keys = root.keys();
        while (keys.hasNext()) {
            String sid = keys.next();
            JSONObject fields = root.getJSONObject(sid);
            BusPing ping = BusPing.Companion.fromJSONObject(fields);
            if (ping != null) {
                ping = new BusPing(sid, ping.getRouteNo(), ping.getDirection(), ping.getLat(),
                    ping.getLng(), ping.getAccuracyMeters(), ping.getSource(), ping.getUpdatedAtEpochMs());
            }
            if (ping != null && !ping.isStale(now)) buses.add(ping);
        }

        assertEquals(1, buses.size());
        assertEquals("session-abc", buses.get(0).getSessionId());
        assertEquals("500D", buses.get(0).getRouteNo());
    }
}
