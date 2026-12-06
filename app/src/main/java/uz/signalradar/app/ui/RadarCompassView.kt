package uz.signalradar.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import uz.signalradar.app.model.SignalUtils
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class RadarCompassView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        const val SECTOR_COUNT = 16
        private const val SECTOR_ANGLE = 360f / SECTOR_COUNT
    }

    // Stores highest observed score (0..100) per 22.5-degree sector; -1 means not scanned yet
    private val sectorScores = IntArray(SECTOR_COUNT) { -1 }
    private val sectorDbms = IntArray(SECTOR_COUNT) { -140 }

    private var currentAzimuth: Int = 0
    private var liveScore: Int = 0
    private var liveDbm: Int = -120
    private var targetAzimuth: Int? = null // Non-null when guiding user to a saved spot

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.parseColor("#243554")
    }

    private val outerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = Color.parseColor("#334B75")
    }

    private val bgFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#0D1526")
    }

    private val sectorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val sectorStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.parseColor("#16233B")
    }

    private val pointerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#22D3EE")
    }

    private val bestArrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#10B981")
    }

    private val targetArrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FACC15")
    }

    private val cardinalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textSize = 30f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val northPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22D3EE")
        textSize = 34f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val centerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#0B1120")
    }

    private val centerScorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 68f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val centerDbmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textSize = 28f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }

    private val ovalRect = RectF()
    private val arrowPath = Path()

    fun updateLive(azimuth: Int, score: Int, dbm: Int, recordSector: Boolean) {
        currentAzimuth = ((azimuth % 360) + 360) % 360
        liveScore = score.coerceIn(0, 100)
        liveDbm = dbm

        if (recordSector && score > 0) {
            val idx = ((currentAzimuth + (SECTOR_ANGLE / 2f)) / SECTOR_ANGLE).toInt() % SECTOR_COUNT
            if (sectorScores[idx] < 0) {
                sectorScores[idx] = liveScore
                sectorDbms[idx] = dbm
            } else {
                // Blend smoothly toward current reading while preserving peak responsiveness
                sectorScores[idx] = ((sectorScores[idx] * 0.6f) + (liveScore * 0.4f)).toInt()
                sectorDbms[idx] = ((sectorDbms[idx] * 0.6f) + (dbm * 0.4f)).toInt()
            }
        }
        invalidate()
    }

    fun setTargetDirection(azimuth: Int?) {
        targetAzimuth = azimuth
        invalidate()
    }

    fun clearSectors() {
        for (i in sectorScores.indices) {
            sectorScores[i] = -1
            sectorDbms[i] = -140
        }
        invalidate()
    }

    fun getBestScannedSector(): Pair<Int, Int>? {
        var bestIdx = -1
        var bestScore = -1
        for (i in sectorScores.indices) {
            if (sectorScores[i] > bestScore) {
                bestScore = sectorScores[i]
                bestIdx = i
            }
        }
        if (bestIdx < 0 || bestScore <= 0) return null
        val bestAngle = (bestIdx * SECTOR_ANGLE).toInt() % 360
        return Pair(bestAngle, sectorDbms[bestIdx])
    }

    fun getScannedSectorCount(): Int = sectorScores.count { it >= 0 }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val maxRadius = (min(width, height) / 2f) - 44f
        if (maxRadius <= 40f) return

        val innerRadius = maxRadius * 0.34f

        // Background dial
        canvas.drawCircle(cx, cy, maxRadius, bgFillPaint)

        // Draw sectors rotated opposite to phone azimuth so physical directions stay aligned
        canvas.save()
        canvas.rotate(-currentAzimuth.toFloat(), cx, cy)

        for (i in 0 until SECTOR_COUNT) {
            val score = sectorScores[i]
            val startDeg = -90f + (i * SECTOR_ANGLE) - (SECTOR_ANGLE / 2f)

            if (score >= 0) {
                val frac = (score / 100f).coerceIn(0.18f, 1f)
                val r = innerRadius + (maxRadius - innerRadius) * frac
                ovalRect.set(cx - r, cy - r, cx + r, cy + r)
                val baseColor = SignalUtils.scoreToColorHex(score)
                sectorPaint.color = Color.argb(
                    165,
                    Color.red(baseColor),
                    Color.green(baseColor),
                    Color.blue(baseColor)
                )
                canvas.drawArc(ovalRect, startDeg, SECTOR_ANGLE, true, sectorPaint)
            }

            // Sector divider line
            val rad = Math.toRadians(startDeg.toDouble())
            canvas.drawLine(
                cx + (innerRadius * cos(rad)).toFloat(),
                cy + (innerRadius * sin(rad)).toFloat(),
                cx + (maxRadius * cos(rad)).toFloat(),
                cy + (maxRadius * sin(rad)).toFloat(),
                sectorStrokePaint
            )
        }

        // Concentric reference rings
        canvas.drawCircle(cx, cy, maxRadius * 0.55f, ringPaint)
        canvas.drawCircle(cx, cy, maxRadius * 0.78f, ringPaint)
        canvas.drawCircle(cx, cy, maxRadius, outerRingPaint)

        // Best scanned direction marker (emerald beacon)
        val best = getBestScannedSector()
        if (best != null && targetAzimuth == null) {
            drawDirectionBeacon(canvas, cx, cy, maxRadius, best.first.toFloat(), bestArrowPaint)
        }

        // Guided target direction marker (gold beacon)
        targetAzimuth?.let { targetDeg ->
            drawDirectionBeacon(canvas, cx, cy, maxRadius, targetDeg.toFloat(), targetArrowPaint)
        }

        // Cardinal letters
        val labelRadius = maxRadius + 28f
        drawCardinal(canvas, cx, cy, labelRadius, 0f, "SH", northPaint)
        drawCardinal(canvas, cx, cy, labelRadius, 90f, "SHQ", cardinalPaint)
        drawCardinal(canvas, cx, cy, labelRadius, 180f, "J", cardinalPaint)
        drawCardinal(canvas, cx, cy, labelRadius, 270f, "G'", cardinalPaint)

        canvas.restore()

        // Fixed top pointer (where phone is currently pointing)
        arrowPath.reset()
        arrowPath.moveTo(cx, cy - maxRadius - 14f)
        arrowPath.lineTo(cx - 14f, cy - maxRadius + 10f)
        arrowPath.lineTo(cx + 14f, cy - maxRadius + 10f)
        arrowPath.close()
        canvas.drawPath(arrowPath, pointerPaint)

        // Center hub
        canvas.drawCircle(cx, cy, innerRadius, centerBgPaint)
        val liveColor = SignalUtils.scoreToColorHex(liveScore)
        outerRingPaint.color = liveColor
        canvas.drawCircle(cx, cy, innerRadius, outerRingPaint)
        outerRingPaint.color = Color.parseColor("#334B75")

        centerScorePaint.color = liveColor
        canvas.drawText("$liveScore", cx, cy + 12f, centerScorePaint)
        val dbmLabel = if (liveDbm > -135 && liveDbm < 0) "$liveDbm dBm" else "-- dBm"
        canvas.drawText(dbmLabel, cx, cy + 48f, centerDbmPaint)
    }

    private fun drawDirectionBeacon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        angleDeg: Float,
        paint: Paint
    ) {
        canvas.save()
        canvas.rotate(angleDeg, cx, cy)
        arrowPath.reset()
        arrowPath.moveTo(cx, cy - radius + 4f)
        arrowPath.lineTo(cx - 16f, cy - radius + 34f)
        arrowPath.lineTo(cx + 16f, cy - radius + 34f)
        arrowPath.close()
        canvas.drawPath(arrowPath, paint)
        canvas.restore()
    }

    private fun drawCardinal(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        angleDeg: Float,
        label: String,
        paint: Paint
    ) {
        val rad = Math.toRadians((angleDeg - 90f).toDouble())
        val x = cx + (radius * cos(rad)).toFloat()
        val y = cy + (radius * sin(rad)).toFloat() + 10f
        canvas.drawText(label, x, y, paint)
    }
}
