package uz.signalradar.app.ui

import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import uz.signalradar.app.databinding.ItemSpotBinding
import uz.signalradar.app.model.RoomSpot
import uz.signalradar.app.model.SignalUtils

class SpotAdapter(
    private val onGuideClick: (RoomSpot) -> Unit,
    private val onDeleteClick: (RoomSpot) -> Unit
) : RecyclerView.Adapter<SpotAdapter.SpotViewHolder>() {

    private val items = mutableListOf<RoomSpot>()
    private var activeGuideId: String? = null

    fun submitList(newItems: List<RoomSpot>, guidingId: String?) {
        items.clear()
        items.addAll(newItems)
        activeGuideId = guidingId
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SpotViewHolder {
        val binding = ItemSpotBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return SpotViewHolder(binding)
    }

    override fun onBindViewHolder(holder: SpotViewHolder, position: Int) {
        holder.bind(items[position], position + 1, items[position].id == activeGuideId)
    }

    override fun getItemCount(): Int = items.size

    inner class SpotViewHolder(private val binding: ItemSpotBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(spot: RoomSpot, rank: Int, isGuiding: Boolean) {
            val rankPrefix = when (rank) {
                1 -> "🏆 #1 "
                2 -> "🥈 #2 "
                3 -> "🥉 #3 "
                else -> "#$rank "
            }
            binding.tvSpotName.text = "$rankPrefix${spot.name}"
            binding.tvSpotScore.text = "${spot.score}"
            binding.tvSpotScore.setTextColor(SignalUtils.scoreToColorHex(spot.score))

            val dirName = SignalUtils.azimuthToDirectionUz(spot.bestAzimuth)
            val speedStr = if (spot.downloadMbps > 0.0) "${spot.downloadMbps} Mbps" else "--"
            val pingStr = if (spot.pingMs > 0) "${spot.pingMs} ms" else "--"

            binding.tvSpotMetrics.text =
                "${spot.modeLabel} • ${spot.bestDbm} dBm • 🧭 $dirName (${spot.bestAzimuth}°)\n" +
                "⚡ Tezlik: $speedStr  •  Ping: $pingStr"

            binding.btnGuide.text = if (isGuiding) "🎯 Yo'naltirilmoqda" else "🧭 O'sha joyga qo'yish"
            binding.btnGuide.setBackgroundColor(
                if (isGuiding) Color.parseColor("#10B981") else Color.parseColor("#1E293B")
            )

            binding.btnGuide.setOnClickListener { onGuideClick(spot) }
            binding.btnDelete.setOnClickListener { onDeleteClick(spot) }
        }
    }
}
