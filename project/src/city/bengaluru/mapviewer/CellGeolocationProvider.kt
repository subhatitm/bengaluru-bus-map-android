package city.bengaluru.mapviewer

/** Resolves a cell tower identity to a geographic location. */
interface CellGeolocationProvider {
    /** Resolves (mcc, mnc, lac/tac, cid) to (lat, lng, accuracyMeters). Returns null if unresolved. */
    fun locate(mcc: Int, mnc: Int, lacOrTac: Int, cid: Int): CellLocation?

    /** Human-readable provider name for status messages. */
    val name: String
}

data class CellLocation(
    val lat: Double,
    val lng: Double,
    val accuracyMeters: Float
)
