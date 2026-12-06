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
import uz.signalradar.app.model.RoomSpot
import uz.signalradar.app.model.SignalUtils
import kotlin.math.cos
import kotlin.math.sin

class HouseMapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    data class RoomZone(
        val name: String,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    )

    // Normalized (0..1) approximate floor plan layout of a typical home/apartment
    private val rooms = listOf(
        RoomZone("Balkon / Deraza", 0.05f, 0.06f, 0.95f, 0.24f),
        RoomZone("Mehmonxona", 0.05f, 0.24f, 0.54f, 0.62f),
        RoomZone("Yotoqxona", 0.54f, 0.24f, 0.95f, 0.62f),
        RoomZone("Oshxona", 0.05f, 0.62f, 0.48f, 0.94f),
        RoomZone("Koridor / Stol", 0.48f, 0.62f, 0.95f, 0.94f)
    )

    private var spots: List<RoomSpot> = emptyList()
    private var selectedX: Float = 0.28f
    private var selectedY: Float = 0.15f
    private var hasUserSelection: Boolean = false
    private var activeGuideId: String? = null

    var onPointSelected: ((x: Float, y: Float, suggestedRoom: String) -> Unit)? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0A1222")
        style = Paint.Style.FILL
    }

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#16233B")
        strokeWidth = 1.5f
    }

    private val roomFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#101C33")
        style = Paint.Style.FILL
    }

    private val wallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3B5580")
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    private val windowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22D3EE")
        style = Paint.Style.STROKE
        strokeWidth = 7f
    }

    private val roomLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        textSize = 26f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val heatPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val pinFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val pinStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    private val winnerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#10B981")
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }

    private val selectRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22D3EE")
        style = Paint.Style.STROKE
        strokeWidth = 4f
        pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
    }

    private val pinTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 24f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val winnerBannerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D9064E3B")
        style = Paint.Style.FILL
    }

    private val winnerBannerText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6EE7B7")
        textSize = 23f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FACC15")
        style = Paint.Style.FILL
    }

    private val rect = RectF()
    private val arrowPath = Path()

    fun setSpots(newSpots: List<RoomSpot>, guidingId: String?) {
        spots = newSpots
        activeGuideId = guidingId
        invalidate()
    }

    fun getSelectedCoords(fallbackName: String): Pair<Float, Float> {
        if (hasUserSelection) {
            return Pair(selectedX, selectedY)
        }
        return defaultCoordsForName(fallbackName)
    }

    fun selectPresetByName(name: String) {
        val (x, y) = defaultCoordsForName(name)
        selectedX = x
        selectedY = y
        hasUserSelection = true
        invalidate()
    }

    private fun defaultCoordsForName(name: String): Pair<Float, Float> {
        val lower = name.lowercase()
        return when {
            lower.contains("balkon") -> Pair(0.70f, 0.15f)
            lower.contains("deraza") -> Pair(0.28f, 0.15f)
            lower.contains("mehmon") -> Pair(0.30f, 0.43f)
            lower.contains("yotoq") -> Pair(0.75f, 0.43f)
            lower.contains("oshxona") -> Pair(0.26f, 0.78f)
            lower.contains("stol") || lower.contains("koridor") -> Pair(0.72f, 0.78f)
            else -> Pair(0.50f, 0.48f)
        }
    }

    private fun findRoomAt(nx: Float, ny: Float): String {
        for (r in rooms) {
            if (nx in r.left..r.right && ny in r.top..r.bottom) {
                return r.name
            }
        }
        return "Uy ichi"
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) {
            parent?.requestDisallowInterceptTouchEvent(true)
            val w = width.toFloat().coerceAtLeast(1f)
            val h = height.toFloat().coerceAtLeast(1f)
            selectedX = (event.x / w).coerceIn(0.08f, 0.92f)
            selectedY = (event.y / h).coerceIn(0.09f, 0.91f)
            hasUserSelection = true
            val roomName = findRoomAt(selectedX, selectedY)
            onPointSelected?.invoke(selectedX, selectedY, roomName)
            invalidate()
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Background
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, 22f, 22f, bgPaint)

        // Subtle blueprint grid
        val step = 36f
        var gx = step
        while (gx < w) {
            canvas.drawLine(gx, 0f, gx, h, gridPaint)
            gx += step
        }
        var gy = step
        while (gy < h) {
            canvas.drawLine(0f, gy, w, gy, gridPaint)
            gy += step
        }

        // Draw rooms
        for (r in rooms) {
            rect.set(r.left * w, r.top * h, r.right * w, r.bottom * h)
            canvas.drawRect(rect, roomFillPaint)
            canvas.drawRect(rect, wallPaint)
            canvas.drawText(
                r.name,
                rect.centerX(),
                rect.top + 32f,
                roomLabelPaint
            )
        }

        // Draw cyan window bars along the top outer wall
        canvas.drawLine(w * 0.14f, h * 0.06f, w * 0.42f, h * 0.06f, windowPaint)
        canvas.drawLine(w * 0.58f, h * 0.06f, w * 0.86f, h * 0.06f, windowPaint)

        // Draw signal heatmap auras for all scanned spots
        for (spot in spots) {
            val (nx, ny) = if (spot.mapX in 0f..1f && spot.mapY in 0f..1f) {
                Pair(spot.mapX, spot.mapY)
            } else {
                defaultCoordsForName(spot.name)
            }
            val cx = nx * w
            val cy = ny * h
            val color = SignalUtils.scoreToColorHex(spot.score)
            val radius = (w * 0.22f).coerceIn(75f, 155f)
            heatPaint.shader = RadialGradient(
                cx, cy, radius,
                Color.argb(135, Color.red(color), Color.green(color), Color.blue(color)),
                Color.argb(0, Color.red(color), Color.green(color), Color.blue(color)),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius, heatPaint)
        }
        heatPaint.shader = null

        // Draw pins for each scanned spot
        val bestSpot = spots.firstOrNull()
        for (spot in spots) {
            val (nx, ny) = if (spot.mapX in 0f..1f && spot.mapY in 0f..1f) {
                Pair(spot.mapX, spot.mapY)
            } else {
                defaultCoordsForName(spot.name)
            }
            val cx = nx * w
            val cy = ny * h
            val isWinner = spot.id == bestSpot?.id
            val isGuiding = spot.id == activeGuideId
            val color = SignalUtils.scoreToColorHex(spot.score)

            if (isWinner) {
                canvas.drawCircle(cx, cy, 34f, winnerRingPaint)
            }

            // Direction arrow showing best orientation at this spot
            drawMiniDirectionArrow(canvas, cx, cy, 38f, spot.bestAzimuth.toFloat())

            // Pin circle
            pinFillPaint.color = color
            val pinR = if (isWinner || isGuiding) 24f else 19f
            canvas.drawCircle(cx, cy, pinR, pinFillPaint)
            canvas.drawCircle(cx, cy, pinR, pinStrokePaint)

            // Score inside pin
            pinTextPaint.textSize = if (isWinner) 24f else 20f
            canvas.drawText("${spot.score}", cx, cy + 8f, pinTextPaint)

            // Winner callout banner
            if (isWinner) {
                val label = "🏆 SHU YERGA QO'YING (${spot.bestAzimuth}°)"
                val textW = winnerBannerText.measureText(label)
                val bx = cx.coerceIn(textW / 2f + 16f, w - textW / 2f - 16f)
                val by = if (cy > h * 0.28f) cy - 50f else cy + 62f
                rect.set(bx - textW / 2f - 14f, by - 24f, bx + textW / 2f + 14f, by + 10f)
                canvas.drawRoundRect(rect, 12f, 12f, winnerBannerBg)
                canvas.drawText(label, bx, by, winnerBannerText)
            }
        }

        // Draw user's current tap cursor (where next scan will be pinned)
        if (hasUserSelection) {
            val sx = selectedX * w
            val sy = selectedY * h
            canvas.drawCircle(sx, sy, 22f, selectRingPaint)
            pinFillPaint.color = Color.parseColor("#22D3EE")
            canvas.drawCircle(sx, sy, 7f, pinFillPaint)
        }
    }

    private fun drawMiniDirectionArrow(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        dist: Float,
        azimuthDeg: Float
    ) {
        val rad = Math.toRadians((azimuthDeg - 90f).toDouble())
        val tipX = cx + (dist * cos(rad)).toFloat()
        val tipY = cy + (dist * sin(rad)).toFloat()

        val leftRad = Math.toRadians((azimuthDeg - 90f - 28f).toDouble())
        val rightRad = Math.toRadians((azimuthDeg - 90f + 28f).toDouble())
        val baseDist = dist - 14f

        arrowPath.reset()
        arrowPath.moveTo(tipX, tipY)
        arrowPath.lineTo(
            cx + (baseDist * cos(leftRad)).toFloat(),
            cy + (baseDist * sin(leftRad)).toFloat()
        )
        arrowPath.lineTo(
            cx + (baseDist * cos(rightRad)).toFloat(),
            cy + (baseDist * sin(rightRad)).toFloat()
        )
        arrowPath.close()
        canvas.drawPath(arrowPath, arrowPaint)
    }
}
