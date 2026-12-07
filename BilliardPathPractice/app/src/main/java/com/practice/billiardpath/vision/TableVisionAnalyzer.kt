package com.practice.billiardpath.vision

import android.graphics.Bitmap
import android.graphics.Color
import com.practice.billiardpath.math.Point2D
import com.practice.billiardpath.math.TableBounds
import kotlin.math.sqrt

/**
 * Pluggable vision analyzer contract.
 * Implementations can range from lightweight HSV clustering to OpenCV HoughCircles or TFLite.
 */
interface TableVisionAnalyzer {
    fun analyze(frame: Bitmap, calibratedTableHint: TableBounds? = null): DetectedTableState
}

/**
 * Pure-Android HSV color-clustering detector for standalone practice & offline analysis.
 * No external native OpenCV dependency is required to build or run this reference pipeline.
 */
class HsvPracticeBallDetector(
    private val sampleStep: Int = 3
) : TableVisionAnalyzer {

    override fun analyze(frame: Bitmap, calibratedTableHint: TableBounds?): DetectedTableState {
        val startMs = System.currentTimeMillis()
        val width = frame.width
        val height = frame.height
        if (width <= 16 || height <= 16) {
            return DetectedTableState(null, null, null, 0L, "影像尺寸過小")
        }

        val pixels = IntArray(width * height)
        frame.getPixels(pixels, 0, width, 0, 0, width, height)

        val tableBounds = calibratedTableHint ?: detectFeltBounds(pixels, width, height)
        if (tableBounds == null || !tableBounds.isValid()) {
            val elapsed = System.currentTimeMillis() - startMs
            return DetectedTableState(
                tableBounds = null,
                cueBall = null,
                targetBall = null,
                processingTimeMs = elapsed,
                diagnosticNote = "未偵測到球桌布面區域，請手動對齊框線或使用標準綠/藍桌面"
            )
        }

        val cueBall = findLargestCluster(
            pixels = pixels,
            width = width,
            height = height,
            roi = tableBounds,
            role = BallRole.CUE_BALL
        ) { hsv ->
            // White cue ball: low saturation, high brightness
            hsv[1] <= 0.22f && hsv[2] >= 0.82f
        }

        val targetBall = findLargestCluster(
            pixels = pixels,
            width = width,
            height = height,
            roi = tableBounds,
            role = BallRole.TARGET_BALL
        ) { hsv ->
            // Colored target ball (amber/orange/red/yellow), excluding green/blue cloth hues
            val hue = hsv[0]
            val isClothHue = (hue in 85f..170f) || (hue in 185f..245f)
            !isClothHue && hsv[1] >= 0.50f && hsv[2] >= 0.55f
        }

        val elapsed = System.currentTimeMillis() - startMs
        val note = buildString {
            append("耗時 ${elapsed}ms | ")
            append(if (cueBall != null) "母球 OK" else "未找到母球")
            append(" / ")
            append(if (targetBall != null) "目標球 OK" else "未找到目標球")
        }

        return DetectedTableState(
            tableBounds = tableBounds,
            cueBall = cueBall,
            targetBall = targetBall,
            processingTimeMs = elapsed,
            diagnosticNote = note
        )
    }

    private fun detectFeltBounds(pixels: IntArray, width: Int, height: Int): TableBounds? {
        val hsv = FloatArray(3)
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        var count = 0

        var y = 0
        while (y < height) {
            var x = 0
            while (x < width) {
                val color = pixels[y * width + x]
                Color.colorToHSV(color, hsv)
                val h = hsv[0]
                val s = hsv[1]
                val v = hsv[2]
                val isGreenOrBlueFelt = ((h in 90f..168f) || (h in 185f..235f)) && s >= 0.25f && v in 0.18f..0.88f
                if (isGreenOrBlueFelt) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    count++
                }
                x += sampleStep * 2
            }
            y += sampleStep * 2
        }

        if (count < 40 || maxX - minX < width * 0.2f || maxY - minY < height * 0.2f) {
            return null
        }

        return TableBounds(minX.toFloat(), minY.toFloat(), maxX.toFloat(), maxY.toFloat())
    }

    private inline fun findLargestCluster(
        pixels: IntArray,
        width: Int,
        height: Int,
        roi: TableBounds,
        role: BallRole,
        predicate: (FloatArray) -> Boolean
    ): DetectedBall? {
        val startX = roi.left.toInt().coerceIn(0, width - 1)
        val endX = roi.right.toInt().coerceIn(0, width - 1)
        val startY = roi.top.toInt().coerceIn(0, height - 1)
        val endY = roi.bottom.toInt().coerceIn(0, height - 1)

        val gridW = ((endX - startX) / sampleStep) + 1
        val gridH = ((endY - startY) / sampleStep) + 1
        if (gridW <= 2 || gridH <= 2) return null

        val mask = BooleanArray(gridW * gridH)
        val visited = BooleanArray(gridW * gridH)
        val hsv = FloatArray(3)

        for (gy in 0 until gridH) {
            val py = (startY + gy * sampleStep).coerceAtMost(height - 1)
            for (gx in 0 until gridW) {
                val px = (startX + gx * sampleStep).coerceAtMost(width - 1)
                Color.colorToHSV(pixels[py * width + px], hsv)
                if (predicate(hsv)) {
                    mask[gy * gridW + gx] = true
                }
            }
        }

        var bestCount = 0
        var bestSumX = 0.0
        var bestSumY = 0.0

        val queue = IntArray(gridW * gridH)

        for (idx in mask.indices) {
            if (!mask[idx] || visited[idx]) continue

            var head = 0
            var tail = 0
            queue[tail++] = idx
            visited[idx] = true

            var clusterCount = 0
            var sumX = 0.0
            var sumY = 0.0

            while (head < tail) {
                val cur = queue[head++]
                val cx = cur % gridW
                val cy = cur / gridW

                clusterCount++
                sumX += (startX + cx * sampleStep)
                sumY += (startY + cy * sampleStep)

                val neighbors = intArrayOf(
                    if (cx > 0) cur - 1 else -1,
                    if (cx + 1 < gridW) cur + 1 else -1,
                    if (cy > 0) cur - gridW else -1,
                    if (cy + 1 < gridH) cur + gridW else -1
                )
                for (n in neighbors) {
                    if (n >= 0 && mask[n] && !visited[n]) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
            }

            // Filter out tiny noise and oversized specular highlights
            if (clusterCount in 4..400 && clusterCount > bestCount) {
                bestCount = clusterCount
                bestSumX = sumX
                bestSumY = sumY
            }
        }

        if (bestCount == 0) return null

        val areaPx = bestCount * sampleStep * sampleStep
        val estRadius = sqrt(areaPx / Math.PI).toFloat().coerceIn(6f, 60f)
        val confidence = (bestCount / 30f).coerceIn(0.3f, 0.98f)

        return DetectedBall(
            role = role,
            center = Point2D((bestSumX / bestCount).toFloat(), (bestSumY / bestCount).toFloat()),
            estimatedRadius = estRadius,
            confidence = confidence
        )
    }
}

