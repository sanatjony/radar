package uz.signalradar.app.model

import kotlin.math.roundToInt

enum class NetworkMode(val labelUz: String) {
    AUTO("Avto"),
    CELLULAR("Mobil 4G/5G"),
    WIFI("Wi-Fi")
}

data class SignalReading(
    val activeType: NetworkMode,
    val dbm: Int,
    val score: Int,
    val networkLabel: String,
    val operatorOrSsid: String,
    val detailText: String,
    val isAvailable: Boolean = true
)

data class SpeedResult(
    val pingMs: Int,
    val downloadMbps: Double,
    val success: Boolean
)

data class HeatmapSample(
    val x: Float,
    val y: Float,
    val dbm: Int,
    val score: Int,
    val azimuth: Int
)

data class RoomSpot(
    val id: String,
    val name: String,
    val modeLabel: String,
    val avgDbm: Int,
    val bestDbm: Int,
    val bestAzimuth: Int,
    val pingMs: Int,
    val downloadMbps: Double,
    val score: Int,
    val timestamp: Long,
    val mapX: Float = -1f,
    val mapY: Float = -1f
)

object SignalUtils {

    fun dbmToScore(dbm: Int, isWifi: Boolean): Int {
        if (dbm <= -140 || dbm >= 0) return 0
        return if (isWifi) {
            // Wi-Fi RSSI: -35 dBm (100%) to -92 dBm (0%)
            (((dbm + 92).toFloat() / 57f) * 100f).roundToInt().coerceIn(0, 100)
        } else {
            // Cellular RSRP: -70 dBm (100%) to -125 dBm (0%)
            (((dbm + 125).toFloat() / 55f) * 100f).roundToInt().coerceIn(0, 100)
        }
    }

    fun computeCombinedScore(signalScore: Int, pingMs: Int, downloadMbps: Double, speedOk: Boolean): Int {
        if (!speedOk) return signalScore
        val speedScore = when {
            downloadMbps >= 50.0 -> 100
            downloadMbps >= 25.0 -> 85 + ((downloadMbps - 25.0) / 25.0 * 15.0).roundToInt()
            downloadMbps >= 10.0 -> 65 + ((downloadMbps - 10.0) / 15.0 * 20.0).roundToInt()
            downloadMbps >= 3.0 -> 40 + ((downloadMbps - 3.0) / 7.0 * 25.0).roundToInt()
            downloadMbps > 0.0 -> (downloadMbps / 3.0 * 40.0).roundToInt()
            else -> 0
        }.coerceIn(0, 100)

        val pingScore = when {
            pingMs <= 0 -> 50
            pingMs <= 30 -> 100
            pingMs <= 60 -> 80
            pingMs <= 110 -> 60
            pingMs <= 200 -> 35
            else -> 15
        }

        // Weighted: 45% signal dBm, 40% real download speed, 15% ping latency
        return (signalScore * 0.45 + speedScore * 0.40 + pingScore * 0.15)
            .roundToInt()
            .coerceIn(0, 100)
    }

    fun scoreToGradeUz(score: Int): String = when {
        score >= 80 -> "🔥 MOSHNI"
        score >= 60 -> "✅ YAXSHI"
        score >= 40 -> "⚠️ O'RTACHA"
        else -> "❌ RASVO"
    }

    fun scoreToColorHex(score: Int): Int = when {
        score >= 80 -> 0xFF10B981.toInt() // Emerald
        score >= 60 -> 0xFF84CC16.toInt() // Lime
        score >= 40 -> 0xFFF59E0B.toInt() // Amber
        else -> 0xFFEF4444.toInt()        // Red
    }

    fun azimuthToDirectionUz(deg: Int): String {
        val norm = ((deg % 360) + 360) % 360
        return when {
            norm < 23 || norm >= 338 -> "Shimol"
            norm < 68 -> "Shimoli-sharq"
            norm < 113 -> "Sharq"
            norm < 158 -> "Janubi-sharq"
            norm < 203 -> "Janub"
            norm < 248 -> "Janubi-g'arb"
            norm < 293 -> "G'arb"
            else -> "Shimoli-g'arb"
        }
    }

    fun angleDifference(a: Int, b: Int): Int {
        val diff = ((a - b + 540) % 360) - 180
        return kotlin.math.abs(diff)
    }
}
