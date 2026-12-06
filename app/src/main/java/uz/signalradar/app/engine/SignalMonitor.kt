package uz.signalradar.app.engine

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrengthNr
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import uz.signalradar.app.model.NetworkMode
import uz.signalradar.app.model.SignalReading
import uz.signalradar.app.model.SignalUtils

class SignalMonitor(private val context: Context) {

    private val telephonyManager =
        context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
    private val wifiManager =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    fun hasPermissions(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val phone = ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        return fine && phone
    }

    fun readSignal(requestedMode: NetworkMode): SignalReading {
        val effectiveMode = when (requestedMode) {
            NetworkMode.AUTO -> if (isWifiConnected()) NetworkMode.WIFI else NetworkMode.CELLULAR
            else -> requestedMode
        }
        return if (effectiveMode == NetworkMode.WIFI) {
            readWifiSignal()
        } else {
            readCellularSignal()
        }
    }

    private fun isWifiConnected(): Boolean {
        val network = connectivityManager.activeNetwork ?: return false
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    @Suppress("DEPRECATION")
    private fun readWifiSignal(): SignalReading {
        if (!wifiManager.isWifiEnabled) {
            return SignalReading(
                activeType = NetworkMode.WIFI,
                dbm = -120,
                score = 0,
                networkLabel = "Wi-Fi o'chiq",
                operatorOrSsid = "Ulanmagan",
                detailText = "Wi-Fi ni yoqing",
                isAvailable = false
            )
        }

        val info = wifiManager.connectionInfo
        val rssi = info?.rssi ?: -127
        if (rssi <= -120 || info.networkId == -1) {
            return SignalReading(
                activeType = NetworkMode.WIFI,
                dbm = -120,
                score = 0,
                networkLabel = "Wi-Fi",
                operatorOrSsid = "Ulanmagan",
                detailText = "Routerga ulaning",
                isAvailable = false
            )
        }

        val rawSsid = info.ssid?.replace("\"", "") ?: "Wi-Fi"
        val ssid = if (rawSsid == "<unknown ssid>") "Wi-Fi tarmoq" else rawSsid
        val freq = info.frequency
        val band = when {
            freq >= 5900 -> "6 GHz"
            freq >= 4900 -> "5 GHz"
            freq >= 2400 -> "2.4 GHz"
            else -> ""
        }
        val linkSpeed = info.linkSpeed
        val score = SignalUtils.dbmToScore(rssi, isWifi = true)

        return SignalReading(
            activeType = NetworkMode.WIFI,
            dbm = rssi,
            score = score,
            networkLabel = if (band.isNotEmpty()) "Wi-Fi $band" else "Wi-Fi",
            operatorOrSsid = ssid,
            detailText = "Link: $linkSpeed Mbps • $band",
            isAvailable = true
        )
    }

    @SuppressLint("MissingPermission")
    private fun readCellularSignal(): SignalReading {
        val operator = telephonyManager.networkOperatorName.takeIf { !it.isNullOrBlank() }
            ?: "Mobil tarmoq"

        if (!hasPermissions()) {
            return SignalReading(
                activeType = NetworkMode.CELLULAR,
                dbm = -120,
                score = 0,
                networkLabel = "Ruxsat kerak",
                operatorOrSsid = operator,
                detailText = "Joylashuv va telefon ruxsatini bering",
                isAvailable = false
            )
        }

        try {
            val cells: List<CellInfo>? = telephonyManager.allCellInfo
            val registered = cells?.filter { it.isRegistered }.orEmpty()
            val primary = registered.firstOrNull() ?: cells?.firstOrNull()

            if (primary != null) {
                parseCellInfo(primary, operator)?.let { return it }
            }
        } catch (_: Exception) {
            // Fallback below
        }

        // Fallback to SignalStrength API (Android 10+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val strengths = telephonyManager.signalStrength?.cellSignalStrengths
                val best = strengths?.firstOrNull()
                if (best != null && best.dbm in -140..-30) {
                    val dbm = best.dbm
                    return SignalReading(
                        activeType = NetworkMode.CELLULAR,
                        dbm = dbm,
                        score = SignalUtils.dbmToScore(dbm, isWifi = false),
                        networkLabel = getNetworkTypeLabel(),
                        operatorOrSsid = operator,
                        detailText = "Daraja: ${best.level}/4",
                        isAvailable = true
                    )
                }
            } catch (_: Exception) {
            }
        }

        return SignalReading(
            activeType = NetworkMode.CELLULAR,
            dbm = -125,
            score = 0,
            networkLabel = getNetworkTypeLabel(),
            operatorOrSsid = operator,
            detailText = "Signal topilmadi",
            isAvailable = false
        )
    }

    private fun parseCellInfo(cell: CellInfo, operator: String): SignalReading? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && cell is CellInfoNr) {
            val s = cell.cellSignalStrength as? CellSignalStrengthNr ?: return null
            val dbm = if (s.ssRsrp in -140..-44) s.ssRsrp else s.dbm
            if (dbm !in -145..-30) return null
            val sinr = if (s.ssSinr in -23..40) " • SINR: ${s.ssSinr} dB" else ""
            return SignalReading(
                activeType = NetworkMode.CELLULAR,
                dbm = dbm,
                score = SignalUtils.dbmToScore(dbm, isWifi = false),
                networkLabel = "5G NR",
                operatorOrSsid = operator,
                detailText = "RSRP: $dbm dBm$sinr",
                isAvailable = true
            )
        }

        if (cell is CellInfoLte) {
            val s = cell.cellSignalStrength
            val dbm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && s.rsrp in -140..-44) {
                s.rsrp
            } else {
                s.dbm
            }
            if (dbm !in -145..-30) return null
            val rsrq = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && s.rsrq in -34..3) {
                " • RSRQ: ${s.rsrq}"
            } else ""
            val sinr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && s.rssnr in -20..30) {
                " • SINR: ${s.rssnr} dB"
            } else ""
            return SignalReading(
                activeType = NetworkMode.CELLULAR,
                dbm = dbm,
                score = SignalUtils.dbmToScore(dbm, isWifi = false),
                networkLabel = "4G LTE",
                operatorOrSsid = operator,
                detailText = "RSRP: $dbm dBm$sinr$rsrq",
                isAvailable = true
            )
        }

        if (cell is CellInfoWcdma) {
            val dbm = cell.cellSignalStrength.dbm
            if (dbm !in -145..-30) return null
            return SignalReading(
                activeType = NetworkMode.CELLULAR,
                dbm = dbm,
                score = SignalUtils.dbmToScore(dbm, isWifi = false),
                networkLabel = "3G H+",
                operatorOrSsid = operator,
                detailText = "RSCP: $dbm dBm",
                isAvailable = true
            )
        }

        if (cell is CellInfoGsm) {
            val dbm = cell.cellSignalStrength.dbm
            if (dbm !in -145..-30) return null
            return SignalReading(
                activeType = NetworkMode.CELLULAR,
                dbm = dbm,
                score = SignalUtils.dbmToScore(dbm, isWifi = false),
                networkLabel = "2G GSM",
                operatorOrSsid = operator,
                detailText = "RSSI: $dbm dBm",
                isAvailable = true
            )
        }

        return null
    }

    @SuppressLint("MissingPermission")
    private fun getNetworkTypeLabel(): String {
        return try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                telephonyManager.dataNetworkType
            } else {
                @Suppress("DEPRECATION")
                telephonyManager.networkType
            }
            when (type) {
                TelephonyManager.NETWORK_TYPE_NR -> "5G NR"
                TelephonyManager.NETWORK_TYPE_LTE -> "4G LTE"
                TelephonyManager.NETWORK_TYPE_HSPAP,
                TelephonyManager.NETWORK_TYPE_HSPA,
                TelephonyManager.NETWORK_TYPE_HSDPA,
                TelephonyManager.NETWORK_TYPE_HSUPA,
                TelephonyManager.NETWORK_TYPE_UMTS -> "3G"
                TelephonyManager.NETWORK_TYPE_EDGE,
                TelephonyManager.NETWORK_TYPE_GPRS -> "2G"
                else -> "Mobil"
            }
        } catch (_: Exception) {
            "Mobil"
        }
    }
}
