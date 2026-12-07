package com.practice.billiardpath.math

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.min

/**
 * Pure geometric billiard cushion-bounce (bank/kick) path calculator.
 *
 * Computes 1 to 10 cushion rebounds using exact ray-box reflection
 * (angle of incidence == angle of reflection) and mirror-symmetry unfolding.
 */
object BankPathCalculator {

    const val MIN_BOUNCES = 1
    const val MAX_BOUNCES = 10
    private const val EPS = 1e-4f
    private const val CORNER_EPS = 1e-2f

    fun calculateBouncePath(
        cue: Point2D,
        target: Point2D,
        table: TableBounds,
        maxBounces: Int,
        ballRadius: Float = 0f,
        startFromTarget: Boolean = false
    ): BankPathResult {
        val effective = table.insetBy(ballRadius)
        if (!effective.isValid()) {
            return BankPathResult(emptyList(), null, effective)
        }

        val rawDx = target.x - cue.x
        val rawDy = target.y - cue.y
        val len = hypot(rawDx, rawDy)
        if (len < EPS) {
            return BankPathResult(emptyList(), null, effective)
        }

        var dx = rawDx / len
        var dy = rawDy / len

        val origin = if (startFromTarget) target else cue
        var current = clampInside(origin, effective)

        val bounceLimit = maxBounces.coerceIn(MIN_BOUNCES, MAX_BOUNCES)
        // Total segments = 1 initial segment to first cushion + bounceLimit reflected segments
        val totalSegments = bounceLimit + 1
        val segments = ArrayList<BounceSegment>(totalSegments)

        for (index in 0 until totalSegments) {
            val tx = when {
                dx > EPS -> (effective.right - current.x) / dx
                dx < -EPS -> (effective.left - current.x) / dx
                else -> Float.POSITIVE_INFINITY
            }
            val ty = when {
                dy > EPS -> (effective.bottom - current.y) / dy
                dy < -EPS -> (effective.top - current.y) / dy
                else -> Float.POSITIVE_INFINITY
            }

            val t = min(tx, ty)
            if (!t.isFinite() || t <= EPS) {
                break
            }

            val hitX = (current.x + dx * t).coerceIn(effective.left, effective.right)
            val hitY = (current.y + dy * t).coerceIn(effective.top, effective.bottom)
            val hitPoint = Point2D(hitX, hitY)

            val hitVertical = abs(tx - t) <= CORNER_EPS
            val hitHorizontal = abs(ty - t) <= CORNER_EPS

            val wall = when {
                hitVertical && hitHorizontal -> CushionWall.CORNER
                hitVertical && dx < 0f -> CushionWall.LEFT
                hitVertical -> CushionWall.RIGHT
                dy < 0f -> CushionWall.TOP
                else -> CushionWall.BOTTOM
            }

            val cosNormal = when (wall) {
                CushionWall.LEFT, CushionWall.RIGHT -> abs(dx)
                CushionWall.TOP, CushionWall.BOTTOM -> abs(dy)
                CushionWall.CORNER -> maxOf(abs(dx), abs(dy))
            }.coerceIn(0f, 1f)

            val incidenceDeg = Math.toDegrees(acos(cosNormal.toDouble())).toFloat()

            segments.add(
                BounceSegment(
                    segmentIndex = index,
                    start = current,
                    end = hitPoint,
                    hitWall = wall,
                    incidenceAngleDeg = incidenceDeg
                )
            )

            if (hitVertical) dx = -dx
            if (hitHorizontal) dy = -dy
            current = hitPoint
        }

        val mirrorGuide = if (segments.size >= 2) {
            val first = segments[0]
            val second = segments[1]
            val mirroredOrigin = calculateMirrorSymmetryPoint(
                point = first.start,
                bounds = effective,
                wall = first.hitWall
            )
            val unfoldedEnd = calculateMirrorSymmetryPoint(
                point = second.end,
                bounds = effective,
                wall = first.hitWall
            )
            MirrorAimGuide(
                wall = first.hitWall,
                bouncePoint = first.end,
                mirroredOrigin = mirroredOrigin,
                unfoldedTargetEnd = unfoldedEnd
            )
        } else {
            null
        }

        return BankPathResult(
            segments = segments,
            mirrorGuide = mirrorGuide,
            effectiveBounds = effective
        )
    }

    /**
     * Reflects a point across the specified cushion wall (mirror-symmetry unfolding).
     */
    fun calculateMirrorSymmetryPoint(
        point: Point2D,
        bounds: TableBounds,
        wall: CushionWall
    ): Point2D {
        return when (wall) {
            CushionWall.LEFT -> Point2D(2f * bounds.left - point.x, point.y)
            CushionWall.RIGHT -> Point2D(2f * bounds.right - point.x, point.y)
            CushionWall.TOP -> Point2D(point.x, 2f * bounds.top - point.y)
            CushionWall.BOTTOM -> Point2D(point.x, 2f * bounds.bottom - point.y)
            CushionWall.CORNER -> point
        }
    }

    private fun clampInside(p: Point2D, bounds: TableBounds): Point2D {
        val margin = 0.5f.coerceAtMost(min(bounds.width, bounds.height) * 0.1f)
        return Point2D(
            x = p.x.coerceIn(bounds.left + margin, bounds.right - margin),
            y = p.y.coerceIn(bounds.top + margin, bounds.bottom - margin)
        )
    }
}

