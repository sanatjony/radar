package uz.signalradar.app.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uz.signalradar.app.model.SpeedResult
import java.net.HttpURLConnection
import java.net.URL

object SpeedProbe {

    private val pingUrls = listOf(
        "https://www.google.com/generate_204",
        "https://1.1.1.1/cdn-cgi/trace"
    )

    private val downloadUrls = listOf(
        "https://speed.cloudflare.com/__down?bytes=1500000",
        "https://proof.ovh.net/files/1Mb.dat"
    )

    suspend fun runQuickTest(): SpeedResult = withContext(Dispatchers.IO) {
        val pingMs = measurePingMs()
        val downloadMbps = measureDownloadMbps()
        val ok = pingMs > 0 || downloadMbps > 0.0
        SpeedResult(
            pingMs = if (pingMs > 0) pingMs else 0,
            downloadMbps = downloadMbps,
            success = ok
        )
    }

    private fun measurePingMs(): Int {
        val samples = mutableListOf<Int>()
        for (urlStr in pingUrls) {
            repeat(2) {
                val rtt = singlePing(urlStr)
                if (rtt > 0) samples.add(rtt)
            }
            if (samples.size >= 2) break
        }
        if (samples.isEmpty()) return -1
        samples.sort()
        return samples[samples.size / 2]
    }

    private fun singlePing(urlStr: String): Int {
        var conn: HttpURLConnection? = null
        return try {
            val start = System.nanoTime()
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = 2500
                readTimeout = 2500
                useCaches = false
                setRequestProperty("Connection", "close")
            }
            conn.connect()
            val code = conn.responseCode
            val elapsedMs = ((System.nanoTime() - start) / 1_000_000L).toInt()
            if (code in 200..399) elapsedMs.coerceAtLeast(1) else -1
        } catch (_: Exception) {
            -1
        } finally {
            conn?.disconnect()
        }
    }

    private fun measureDownloadMbps(): Double {
        for (urlStr in downloadUrls) {
            val speed = tryDownload(urlStr)
            if (speed > 0.0) return speed
        }
        return 0.0
    }

    private fun tryDownload(urlStr: String): Double {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3000
                readTimeout = 3000
                useCaches = false
            }
            conn.connect()
            if (conn.responseCode !in 200..299) return 0.0

            val buffer = ByteArray(16 * 1024)
            var totalBytes = 0L
            val startNs = System.nanoTime()
            val maxDurationNs = 2_600_000_000L // Cap at 2.6 seconds for snappy UX

            conn.inputStream.use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    totalBytes += read
                    if (System.nanoTime() - startNs >= maxDurationNs) break
                }
            }

            val elapsedSec = (System.nanoTime() - startNs) / 1_000_000_000.0
            if (elapsedSec <= 0.01 || totalBytes < 4096) return 0.0
            val mbps = (totalBytes * 8.0) / (elapsedSec * 1_000_000.0)
            (kotlin.math.round(mbps * 10.0) / 10.0)
        } catch (_: Exception) {
            0.0
        } finally {
            conn?.disconnect()
        }
    }
}
