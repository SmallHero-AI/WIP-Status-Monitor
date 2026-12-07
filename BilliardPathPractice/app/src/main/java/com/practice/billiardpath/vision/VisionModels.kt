package com.practice.billiardpath.vision

import com.practice.billiardpath.math.Point2D
import com.practice.billiardpath.math.TableBounds

enum class BallRole {
    CUE_BALL,
    TARGET_BALL
}

data class DetectedBall(
    val role: BallRole,
    val center: Point2D,
    val estimatedRadius: Float,
    val confidence: Float
)

data class DetectedTableState(
    val tableBounds: TableBounds?,
    val cueBall: DetectedBall?,
    val targetBall: DetectedBall?,
    val processingTimeMs: Long,
    val diagnosticNote: String
)

