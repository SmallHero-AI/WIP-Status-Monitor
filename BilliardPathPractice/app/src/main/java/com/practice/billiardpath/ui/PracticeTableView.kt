package com.practice.billiardpath.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.practice.billiardpath.math.BankPathCalculator
import com.practice.billiardpath.math.BankPathResult
import com.practice.billiardpath.math.Point2D
import com.practice.billiardpath.math.TableBounds
import com.practice.billiardpath.vision.DetectedTableState
import kotlin.math.hypot

class PracticeTableView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var maxBounces: Int = 3
        set(value) {
            field = value.coerceIn(BankPathCalculator.MIN_BOUNCES, BankPathCalculator.MAX_BOUNCES)
            recalculate()
        }

    var ballRadius: Float = 16f
        set(value) {
            field = value.coerceAtLeast(0f)
            recalculate()
        }

    var showMirrorGuide: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    var startFromTarget: Boolean = false
        set(value) {
            field = value
            recalculate()
        }

    var showPockets: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var nearTransparentBg: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    var editTableBounds: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    var onPathUpdated: ((BankPathResult) -> Unit)? = null

    private var tableBounds = TableBounds(0f, 0f, 100f, 100f)
    private var defaultTableBounds = TableBounds(0f, 0f, 100f, 100f)
    private var cuePos = Point2D(0f, 0f)
    private var targetPos = Point2D(0f, 0f)
    private var initialized = false
    private var pathResult: BankPathResult? = null
    private var visionOverlay: DetectedTableState? = null

    private enum class DragTarget { NONE, CUE, TARGET, TL, TR, BL, BR }
    private var activeDrag = DragTarget.NONE

    private val woodPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4A2C18")
        style = Paint.Style.FILL
    }
    private val feltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0B5D3B")
        style = Paint.Style.FILL
    }
    private val transparentFeltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(30, 16, 185, 129)
        style = Paint.Style.FILL
    }
    private val cornerHandlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.FILL
    }
    private val railBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#18A96E")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val effectiveInsetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#44FFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
        pathEffect = DashPathEffect(floatArrayOf(8f, 8f), 0f)
    }
    private val pocketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0A0F14")
        style = Paint.Style.FILL
    }
    private val sightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D4AF37")
        style = Paint.Style.FILL
    }
    private val segmentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
    }
    private val mirrorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#C084FC")
        style = Paint.Style.STROKE
        strokeWidth = 3f
        pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
    }
    private val mirrorPointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#C084FC")
        style = Paint.Style.FILL
    }
    private val cuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val targetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F59E0B")
        style = Paint.Style.FILL
    }
    private val ballStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#111827")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC0F172A")
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 24f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val visionBoxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF4444")
        style = Paint.Style.STROKE
        strokeWidth = 4f
        pathEffect = DashPathEffect(floatArrayOf(12f, 6f), 0f)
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
        if (w <= 0 || h <= 0) return

        val padX = w * 0.08f
        val padY = h * 0.12f
        val availW = w - padX * 2f
        val availH = h - padY * 2f

        // Fit 2:1 billiard table aspect ratio
        val tableW: Float
        val tableH: Float
        if (availW / availH >= 2f) {
            tableH = availH
            tableW = tableH * 2f
        } else {
            tableW = availW
            tableH = tableW / 2f
        }

        val left = (w - tableW) / 2f
        val top = (h - tableH) / 2f
        defaultTableBounds = TableBounds(left, top, left + tableW, top + tableH)
        if (!initialized) {
            tableBounds = defaultTableBounds
            resetBalls()
            initialized = true
        } else {
            clampBallsToTable()
            recalculate()
        }
    }

    fun resetBalls() {
        tableBounds = defaultTableBounds
        cuePos = Point2D(
            tableBounds.left + tableBounds.width * 0.28f,
            tableBounds.top + tableBounds.height * 0.62f
        )
        targetPos = Point2D(
            tableBounds.left + tableBounds.width * 0.56f,
            tableBounds.top + tableBounds.height * 0.34f
        )
        visionOverlay = null
        recalculate()
    }

    fun setFullScreenBounds() {
        if (width <= 0 || height <= 0) return
        tableBounds = TableBounds(0f, 0f, width.toFloat(), height.toFloat())
        clampBallsToTable()
        visionOverlay = null
        recalculate()
    }

    fun setVisionOverlay(state: DetectedTableState?) {
        visionOverlay = state
        invalidate()
    }

    fun getCurrentTableBounds(): TableBounds = tableBounds

    fun renderCleanTableBitmap(): Bitmap {
        val prevVision = visionOverlay
        visionOverlay = null
        val bmp = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        draw(c)
        visionOverlay = prevVision
        return bmp
    }

    private fun clampBallsToTable() {
        val margin = ballRadius.coerceAtLeast(12f)
        cuePos = Point2D(
            cuePos.x.coerceIn(tableBounds.left + margin, tableBounds.right - margin),
            cuePos.y.coerceIn(tableBounds.top + margin, tableBounds.bottom - margin)
        )
        targetPos = Point2D(
            targetPos.x.coerceIn(tableBounds.left + margin, tableBounds.right - margin),
            targetPos.y.coerceIn(tableBounds.top + margin, tableBounds.bottom - margin)
        )
    }

    private fun recalculate() {
        val result = BankPathCalculator.calculateBouncePath(
            cue = cuePos,
            target = targetPos,
            table = tableBounds,
            maxBounces = maxBounces,
            ballRadius = ballRadius,
            startFromTarget = startFromTarget
        )
        pathResult = result
        onPathUpdated?.invoke(result)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!tableBounds.isValid()) return

        val frameMargin = 28f
        val feltRect = RectF(tableBounds.left, tableBounds.top, tableBounds.right, tableBounds.bottom)
        if (nearTransparentBg) {
            canvas.drawRect(feltRect, transparentFeltPaint)
            canvas.drawRect(feltRect, railBorderPaint)
        } else {
            // Wood frame around playing surface
            val woodRect = RectF(
                tableBounds.left - frameMargin,
                tableBounds.top - frameMargin,
                tableBounds.right + frameMargin,
                tableBounds.bottom + frameMargin
            )
            canvas.drawRoundRect(woodRect, 20f, 20f, woodPaint)

            // Felt surface
            canvas.drawRect(feltRect, feltPaint)
            canvas.drawRect(feltRect, railBorderPaint)

            // Diamond sights along top & bottom rails
            for (i in 1..7) {
                if (i == 4) continue
                val sx = tableBounds.left + tableBounds.width * (i / 8f)
                canvas.drawCircle(sx, tableBounds.top - frameMargin * 0.5f, 4f, sightPaint)
                canvas.drawCircle(sx, tableBounds.bottom + frameMargin * 0.5f, 4f, sightPaint)
            }
        }

        // Optional 6 pockets
        if (showPockets) {
            val pocketR = 20f
            val pocketXs = floatArrayOf(tableBounds.left, (tableBounds.left + tableBounds.right) / 2f, tableBounds.right)
            val pocketYs = floatArrayOf(tableBounds.top, tableBounds.bottom)
            for (py in pocketYs) {
                for (px in pocketXs) {
                    canvas.drawCircle(px, py, pocketR, pocketPaint)
                }
            }
        }

        if (editTableBounds) {
            val hr = 15f
            val inset = 12f
            val maxX = (width.toFloat() - inset).coerceAtLeast(inset)
            val maxY = (height.toFloat() - inset).coerceAtLeast(inset)
            val corners = arrayOf(
                Point2D(tableBounds.left.coerceIn(inset, maxX), tableBounds.top.coerceIn(inset, maxY)),
                Point2D(tableBounds.right.coerceIn(inset, maxX), tableBounds.top.coerceIn(inset, maxY)),
                Point2D(tableBounds.left.coerceIn(inset, maxX), tableBounds.bottom.coerceIn(inset, maxY)),
                Point2D(tableBounds.right.coerceIn(inset, maxX), tableBounds.bottom.coerceIn(inset, maxY))
            )
            for (c in corners) {
                canvas.drawCircle(c.x, c.y, hr, cornerHandlePaint)
            }
        }

        val result = pathResult
        if (result != null) {
            // Effective ball-center bounce boundary
            if (ballRadius > 1f) {
                val eb = result.effectiveBounds
                canvas.drawRect(eb.left, eb.top, eb.right, eb.bottom, effectiveInsetPaint)
            }

            // Mirror symmetry visual aid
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
                canvas.drawCircle(mg.mirroredOrigin.x, mg.mirroredOrigin.y, 8f, mirrorPointPaint)
                canvas.drawCircle(mg.unfoldedTargetEnd.x, mg.unfoldedTargetEnd.y, 8f, mirrorPointPaint)
            }

            // Aiming connector cue -> target
            segmentPaint.color = Color.parseColor("#88FFFFFF")
            canvas.drawLine(cuePos.x, cuePos.y, targetPos.x, targetPos.y, segmentPaint)

            // Draw each segment
            for (seg in result.segments) {
                segmentPaint.color = bounceColors[seg.segmentIndex % bounceColors.size]
                canvas.drawLine(seg.start.x, seg.start.y, seg.end.x, seg.end.y, segmentPaint)
            }

            // Draw numbered bounce markers (1..maxBounces)
            for (i in 0 until (result.segments.size - 1)) {
                val bouncePt = result.segments[i].end
                canvas.drawCircle(bouncePt.x, bouncePt.y, 15f, badgeBgPaint)
                canvas.drawText("${i + 1}", bouncePt.x, bouncePt.y + 8f, textPaint)
            }
        }

        // Draw Cue & Target balls
        val drawR = ballRadius.coerceAtLeast(14f)
        canvas.drawCircle(cuePos.x, cuePos.y, drawR, cuePaint)
        canvas.drawCircle(cuePos.x, cuePos.y, drawR, ballStrokePaint)

        canvas.drawCircle(targetPos.x, targetPos.y, drawR, targetPaint)
        canvas.drawCircle(targetPos.x, targetPos.y, drawR, ballStrokePaint)

        // Vision self-test overlay
        visionOverlay?.let { state ->
            state.tableBounds?.let { tb ->
                canvas.drawRect(tb.left, tb.top, tb.right, tb.bottom, visionBoxPaint)
            }
            state.cueBall?.let { cb ->
                canvas.drawCircle(cb.center.x, cb.center.y, cb.estimatedRadius + 6f, visionBoxPaint)
            }
            state.targetBall?.let { tb ->
                canvas.drawCircle(tb.center.x, tb.center.y, tb.estimatedRadius + 6f, visionBoxPaint)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        val hitRadius = 56f

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val distCue = hypot(x - cuePos.x, y - cuePos.y)
                val distTarget = hypot(x - targetPos.x, y - targetPos.y)
                activeDrag = when {
                    distCue <= hitRadius && distCue <= distTarget -> DragTarget.CUE
                    distTarget <= hitRadius -> DragTarget.TARGET
                    editTableBounds && hypot(x - tableBounds.left, y - tableBounds.top) <= hitRadius -> DragTarget.TL
                    editTableBounds && hypot(x - tableBounds.right, y - tableBounds.top) <= hitRadius -> DragTarget.TR
                    editTableBounds && hypot(x - tableBounds.left, y - tableBounds.bottom) <= hitRadius -> DragTarget.BL
                    editTableBounds && hypot(x - tableBounds.right, y - tableBounds.bottom) <= hitRadius -> DragTarget.BR
                    else -> DragTarget.NONE
                }
                return activeDrag != DragTarget.NONE
            }
            MotionEvent.ACTION_MOVE -> {
                if (activeDrag == DragTarget.NONE) return false
                val margin = ballRadius.coerceAtLeast(8f)
                val minSpan = 100f
                val pad = 0f
                when (activeDrag) {
                    DragTarget.CUE -> cuePos = Point2D(
                        x.coerceIn(tableBounds.left + margin, tableBounds.right - margin),
                        y.coerceIn(tableBounds.top + margin, tableBounds.bottom - margin)
                    )
                    DragTarget.TARGET -> targetPos = Point2D(
                        x.coerceIn(tableBounds.left + margin, tableBounds.right - margin),
                        y.coerceIn(tableBounds.top + margin, tableBounds.bottom - margin)
                    )
                    DragTarget.TL -> tableBounds = tableBounds.copy(
                        left = x.coerceIn(pad, tableBounds.right - minSpan),
                        top = y.coerceIn(pad, tableBounds.bottom - minSpan)
                    )
                    DragTarget.TR -> tableBounds = tableBounds.copy(
                        right = x.coerceIn(tableBounds.left + minSpan, width - pad),
                        top = y.coerceIn(pad, tableBounds.bottom - minSpan)
                    )
                    DragTarget.BL -> tableBounds = tableBounds.copy(
                        left = x.coerceIn(pad, tableBounds.right - minSpan),
                        bottom = y.coerceIn(tableBounds.top + minSpan, height - pad)
                    )
                    DragTarget.BR -> tableBounds = tableBounds.copy(
                        right = x.coerceIn(tableBounds.left + minSpan, width - pad),
                        bottom = y.coerceIn(tableBounds.top + minSpan, height - pad)
                    )
                    DragTarget.NONE -> Unit
                }
                clampBallsToTable()
                visionOverlay = null
                recalculate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activeDrag = DragTarget.NONE
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}

