package com.practice.billiardpath.math

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BankPathCalculatorTest {

    private val table = TableBounds(0f, 0f, 1000f, 500f)

    @Test
    fun calculatesUpToTenBounces() {
        val cue = Point2D(200f, 300f)
        val target = Point2D(350f, 150f) // 45-degree diagonal up-right

        val result = BankPathCalculator.calculateBouncePath(
            cue = cue,
            target = target,
            table = table,
            maxBounces = 10
        )

        // 1 initial segment + 10 reflected segments = 11 segments
        assertEquals(11, result.segments.size)
        assertEquals(CushionWall.TOP, result.segments[0].hitWall)
        assertEquals(45f, result.segments[0].incidenceAngleDeg, 0.2f)
    }

    @Test
    fun clampsBouncesBetweenOneAndTen() {
        val cue = Point2D(200f, 250f)
        val target = Point2D(300f, 150f)

        val minRes = BankPathCalculator.calculateBouncePath(cue, target, table, maxBounces = 0)
        assertEquals(2, minRes.segments.size)

        val maxRes = BankPathCalculator.calculateBouncePath(cue, target, table, maxBounces = 99)
        assertEquals(11, maxRes.segments.size)
    }

    @Test
    fun respectsBallRadiusInsetAtCushion() {
        val cue = Point2D(500f, 250f)
        val target = Point2D(500f, 100f) // Straight up toward TOP rail

        val result = BankPathCalculator.calculateBouncePath(
            cue = cue,
            target = target,
            table = table,
            maxBounces = 2,
            ballRadius = 20f
        )

        assertEquals(3, result.segments.size)
        assertEquals(20f, result.segments[0].end.y, 0.1f)
        assertEquals(480f, result.segments[1].end.y, 0.1f)
        assertEquals(0f, result.segments[0].incidenceAngleDeg, 0.1f)
    }

    @Test
    fun mirrorSymmetryPointReflectsAcrossTopCushion() {
        val cue = Point2D(200f, 200f)
        val target = Point2D(300f, 100f)

        val result = BankPathCalculator.calculateBouncePath(
            cue = cue,
            target = target,
            table = table,
            maxBounces = 1
        )

        val guide = result.mirrorGuide
        assertNotNull(guide)
        guide!!
        assertEquals(CushionWall.TOP, guide.wall)
        // Reflected cue across y = 0 should be (200, -200)
        assertEquals(200f, guide.mirroredOrigin.x, 0.5f)
        assertEquals(-200f, guide.mirroredOrigin.y, 0.5f)

        // Check collinearity: mirroredOrigin -> bouncePoint -> segments[1].end
        val seg1End = result.segments[1].end
        val cross = (guide.bouncePoint.x - guide.mirroredOrigin.x) * (seg1End.y - guide.mirroredOrigin.y) -
            (guide.bouncePoint.y - guide.mirroredOrigin.y) * (seg1End.x - guide.mirroredOrigin.x)
        assertTrue("Mirror point, bounce point, and reflected endpoint must be collinear", abs(cross) < 1f)
    }

    @Test
    fun handlesCornerHitCleanly() {
        val squareTable = TableBounds(0f, 0f, 400f, 400f)
        val cue = Point2D(100f, 100f)
        val target = Point2D(200f, 200f)

        val result = BankPathCalculator.calculateBouncePath(
            cue = cue,
            target = target,
            table = squareTable,
            maxBounces = 2
        )

        assertTrue(result.segments.isNotEmpty())
        assertEquals(CushionWall.CORNER, result.segments[0].hitWall)
        assertEquals(400f, result.segments[0].end.x, 0.5f)
        assertEquals(400f, result.segments[0].end.y, 0.5f)
    }

    @Test
    fun returnsEmptyWhenCueEqualsTarget() {
        val p = Point2D(250f, 250f)
        val result = BankPathCalculator.calculateBouncePath(p, p, table, maxBounces = 5)
        assertTrue(result.segments.isEmpty())
    }
}

