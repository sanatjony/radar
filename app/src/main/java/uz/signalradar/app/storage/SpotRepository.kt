package uz.signalradar.app.storage

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import uz.signalradar.app.model.RoomSpot

class SpotRepository(context: Context) {

    private val prefs = context.getSharedPreferences("signal_radar_spots", Context.MODE_PRIVATE)

    fun loadAll(): MutableList<RoomSpot> {
        val raw = prefs.getString(KEY_SPOTS, null) ?: return mutableListOf()
        val list = mutableListOf<RoomSpot>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    RoomSpot(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        modeLabel = o.optString("modeLabel"),
                        avgDbm = o.optInt("avgDbm", -100),
                        bestDbm = o.optInt("bestDbm", -100),
                        bestAzimuth = o.optInt("bestAzimuth", 0),
                        pingMs = o.optInt("pingMs", 0),
                        downloadMbps = o.optDouble("downloadMbps", 0.0),
                        score = o.optInt("score", 0),
                        timestamp = o.optLong("timestamp", 0L),
                        mapX = o.optDouble("mapX", -1.0).toFloat(),
                        mapY = o.optDouble("mapY", -1.0).toFloat()
                    )
                )
            }
        } catch (_: Exception) {
        }
        list.sortByDescending { it.score }
        return list
    }

    fun saveAll(spots: List<RoomSpot>) {
        val arr = JSONArray()
        spots.forEach { s ->
            val o = JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("modeLabel", s.modeLabel)
                put("avgDbm", s.avgDbm)
                put("bestDbm", s.bestDbm)
                put("bestAzimuth", s.bestAzimuth)
                put("pingMs", s.pingMs)
                put("downloadMbps", s.downloadMbps)
                put("score", s.score)
                put("timestamp", s.timestamp)
                put("mapX", s.mapX.toDouble())
                put("mapY", s.mapY.toDouble())
            }
            arr.put(o)
        }
        prefs.edit().putString(KEY_SPOTS, arr.toString()).apply()
    }

    companion object {
        private const val KEY_SPOTS = "spots_json"
    }
}
