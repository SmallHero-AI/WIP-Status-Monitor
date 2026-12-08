package com.practice.billiardpath.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import com.practice.billiardpath.math.BankPathCalculator
import com.practice.billiardpath.math.BankPathResult
import com.practice.billiardpath.math.Point2D
import com.practice.billiardpath.math.TableBounds
import kotlin.math.hypot

/**
 * Transparent full-screen overlay View drawn above other apps via SYSTEM_ALERT_WINDOW.
 * Supports draggable 4-corner table frame calibration, draggable Cue/Target handles,
 * 1..10 cushion bounce trajectory lines, and mirror-symmetry visualization.
 */
class OverlayCanvasView(context: Context) : View(context) {

    var maxBounces: Int = 3
        set(value) {
            field = value.coerceIn(BankPathCalculator.MIN_BOUNCES, BankPathCalculator.MAX_BOUNCES)
            recalculate()
        }

    var showMirrorGuide: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    var tableEditMode: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    var overlayVisible: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    var touchLocked: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var onStatusChanged: ((String) -> Unit)? = null

    private var tableBounds = TableBounds(120f, 220f, 960f, 660f)
    private var cuePos = Point2D(320f, 480f)
    private var targetPos = Point2D(640f, 350f)
    private var initialized = false
    private var pathResult: BankPathResult? = null

    private enum class Handle {
        NONE, CUE, TARGET, TL, TR, BL, BR
    }

    private var activeHandle = Handle.NONE

    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#AA38BDF8")
        style = Paint.Style.STROKE
        strokeWidth = 3f
        pathEffect = DashPathEffect(floatArrayOf(14f, 8f), 0f)
    }
    private val lockedFramePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3338BDF8")
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }
    private val cornerHandlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.FILL
    }
    private val segmentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4.5f
        strokeCap = Paint.Cap.ROUND
    }
    private val mirrorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#C084FC")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
    }
    private val cueRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val targetRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F59E0B")
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CCFFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC0F172A")
        style = Paint.Style.FILL
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 22f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val bounceColors = intArrayOf(
        Color.parseColor("#38BDF8"),
        Color.parseColor("#22D3EE"),
        Color.parseColor("#34D399"),
        Color.parseColor("#A3E635"),
        Color.parseColor("#FACC15"),
        Color.parseColor("#FB923C"),
        Color.parseColor("#F87171"),
        Color.parseColor("#F472B6"),
        Color.parseColor("#C084FC"),
        Color.parseColor("#818CF8"),
        Color.parseColor("#E2E8F0")
    )

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!initialized && w > 0 && h > 0) {
            val left = w * 0.12f
            val right = w * 0.88f
            val top = h * 0.22f
            val bottom = h * 0.78f
            tableBounds = TableBounds(left, top, right, bottom)
            cuePos = Point2D(left + (right - left) * 0.30f, top + (bottom - top) * 0.60f)
            targetPos = Point2D(left + (right - left) * 0.62f, top + (bottom - top) * 0.35f)
            initialized = true
            recalculate()
        }
    }

    fun getCurrentTableBounds(): TableBounds = tableBounds

    fun setFullScreenBounds() {
        if (width <= 0 || height <= 0) return
        tableBounds = TableBounds(0f, 0f, width.toFloat(), height.toFloat())
        recalculate()
    }

    fun applyDetectedPositions(cue: Point2D?, target: Point2D?) {
        if (cue != null) cuePos = cue
        if (target != null) targetPos = target
        recalculate()
    }

    private fun recalculate() {
        val result = BankPathCalculator.calculateBouncePath(
            cue = cuePos,
            target = targetPos,
            table = tableBounds,
            maxBounces = maxBounces,
            ballRadius = 0f,
            startFromTarget = false
        )
        pathResult = result
        val first = result.segments.firstOrNull()
        if (first != null) {
            onStatusChanged?.invoke(
                String.format(
                    "入射角 %.1f° (%s) | %d 段反彈",
                    first.incidenceAngleDeg,
                    first.hitWall.name,
                    (result.segments.size - 1).coerceAtLeast(0)
                )
            )
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!overlayVisible || !tableBounds.isValid()) return

        // Draw table calibration box
        canvas.drawRect(
            tableBounds.left,
            tableBounds.top,
            tableBounds.right,
            tableBounds.bottom,
            if (tableEditMode && !touchLocked) framePaint else lockedFramePaint
        )

        if (tableEditMode && !touchLocked) {
            val r = 16f
            val inset = 12f
            val maxX = (width.toFloat() - inset).coerceAtLeast(inset)
            val maxY = (height.toFloat() - inset).coerceAtLeast(inset)
            canvas.drawCircle(tableBounds.left.coerceIn(inset, maxX), tableBounds.top.coerceIn(inset, maxY), r, cornerHandlePaint)
            canvas.drawCircle(tableBounds.right.coerceIn(inset, maxX), tableBounds.top.coerceIn(inset, maxY), r, cornerHandlePaint)
            canvas.drawCircle(tableBounds.left.coerceIn(inset, maxX), tableBounds.bottom.coerceIn(inset, maxY), r, cornerHandlePaint)
            canvas.drawCircle(tableBounds.right.coerceIn(inset, maxX), tableBounds.bottom.coerceIn(inset, maxY), r, cornerHandlePaint)
        }

        // Draw calculated bank path segments
        val result = pathResult
        if (result != null) {
            val mg = result.mirrorGuide
            if (showMirrorGuide && mg != null) {
                canvas.drawLine(
                    mg.mirroredOrigin.x, mg.mirroredOrigin.y,
                    mg.bouncePoint.x, mg.bouncePoint.y,
                    mirrorPaint
                )
                canvas.drawLine(
                    mg.bouncePoint.x, mg.bouncePoint.y,
                    mg.unfoldedTargetEnd.x, mg.unfoldedTargetEnd.y,
                    mirrorPaint
                )
            }

            for (seg in result.segments) {
                segmentPaint.color = bounceColors[seg.segmentIndex % bounceColors.size]
                canvas.drawLine(seg.start.x, seg.start.y, seg.end.x, seg.end.y, segmentPaint)
            }

            for (i in 0 until (result.segments.size - 1)) {
                val pt = result.segments[i].end
                canvas.drawCircle(pt.x, pt.y, 14f, badgeBgPaint)
                canvas.drawText("${i + 1}", pt.x, pt.y + 7f, labelPaint)
            }
        }

        // Draw Cue & Target alignment handles
        drawHandle(canvas, cuePos, cueRingPaint, "母")
        drawHandle(canvas, targetPos, targetRingPaint, "標")
    }

    private fun drawHandle(canvas: Canvas, center: Point2D, ringPaint: Paint, tag: String) {
        val radius = 24f
        canvas.drawCircle(center.x, center.y, radius, ringPaint)
        canvas.drawLine(center.x - 10f, center.y, center.x + 10f, center.y, crosshairPaint)
        canvas.drawLine(center.x, center.y - 10f, center.x, center.y + 10f, crosshairPaint)
        if (!touchLocked) {
            canvas.drawCircle(center.x, center.y - 34f, 13f, badgeBgPaint)
            canvas.drawText(tag, center.x, center.y - 27f, labelPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (touchLocked || !overlayVisible) return false

        val x = event.x
        val y = event.y
        val hitThreshold = 58f

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activeHandle = pickHandle(x, y, hitThreshold)
                return activeHandle != Handle.NONE
            }
            MotionEvent.ACTION_MOVE -> {
                if (activeHandle == Handle.NONE) return false
                val minSpan = 100f
                val maxW = width.toFloat().coerceAtLeast(minSpan)
                val maxH = height.toFloat().coerceAtLeast(minSpan)
                when (activeHandle) {
                    Handle.CUE -> cuePos = Point2D(x.coerceIn(0f, maxW), y.coerceIn(0f, maxH))
                    Handle.TARGET -> targetPos = Point2D(x.coerceIn(0f, maxW), y.coerceIn(0f, maxH))
                    Handle.TL -> tableBounds = tableBounds.copy(
                        left = x.coerceIn(0f, tableBounds.right - minSpan),
                        top = y.coerceIn(0f, tableBounds.bottom - minSpan)
                    )
                    Handle.TR -> tableBounds = tableBounds.copy(
                        right = x.coerceIn(tableBounds.left + minSpan, maxW),
                        top = y.coerceIn(0f, tableBounds.bottom - minSpan)
                    )
                    Handle.BL -> tableBounds = tableBounds.copy(
                        left = x.coerceIn(0f, tableBounds.right - minSpan),
                        bottom = y.coerceIn(tableBounds.top + minSpan, maxH)
                    )
                    Handle.BR -> tableBounds = tableBounds.copy(
                        right = x.coerceIn(tableBounds.left + minSpan, maxW),
                        bottom = y.coerceIn(tableBounds.top + minSpan, maxH)
                    )
                    Handle.NONE -> Unit
                }
                recalculate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activeHandle = Handle.NONE
                return true
            }
        }
        return false
    }

    private fun pickHandle(x: Float, y: Float, threshold: Float): Handle {
        if (hypot(x - cuePos.x, y - cuePos.y) <= threshold) return Handle.CUE
        if (hypot(x - targetPos.x, y - targetPos.y) <= threshold) return Handle.TARGET
        if (!tableEditMode) return Handle.NONE
        if (hypot(x - tableBounds.left, y - tableBounds.top) <= threshold) return Handle.TL
        if (hypot(x - tableBounds.right, y - tableBounds.top) <= threshold) return Handle.TR
        if (hypot(x - tableBounds.left, y - tableBounds.bottom) <= threshold) return Handle.BL
        if (hypot(x - tableBounds.right, y - tableBounds.bottom) <= threshold) return Handle.BR
        return Handle.NONE
    }
}

