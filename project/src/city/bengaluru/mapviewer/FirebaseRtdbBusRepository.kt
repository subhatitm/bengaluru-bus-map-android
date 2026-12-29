package city.bengaluru.mapviewer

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

    override val isConfigured: Boolean = backendUrl?.isNotEmpty() == true

    override fun publishBusPing(ping: BusPing) {
        if (!isConfigured) return
        try {
            val url = URL("$backendUrl/${ping.sessionId}.json")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "PUT"
            conn.doOutput = true
            conn.connectTimeout = 5000
            conn.readTimeout = 8000
            conn.addRequestProperty("Content-Type", "application/json")
            val jsonMap = ping.toMap()
            val jsonParts = jsonMap.entries.joinToString(",") { entry ->
                "\"${entry.key}\":${jsonValue(entry.value)}"
            }
            val json = "{$jsonParts}"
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
            val url = URL("$backendUrl.json?orderBy=\"updatedAtEpochMs\"&limitToLast=1000")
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
            // The Firebase response is a map of sessionId -> BusPing fields
            val entries = parseFlatMap(json)
            for ((sessionId, fields) in entries) {
                if (fields !is Map<*, *>) continue
                val ping = BusPing.Companion.fromMap(fields as Map<String, Any?>)?.let { p ->
                    p.copy(sessionId = sessionId)
                }
                if (ping != null && !ping.isStale(now)) result.add(ping)
            }
        } catch (e: Exception) { /* ignore malformed responses */ }
        return result
    }

    // Very small JSON parser for flat maps: {"key1":value1,"key2":value2,...}
    private fun parseFlatMap(json: String): List<Pair<String, Any?>> {
        val result = mutableListOf<Pair<String, Any?>>()
        val trimmed = json.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return result
        val inner = trimmed.substring(1, trimmed.length - 1).trim()
        if (inner.isEmpty()) return result

        // Split by top-level commas (respecting quotes)
        var current = StringBuilder()
        var inString = false
        var escape = false
        val segments = mutableListOf<String>()
        for (ch in inner) {
            if (escape) { current.append(ch); escape = false; continue }
            if (ch == '\\') { escape = true; current.append(ch); continue }
            if (ch == '"') { inString = !inString; current.append(ch); continue }
            if (ch == ',' && !inString) { segments.add(current.toString()); current = StringBuilder(); continue }
            current.append(ch)
        }
        segments.add(current.toString())

        for (segment in segments) {
            val colonIdx = segment.indexOf(':')
            if (colonIdx < 0) continue
            val key = segment.substring(0, colonIdx).trim().removeSurrounding("\"")
            val value = segment.substring(colonIdx + 1).trim()
            result.add(key to parseJsonValue(value))
        }
        return result
    }

    private fun parseJsonValue(value: String): Any? {
        return when {
            value == "null" -> null
            value.startsWith("\"") -> value.removeSurrounding("\"")
            value == "true" -> true
            value == "false" -> false
            else -> value.toDoubleOrNull() ?: value
        }
    }

    private fun jsonValue(v: Any?): String {
        return when (v) {
            null -> "null"
            is String -> "\"${v.replace("\\", "\\\\").replace("\"", "\\\"")}\""
            is Boolean -> v.toString()
            is Number -> v.toString()
            else -> "\"$v\""
        }
    }
}
