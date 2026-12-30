package com.auranotes.android.feature.ink

import com.auranotes.android.core.model.ArrowKind
import com.auranotes.android.core.model.ArrowPoint
import com.auranotes.android.core.model.ArrowSide
import com.auranotes.android.core.model.NoteArrow
import com.auranotes.android.core.model.PenTool
import com.auranotes.android.core.model.SelectMode
import com.auranotes.android.core.model.Stroke
import com.auranotes.android.core.model.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionAndArrowsMathTest {

    private fun sampleStroke(id: String, x0: Double, y0: Double, x1: Double, y1: Double, groupId: String? = null) =
        Stroke(
            id = id,
            points = listOf(StrokePoint(x0, y0, 0.5, 1L), StrokePoint(x1, y1, 0.5, 2L)),
            color = "#1e293b",
            width = 4.0,
            tool = PenTool.FOUNTAIN,
            groupId = groupId
        )

    @Test
    fun marqueeSelectsStrokesAcrossRectEllipseAndLassoAndExpandsGroups() {
        val s1 = sampleStroke("s1", 10.0, 10.0, 40.0, 40.0, groupId = "g1")
        val s2 = sampleStroke("s2", 200.0, 200.0, 220.0, 220.0, groupId = "g1")
        val s3 = sampleStroke("s3", 400.0, 400.0, 420.0, 420.0)
        val strokes = listOf(s1, s2, s3)

        val rectMarquee = MarqueeGeometry(SelectMode.RECT, PagePoint(0.0, 0.0), PagePoint(50.0, 50.0))
        val hits = SelectionAndArrowsMath.selectStrokeIds(strokes, rectMarquee)
        assertEquals(setOf("s1", "s2"), hits)

        val lassoMarquee = MarqueeGeometry(
            mode = SelectMode.LASSO,
            start = PagePoint(380.0, 380.0),
            end = PagePoint(440.0, 440.0),
            points = listOf(
                PagePoint(380.0, 380.0),
                PagePoint(440.0, 380.0),
                PagePoint(440.0, 440.0),
                PagePoint(380.0, 440.0)
            )
        )
        assertEquals(setOf("s3"), SelectionAndArrowsMath.selectStrokeIds(strokes, lassoMarquee))
    }

    @Test
    fun marqueeRequiresFullEnclosureForBoxes() {
        val box = PageBounds(100.0, 100.0, 100.0, 50.0)
        val partial = MarqueeGeometry(SelectMode.RECT, PagePoint(90.0, 90.0), PagePoint(150.0, 160.0))
        val full = MarqueeGeometry(SelectMode.RECT, PagePoint(90.0, 90.0), PagePoint(210.0, 160.0))
        assertFalse(SelectionAndArrowsMath.marqueeSelectsBox(partial, box))
        assertTrue(SelectionAndArrowsMath.marqueeSelectsBox(full, box))
    }

    @Test
    fun snapObjectMoveAlignsNearbyEdges() {
        val moving = PageBounds(100.0, 100.0, 80.0, 40.0)
        val neighbor = PageBounds(200.0, 104.0, 80.0, 40.0)
        val snapped = SelectionAndArrowsMath.snapObjectMove(moving, PagePoint(16.0, 0.0), listOf(neighbor), tolerance = 8.0)
        // moving right (100+80+16 = 196) snaps to neighbor left (200) -> +4px; top (100) snaps to 104 -> +4px
        assertEquals(20.0, snapped.x, 0.01)
        assertEquals(4.0, snapped.y, 0.01)
    }

    @Test
    fun arrowSnapsWithin16PxAndFollowsMovedObject() {
        val targetA = ArrowTarget("obj-a", PageBounds(100.0, 100.0, 100.0, 60.0))
        val targetB = ArrowTarget("obj-b", PageBounds(300.0, 100.0, 100.0, 60.0))

        val startSnap = SelectionAndArrowsMath.snapArrowPoint(PagePoint(210.0, 132.0), listOf(targetA, targetB))
        assertNotNull(startSnap.anchor)
        assertEquals("obj-a", startSnap.anchor?.objectId)
        assertEquals(ArrowSide.RIGHT, startSnap.anchor?.side)
        assertEquals(200.0, startSnap.point.x, 0.01)
        assertEquals(130.0, startSnap.point.y, 0.01)

        val endSnap = SelectionAndArrowsMath.snapArrowPoint(PagePoint(290.0, 128.0), listOf(targetA, targetB))
        assertEquals("obj-b", endSnap.anchor?.objectId)
        assertEquals(ArrowSide.LEFT, endSnap.anchor?.side)

        val arrow = NoteArrow(
            id = "arr-1",
            kind = ArrowKind.STRAIGHT,
            start = ArrowPoint(startSnap.point.x, startSnap.point.y),
            end = ArrowPoint(endSnap.point.x, endSnap.point.y),
            color = "#7c3aed",
            width = 3.0,
            startAnchor = startSnap.anchor,
            endAnchor = endSnap.anchor
        )

        // Move targetB down by 100px: arrow end must automatically follow targetB's left edge center!
        val movedB = ArrowTarget("obj-b", PageBounds(300.0, 200.0, 100.0, 60.0))
        val geom = SelectionAndArrowsMath.arrowGeometry(arrow, listOf(targetA, movedB))
        assertEquals(300.0, geom.end.x, 0.01)
        assertEquals(230.0, geom.end.y, 0.01)

        // Moving arrow freely releases anchors
        val freed = SelectionAndArrowsMath.moveArrow(arrow, PagePoint(10.0, 10.0))
        assertNull(freed.startAnchor)
        assertNull(freed.endAnchor)
    }

    @Test
    fun stepLayersMovesSelectedItemByOneLayer() {
        val items = listOf(
            LayerItem(listOf("object:a"), selected = false, rank = 0),
            LayerItem(listOf("ink:s1"), selected = true, rank = 1),
            LayerItem(listOf("object:b"), selected = false, rank = 2)
        )
        val forward = SelectionAndArrowsMath.stepLayers(items, "front")
        assertEquals(listOf("object:a", "object:b", "ink:s1"), forward)

        val backward = SelectionAndArrowsMath.stepLayers(items, "back")
        assertEquals(listOf("ink:s1", "object:a", "object:b"), backward)
    }
}
