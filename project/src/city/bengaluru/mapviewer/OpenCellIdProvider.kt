package city.bengaluru.mapviewer

import android.content.Context
import java.io.BufferedReader
import java.io.File
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * OpenCellId API client for cell tower geolocation.
 *
 * Reads the API key from BuildConfig.OPENCELLID_API_KEY (configured in local.properties or
 * Gradle buildConfigField). No secret is hardcoded. Maintains an in-memory + disk cache keyed by
 * (mcc, mnc, lac/tac, cid) so repeated pings on the same cell tower don't burn API quota.
 */
class OpenCellIdProvider(
    private val context: Context,
    private val apiKey: String?,
    private val cacheDir: File
) : CellGeolocationProvider {

    override val name: String = "OpenCellId"

    // In-memory cache: "mcc|mnc|lac|cid" -> CellLocation
    private val memoryCache = ConcurrentHashMap<String, CellLocation>()

    // Disk cache loaded at init
    private val diskCache = ConcurrentHashMap<String, CellLocation>()

    init {
        loadDiskCache()
    }

    override fun locate(mcc: Int, mnc: Int, lacOrTac: Int, cid: Int): CellLocation? {
        val key = "$mcc|$mnc|$lacOrTac|$cid"
        memoryCache[key]?.let { return it }
        diskCache[key]?.let { return it }

        if (apiKey.isNullOrBlank()) return null

        val result = try {
            queryApi(mcc, mnc, lacOrTac, cid)
        } catch (e: Exception) {
            null
        }
        result?.let {
            memoryCache[key] = it
            writeDiskCache(key, it)
        }
        return result
    }

    private fun queryApi(mcc: Int, mnc: Int, lacOrTac: Int, cid: Int): CellLocation? {
        // OpenCellId /cell/get endpoint (POST, JSON body)
        val url = URL("https://opencellid.org/cell/get")
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 5000
        conn.readTimeout = 8000
        conn.addRequestProperty("Content-Type", "application/json")
        conn.addRequestProperty("Accept", "application/json")

        val body = "{\"key\":\"$apiKey\",\"mcc\":$mcc,\"mnc\":$mnc,\"lac\":$lacOrTac,\"cellId\":$cid,\"format\":\"json\"}"
        conn.outputStream.use { out: OutputStream -> out.write(body.toByteArray()) }

        val responseCode = conn.responseCode
        if (responseCode != 200) return null

        val response = conn.inputStream.bufferedReader().use { it.readText() }
        val lat = tryParseDouble(response, "\"lat\":")
        val lng = tryParseDouble(response, "\"lon\":")
        val acc = tryParseFloat(response, "\"accuracy\":", 1000f)
        if (lat == null || lng == null) return null
        return CellLocation(lat!!, lng!!, acc)
    }

    private fun tryParseDouble(json: String, key: String): Double? {
        val idx = json.indexOf(key)
        if (idx < 0) return null
        val start = idx + key.length
        var end = start
        while (end < json.length && (json[end].isDigit() || json[end] == '.' || json[end] == '-')) end++
        return json.substring(start, end).toDoubleOrNull()
    }

    private fun tryParseFloat(json: String, key: String, default: Float): Float {
        return tryParseDouble(json, key)?.toFloat() ?: default
    }

    private fun loadDiskCache() {
        cacheDir.listFiles()?.forEach { file ->
            try {
                val content = file.bufferedReader().use { it.readText() }
                val parts = content.split("|", limit = 4)
                if (parts.size == 4) {
                    val key = parts[0]
                    val lat = parts[1].toDoubleOrNull()
                    val lng = parts[2].toDoubleOrNull()
                    val acc = parts[3].toFloatOrNull() ?: 1000f
                    if (lat != null && lng != null) {
                        diskCache[key] = CellLocation(lat, lng, acc)
                    }
                }
            } catch (_: Exception) { /* ignore corrupt cache entries */ }
        }
    }

    private fun writeDiskCache(key: String, loc: CellLocation) {
        try {
            val cacheSubDir = File(cacheDir, "opencellid_cache")
            cacheSubDir.mkdirs()
            val file = File(cacheSubDir, key.replace("|", "_"))
            file.bufferedWriter().use { it.write("$key|${loc.lat}|${loc.lng}|${loc.accuracyMeters}") }
        } catch (_: Exception) { /* ignore */ }
    }
}
