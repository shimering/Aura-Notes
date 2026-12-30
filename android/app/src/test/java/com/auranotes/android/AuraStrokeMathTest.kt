package com.auranotes.android

import com.auranotes.android.core.model.PenTool
import com.auranotes.android.core.model.Stroke
import com.auranotes.android.core.model.StrokePoint
import com.auranotes.android.core.model.WritingOptions
import com.auranotes.android.core.ui.theme.liftDarkSheetInkColor
import com.auranotes.android.feature.ink.AuraStrokeMath
import com.auranotes.android.feature.ink.InkHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class AuraStrokeMathTest {

    @Test
    fun pressureCurvesMatchWebFormulas() {
        assertEquals(11.2, AuraStrokeMath.getPressureWidth(4.0, 0.9, PenTool.HIGHLIGHTER), 1e-4)
        assertEquals(60.0, AuraStrokeMath.getPressureWidth(24.0, 0.2, PenTool.ERASER), 1e-4)
        // Missing pressure defaults to 0.5
        val penDefault = AuraStrokeMath.getPressureWidth(4.0, 0.0, PenTool.PEN)
        assertEquals(4.0 * (0.5 + 0.9 * 0.5), penDefault, 1e-4)
        val fountainLight = AuraStrokeMath.getPressureWidth(4.0, 0.2, PenTool.FOUNTAIN)
        val fountainHeavy = AuraStrokeMath.getPressureWidth(4.0, 0.9, PenTool.FOUNTAIN)
        assertTrue(fountainHeavy > fountainLight * 2.0)
    }

    @Test
    fun objectEraserRemovesWholeStrokeIntersectingSegment() {
        val stroke = Stroke(
            id = "s1",
            points = listOf(StrokePoint(0.0, 0.0), StrokePoint(200.0, 0.0)),
            color = "#000000",
            width = 4.0,
            tool = PenTool.PEN
        )
        val miss = AuraStrokeMath.eraseStrokesNearPoint(listOf(stroke), 100.0, 60.0, 20.0)
        assertFalse(miss.hasErased)
        assertEquals(1, miss.remaining.size)

        val hit = AuraStrokeMath.eraseStrokesNearPoint(listOf(stroke), 100.0, 10.0, 20.0)
        assertTrue(hit.hasErased)
        assertTrue(hit.remaining.isEmpty())
    }

    @Test
    fun pixelEraserSplitsStrokeIntoTwoPieces() {
        val stroke = Stroke(
            id = "line1",
            points = listOf(StrokePoint(0.0, 0.0, 0.5, 0), StrokePoint(200.0, 0.0, 0.5, 100)),
            color = "#1e293b",
            width = 4.0,
            tool = PenTool.FOUNTAIN
        )
        val result = AuraStrokeMath.eraseStrokesPartial(listOf(stroke), 100.0, 0.0, 20.0)
        assertTrue(result.hasErased)
        assertEquals(2, result.remaining.size)
        assertEquals("line1~e0", result.remaining[0].id)
        assertEquals("line1~e1", result.remaining[1].id)
        assertTrue(result.remaining[0].points.last().x < 80.0)
        assertTrue(result.remaining[1].points.first().x > 120.0)
    }

    @Test
    fun shapeRecognitionSnapsLineAndCircle() {
        val noisyLine = List(12) { i ->
            StrokePoint(i * 15.0, (i % 2) * 1.5, 0.6, i * 10L)
        }
        val snappedLine = AuraStrokeMath.refineInk(noisyLine, WritingOptions(shapes = true), PenTool.PEN)
        assertEquals(2, snappedLine.size)

        val circlePts = List(40) { i ->
            val a = 2.0 * PI * i / 38.0
            StrokePoint(100.0 + 50.0 * cos(a), 100.0 + 50.0 * sin(a), 0.5, i * 8L)
        }
        val snappedCircle = AuraStrokeMath.refineInk(circlePts, WritingOptions(shapes = true), PenTool.FOUNTAIN)
        assertEquals(65, snappedCircle.size)
    }

    @Test
    fun smoothingPreservesEndpointsAndSharpCorners() {
        val pts = listOf(
            StrokePoint(0.0, 0.0),
            StrokePoint(20.0, 0.0),
            StrokePoint(20.0, 20.0) // 90 deg corner
        )
        val smoothed = AuraStrokeMath.refineInk(pts, WritingOptions(smoothing = true), PenTool.PEN)
        assertEquals(pts[0], smoothed[0])
        assertEquals(pts[2], smoothed[2])
    }

    @Test
    fun darkSheetInkLiftLightensBlackWithoutChangingWhite() {
        val black = 0xFF000000.toInt()
        val lifted = liftDarkSheetInkColor(black)
        val liftedR = (lifted ushr 16) and 0xFF
        assertTrue("Expected lifted black red > 150, got $liftedR", liftedR > 150)

        val white = 0xFFFFFFFF.toInt()
        assertEquals(white, liftDarkSheetInkColor(white))
    }

    @Test
    fun inkHistorySupportsUndoRedoAndCap() {
        val history = InkHistory(maxSteps = 3)
        val s1 = listOf(Stroke("1", listOf(StrokePoint(0.0, 0.0)), "#000000", 2.0, PenTool.PEN))
        val s2 = s1 + Stroke("2", listOf(StrokePoint(1.0, 1.0)), "#000000", 2.0, PenTool.PEN)
        val s3 = s2 + Stroke("3", listOf(StrokePoint(2.0, 2.0)), "#000000", 2.0, PenTool.PEN)
        val s4 = s3 + Stroke("4", listOf(StrokePoint(3.0, 3.0)), "#000000", 2.0, PenTool.PEN)

        history.record(emptyList())
        history.record(s1)
        history.record(s2)
        history.record(s3) // evicts emptyList due to cap=3

        val u1 = history.undo(s4)
        assertEquals(3, u1?.size)
        val u2 = history.undo(u1!!)
        assertEquals(2, u2?.size)
        val u3 = history.undo(u2!!)
        assertEquals(1, u3?.size)
        assertNull(history.undo(u3!!))

        val r1 = history.redo(u3)
        assertNotNull(r1)
        assertEquals(2, r1?.size)
    }

    @Test
    fun strokeSmootherDampsMicroJitterAndPressureSpikes() {
        val smoother = com.auranotes.android.feature.ink.StrokeSmoother()
        val start = StrokePoint(10.0, 20.0, 0.5, 0L)
        assertEquals(start, smoother.reset(start))

        // Feed alternating ±1.5px vertical jitter and an abrupt pressure spike
        val jitterA = smoother.filter(StrokePoint(12.0, 21.5, 1.0, 4L))
        val jitterB = smoother.filter(StrokePoint(14.0, 18.5, 0.1, 8L))

        // Vertical wobble should be significantly damped (< 1.0px swing)
        assertTrue("Expected damped yA < 21.0, got ${jitterA.y}", jitterA.y < 21.0)
        assertTrue("Expected damped yB > 19.0, got ${jitterB.y}", jitterB.y > 19.0)
        // Pressure spike 0.5 -> 1.0 should be damped to ~0.64 (0.72 * 0.5 + 0.28 * 1.0)
        assertEquals(0.64, jitterA.pressure, 0.01)
    }
}
