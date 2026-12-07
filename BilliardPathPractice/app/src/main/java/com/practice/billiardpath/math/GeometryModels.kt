package com.practice.billiardpath.math

data class Point2D(
    val x: Float,
    val y: Float
)

enum class CushionWall {
    LEFT,
    RIGHT,
    TOP,
    BOTTOM,
    CORNER
}

data class TableBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    fun insetBy(radius: Float): TableBounds {
        val safeRadius = radius.coerceAtLeast(0f)
        val maxHalfW = (width * 0.45f).coerceAtLeast(0f)
        val maxHalfH = (height * 0.45f).coerceAtLeast(0f)
        val clamped = minOf(safeRadius, maxHalfW, maxHalfH)
        return TableBounds(
            left = left + clamped,
            top = top + clamped,
            right = right - clamped,
            bottom = bottom - clamped
        )
    }

    fun isValid(): Boolean = width > 2f && height > 2f
}

data class BounceSegment(
    val segmentIndex: Int,
    val start: Point2D,
    val end: Point2D,
    val hitWall: CushionWall,
    val incidenceAngleDeg: Float
)

data class MirrorAimGuide(
    val wall: CushionWall,
    val bouncePoint: Point2D,
    val mirroredOrigin: Point2D,
    val unfoldedTargetEnd: Point2D
)

data class BankPathResult(
    val segments: List<BounceSegment>,
    val mirrorGuide: MirrorAimGuide?,
    val effectiveBounds: TableBounds
)

