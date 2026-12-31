package city.bengaluru.mapviewer

import org.json.JSONException
import org.json.JSONObject
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Firebase Realtime Database backend client using plain HTTP/REST.
 *
 * Reads CROWD_BACKEND_URL from BuildConfig (configured in local.properties or Gradle
 * buildConfigField, e.g. https://<project>.firebaseio.com/live_buses). If unconfigured, the
 * repository reports isConfigured = false and gracefully disables live sync.
 *
 * Data model (under CROWD_BACKEND_URL):
 *   /live_buses/{sessionId} = { routeNo, direction, lat, lng, accuracyMeters, source, updatedAtEpochMs }
 */
class FirebaseRtdbBusRepository(private val backendUrl: String?) : CrowdsourceBusRepository {

    private val normalizedUrl: String? = backendUrl?.trimEnd('/')

    override val isConfigured: Boolean = normalizedUrl?.isNotEmpty() == true

    override fun publishBusPing(ping: BusPing) {
        if (!isConfigured) return
        try {
            val url = URL("$normalizedUrl/${ping.sessionId}.json")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "PUT"
            conn.doOutput = true
            conn.connectTimeout = 5000
            conn.readTimeout = 8000
            conn.addRequestProperty("Content-Type", "application/json")
            val json = JSONObject()
                .put("sessionId", ping.sessionId)
                .put("routeNo", ping.routeNo)
                .put("direction", ping.direction)
                .put("lat", ping.lat)
                .put("lng", ping.lng)
                .put("accuracyMeters", ping.accuracyMeters.toDouble())
                .put("source", ping.source)
                .put("updatedAtEpochMs", ping.updatedAtEpochMs)
                .toString()
            conn.outputStream.use { out: OutputStream -> out.write(json.toByteArray()) }
            val responseCode = conn.responseCode // ignore result; fire-and-forget
            conn.disconnect()
        } catch (e: Exception) {
            // Fire-and-forget: never crash the app because of backend issues.
        }
    }

    override fun fetchActiveBuses(now: Long): List<BusPing> {
        if (!isConfigured) return emptyList()
        return try {
            val url = URL("$normalizedUrl.json?orderBy=\"updatedAtEpochMs\"&limitToLast=1000")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 5000
            conn.readTimeout = 8000
            val response = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            parseBuses(response, now)
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun parseBuses(json: String, now: Long): List<BusPing> {
        val result = mutableListOf<BusPing>()
        if (json.isBlank() || json == "null") return result
        try {
            val root = JSONObject(json)
            val keys = root.keys()
            while (keys.hasNext()) {
                val sessionId = keys.next()
                val fields = root.getJSONObject(sessionId)
                val ping = BusPing.Companion.fromJSONObject(fields)?.let { p ->
                    p.copy(sessionId = sessionId)
                }
                if (ping != null && !ping.isStale(now)) result.add(ping)
            }
        } catch (e: JSONException) { /* ignore malformed responses */ }
        return result
    }
}
