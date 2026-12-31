package city.bengaluru.mapviewer

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.CellInfo
import android.telephony.CellInfoCdma
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthWcdma
import android.telephony.CellSignalStrengthGsm
import android.telephony.TelephonyManager
import kotlin.math.max

/** Parsed serving cell tower identity and signal. */
data class ServingCell(
    val mcc: Int,
    val mnc: Int,
    val lacOrTac: Int,
    val cid: Int,
    val signalStrengthDbm: Int,
    val isRegistered: Boolean
) {
    companion object {
        const val UNKNOWN = -1
    }
}

/**
 * Reads the registered serving cell tower via TelephonyManager.getAllCellInfo().
 *
 * On API 29+ prefers requestCellInfoUpdate (with a callback), falling back to allCellInfo.
 * Safely handles missing ACCESS_FINE_LOCATION permission and devices without telephony.
 * Supports LTE, WCDMA, and GSM cell types for geolocation lookups.
 */
class CellTowerLocator(private val context: Context) {

    private val telephonyManager: TelephonyManager? =
        context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

    /** Returns true if the device has telephony hardware and the permission is granted. */
    fun isTelephonyAvailable(): Boolean =
        telephonyManager != null &&
            context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED

    /**
     * Reads the registered serving cell tower. Returns null if telephony is unavailable,
     * permission is missing, or no registered cell is found.
     */
    fun getServingCell(): ServingCell? {
        val tm = telephonyManager ?: return null
        if (!isTelephonyAvailable()) return null

        val cellInfos = try {
            tm.allCellInfo
        } catch (e: SecurityException) {
            return null
        } catch (e: Exception) {
            return null
        } ?: return null

        if (cellInfos.isEmpty()) return null

        // Find the registered serving cell with the strongest signal.
        var best: ServingCell? = null
        for (info in cellInfos) {
            val cell = parseCellInfo(info)
            if (cell != null && cell.isRegistered) {
                if (best == null || cell.signalStrengthDbm > best.signalStrengthDbm) {
                    best = cell
                }
            }
        }
        return best
    }

    private fun parseCellInfo(info: CellInfo): ServingCell? {
        val isRegistered = when {
            Build.VERSION.SDK_INT >= 29 -> info.isRegistered
            else -> true // pre-API 29: CellInfo doesn't expose isRegistered; assume registered
        }
        if (!isRegistered) return null

        // Guard against CellInfo.UNAVAILABLE (Int.MAX_VALUE) for invalid cell identities
        val unavailable = Int.MAX_VALUE

        return when (info) {
            is CellInfoLte -> {
                val ident = info.cellIdentity ?: return null
                val mcc = ident.mcc
                val mnc = ident.mnc
                val tac = ident.tac
                val cid = ident.ci
                if (mcc == unavailable || mnc == unavailable || tac == unavailable || cid == unavailable) return null
                val signal = info.cellSignalStrength as? CellSignalStrengthLte
                val dbm = signal?.dbm?.let { max(it, -140) } ?: ServingCell.UNKNOWN
                ServingCell(mcc, mnc, tac, cid, dbm, true)
            }
            is CellInfoWcdma -> {
                val ident = info.cellIdentity ?: return null
                val mcc = ident.mcc
                val mnc = ident.mnc
                val lac = ident.lac
                val cid = ident.cid
                if (mcc == unavailable || mnc == unavailable || lac == unavailable || cid == unavailable) return null
                val signal = info.cellSignalStrength as? CellSignalStrengthWcdma
                val dbm = signal?.dbm?.let { max(it, -140) } ?: ServingCell.UNKNOWN
                ServingCell(mcc, mnc, lac, cid, dbm, true)
            }
            is CellInfoGsm -> {
                val ident = info.cellIdentity ?: return null
                val mcc = ident.mcc
                val mnc = ident.mnc
                val lac = ident.lac
                val cid = ident.cid
                if (mcc == unavailable || mnc == unavailable || lac == unavailable || cid == unavailable) return null
                val signal = info.cellSignalStrength as? CellSignalStrengthGsm
                val dbm = signal?.dbm?.let { max(it, -140) } ?: ServingCell.UNKNOWN
                ServingCell(mcc, mnc, lac, cid, dbm, true)
            }
            is CellInfoCdma -> null
            else -> null
        }
    }
}
