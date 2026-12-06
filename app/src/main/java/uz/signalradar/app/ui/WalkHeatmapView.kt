package uz.signalradar.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import uz.signalradar.app.model.HeatmapSample
import uz.signalradar.app.model.SignalUtils
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class WalkHeatmapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val samples = mutableListOf<HeatmapSample>()
    private var userX: Float = 0f
    private var userY: Float = 0f
    private var userAzimuth: Int = 0
    private var bestSample: HeatmapSample? = null
    private var targetSample: HeatmapSample? = null

    // World-to-screen transform cache for touch handling
    private var scalePxPerMeter: Float = 42f
    private var worldCenterX: Float = 0f
    private var worldCenterY: Float = 0f

    var onMapTappedWorld: ((wx: Float, wy: Float) -> Unit)? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#08101E")
        style = Paint.Style.FILL
    }

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#14223B")
        strokeWidth = 1.5f
    }

    private val heatPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val pathPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5538BDF8")
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#10B981")
        style = Paint.Style.STROKE
        strokeWidth = 6f
        pathEffect = DashPathEffect(floatArrayOf(16f, 10f), 0f)
    }

    private val userConePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5522D3EE")
        style = Paint.Style.FILL
    }

    private val userDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22D3EE")
        style = Paint.Style.FILL
    }

    private val whiteStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
    }

    private val bestFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#10B981")
        style = Paint.Style.FILL
    }

    private val bestRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6EE7B7")
        style = Paint.Style.STROKE
        strokeWidth = 4.5f
    }

    private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E6052E24")
        style = Paint.Style.FILL
    }

    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6EE7B7")
        textSize = 24f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val pinScorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 22f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        textSize = 28f
        textAlign = Paint.Align.CENTER
    }

    private val rect = RectF()
    private val walkPath = Path()
    private val conePath = Path()

    fun setLivePose(x: Float, y: Float, azimuth: Int) {
        userX = x
        userY = y
        userAzimuth = azimuth
        invalidate()
    }

    fun addSample(sample: HeatmapSample) {
        samples.add(sample)
        val curBest = bestSample
        if (curBest == null ||
            sample.score > curBest.score ||
            (sample.score == curBest.score && sample.dbm > curBest.dbm)
        ) {
            bestSample = sample
        }
        invalidate()
    }

    fun clearAll() {
        samples.clear()
        bestSample = null
        targetSample = null
        userX = 0f
        userY = 0f
        invalidate()
    }

    fun setTarget(sample: HeatmapSample?) {
        targetSample = sample
        invalidate()
    }

    fun getBestSample(): HeatmapSample? = bestSample

    fun getSamples(): List<HeatmapSample> = samples

    fun getZonePercentages(): Triple<Int, Int, Int> {
        if (samples.isEmpty()) return Triple(0, 0, 0)
        val green = samples.count { it.score >= 65 }
        val red = samples.count { it.score < 45 }
        val yellow = samples.size - green - red
        val gPct = (green * 100) / samples.size
        val rPct = (red * 100) / samples.size
        val yPct = (100 - gPct - rPct).coerceAtLeast(0)
        return Triple(gPct, yPct, rPct)
    }

    fun findNearestSample(wx: Float, wy: Float): HeatmapSample? {
        return samples.minByOrNull { hypot((it.x - wx).toDouble(), (it.y - wy).toDouble()) }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
            val cx = width / 2f
            val cy = height / 2f
            val wx = worldCenterX + (event.x - cx) / scalePxPerMeter
            val wy = worldCenterY + (event.y - cy) / scalePxPerMeter
            onMapTappedWorld?.invoke(wx, wy)
            return true
        }
        return super.onTouchEvent(event)
    }

    private fun toScreenX(wx: Float): Float = (width / 2f) + (wx - worldCenterX) * scalePxPerMeter
    private fun toScreenY(wy: Float): Float = (height / 2f) + (wy - worldCenterY) * scalePxPerMeter

    private fun zoneColor(score: Int): Int = when {
        score >= 65 -> Color.parseColor("#10B981") // Bright Green (Yashil - Zo'r)
        score >= 45 -> Color.parseColor("#F59E0B") // Amber (O'rtacha)
        else -> Color.parseColor("#EF4444")        // Bright Red (Qizil - Rasvo)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Background
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, 22f, 22f, bgPaint)

        // Compute dynamic camera bounds
        var minX = userX
        var maxX = userX
        var minY = userY
        var maxY = userY
        for (s in samples) {
            minX = min(minX, s.x)
            maxX = max(maxX, s.x)
            minY = min(minY, s.y)
            maxY = max(maxY, s.y)
        }
        val spanX = max(maxX - minX + 3.0f, 6.0f)
        val spanY = max(maxY - minY + 3.0f, 6.0f)
        worldCenterX = (minX + maxX) / 2f
        worldCenterY = (minY + maxY) / 2f
        scalePxPerMeter = min((w * 0.84f) / spanX, (h * 0.80f) / spanY).coerceIn(14f, 75f)

        // 1-meter blueprint grid
        val startGridX = kotlin.math.floor((worldCenterX - (w / 2f) / scalePxPerMeter).toDouble()).toInt()
        val endGridX = kotlin.math.ceil((worldCenterX + (w / 2f) / scalePxPerMeter).toDouble()).toInt()
        for (gx in startGridX..endGridX) {
            val sx = toScreenX(gx.toFloat())
            canvas.drawLine(sx, 0f, sx, h, gridPaint)
        }
        val startGridY = kotlin.math.floor((worldCenterY - (h / 2f) / scalePxPerMeter).toDouble()).toInt()
        val endGridY = kotlin.math.ceil((worldCenterY + (h / 2f) / scalePxPerMeter).toDouble()).toInt()
        for (gy in startGridY..endGridY) {
            val sy = toScreenY(gy.toFloat())
            canvas.drawLine(0f, sy, w, sy, gridPaint)
        }

        if (samples.isEmpty()) {
            canvas.drawText("▶ Skanerlashni bosing va uyda yuring", w / 2f, h * 0.45f, hintPaint)
            canvas.drawText("Yashil = Zo'r joy  •  Qizil = Rasvo joy", w / 2f, h * 0.56f, hintPaint)
        }

        // Draw continuous Red / Yellow / Green heatmap blobs
        val blobRadius = (scalePxPerMeter * 1.15f).coerceIn(30f, 78f)
        for (s in samples) {
            val sx = toScreenX(s.x)
            val sy = toScreenY(s.y)
            val c = zoneColor(s.score)
            heatPaint.shader = RadialGradient(
                sx, sy, blobRadius,
                Color.argb(165, Color.red(c), Color.green(c), Color.blue(c)),
                Color.argb(0, Color.red(c), Color.green(c), Color.blue(c)),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(sx, sy, blobRadius, heatPaint)
        }
        heatPaint.shader = null

        // Draw walked path trail
        if (samples.size >= 2) {
            walkPath.reset()
            walkPath.moveTo(toScreenX(samples[0].x), toScreenY(samples[0].y))
            for (i in 1 until samples.size) {
                walkPath.lineTo(toScreenX(samples[i].x), toScreenY(samples[i].y))
            }
            canvas.drawPath(walkPath, pathPaint)
        }

        // Draw dashed route line to target green spot when guiding
        targetSample?.let { target ->
            canvas.drawLine(
                toScreenX(userX),
                toScreenY(userY),
                toScreenX(target.x),
                toScreenY(target.y),
                routePaint
            )
        }

        // Highlight Best Green Spot (#1)
        val highlight = targetSample ?: bestSample
        highlight?.let { best ->
            val bx = toScreenX(best.x)
            val by = toScreenY(best.y)
            canvas.drawCircle(bx, by, 30f, bestRingPaint)
            canvas.drawCircle(bx, by, 21f, bestFillPaint)
            canvas.drawCircle(bx, by, 21f, whiteStrokePaint)
            canvas.drawText("${best.score}", bx, by + 7f, pinScorePaint)

            val dirUz = SignalUtils.azimuthToDirectionUz(best.azimuth)
            val label = "🏆 ENG ZO'R JOY • ${best.dbm} dBm ($dirUz)"
            val tw = labelTextPaint.measureText(label)
            val lx = bx.coerceIn(tw / 2f + 16f, w - tw / 2f - 16f)
            val ly = if (by > 80f) by - 44f else by + 56f
            rect.set(lx - tw / 2f - 14f, ly - 24f, lx + tw / 2f + 14f, ly + 10f)
            canvas.drawRoundRect(rect, 12f, 12f, labelBgPaint)
            canvas.drawText(label, lx, ly, labelTextPaint)
        }

        // Draw live user position + compass heading cone
        val ux = toScreenX(userX)
        val uy = toScreenY(userY)
        val coneRadius = 46f
        val leftRad = Math.toRadians((userAzimuth - 90 - 26).toDouble())
        val rightRad = Math.toRadians((userAzimuth - 90 + 26).toDouble())
        conePath.reset()
        conePath.moveTo(ux, uy)
        conePath.lineTo(ux + (coneRadius * cos(leftRad)).toFloat(), uy + (coneRadius * sin(leftRad)).toFloat())
        conePath.lineTo(ux + (coneRadius * cos(rightRad)).toFloat(), uy + (coneRadius * sin(rightRad)).toFloat())
        conePath.close()
        canvas.drawPath(conePath, userConePaint)

        canvas.drawCircle(ux, uy, 13f, userDotPaint)
        canvas.drawCircle(ux, uy, 13f, whiteStrokePaint)
    }
}
