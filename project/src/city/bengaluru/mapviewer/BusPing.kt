package city.bengaluru.mapviewer

/** A single crowdsourced bus location ping. Zero PII: sessionId is a random ephemeral UUID. */
data class BusPing(
    val sessionId: String,
    val routeNo: String,
    val direction: String?,
    val lat: Double,
    val lng: Double,
    val accuracyMeters: Float,
    val source: String, // "GPS" | "CELL_TOWER"
    val updatedAtEpochMs: Long
) {
    companion object {
        const val SOURCE_GPS = "GPS"
        const val SOURCE_CELL_TOWER = "CELL_TOWER"
        // A ping is considered stale after 5 minutes.
        const val STALE_AFTER_MS = 5L * 60_000L

        fun fromMap(map: Map<String, Any?>): BusPing? {
            return try {
                BusPing(
                    sessionId = map["sessionId"] as? String ?: return null,
                    routeNo = map["routeNo"] as? String ?: return null,
                    direction = map["direction"] as? String,
                    lat = (map["lat"] as? Number)?.toDouble() ?: return null,
                    lng = (map["lng"] as? Number)?.toDouble() ?: return null,
                    accuracyMeters = (map["accuracyMeters"] as? Number)?.toFloat() ?: 0f,
                    source = map["source"] as? String ?: SOURCE_GPS,
                    updatedAtEpochMs = (map["updatedAtEpochMs"] as? Number)?.toLong() ?: return null
                )
            } catch (_: Exception) {
                null
            }
        }

        fun fromJSONObject(json: org.json.JSONObject): BusPing? {
            return try {
                BusPing(
                    sessionId = json.optString("sessionId") ?: return null,
                    routeNo = json.optString("routeNo") ?: return null,
                    direction = json.optString("direction", null),
                    lat = json.optDouble("lat", Double.NaN).takeIf { it.isFinite() } ?: return null,
                    lng = json.optDouble("lng", Double.NaN).takeIf { it.isFinite() } ?: return null,
                    accuracyMeters = (json.optDouble("accuracyMeters", 0.0).takeIf { it.isFinite() } ?: 0.0).toFloat(),
                    source = json.optString("source", SOURCE_GPS),
                    updatedAtEpochMs = json.optLong("updatedAtEpochMs", 0L).takeIf { it > 0 } ?: return null
                )
            } catch (_: Exception) {
                null
            }
        }
    }

    fun isStale(now: Long = System.currentTimeMillis()): Boolean =
        now - updatedAtEpochMs >= STALE_AFTER_MS

    fun toMap(): Map<String, Any?> =
        mapOf(
            "sessionId" to sessionId,
            "routeNo" to routeNo,
            "direction" to direction,
            "lat" to lat,
            "lng" to lng,
            "accuracyMeters" to (accuracyMeters as Double),
            "source" to source,
            "updatedAtEpochMs" to updatedAtEpochMs
        )
}
