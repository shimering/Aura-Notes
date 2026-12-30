package com.auranotes.android.feature.ink

import com.auranotes.android.core.model.ArrowAnchor
import com.auranotes.android.core.model.ArrowKind
import com.auranotes.android.core.model.ArrowPoint
import com.auranotes.android.core.model.ArrowSide
import com.auranotes.android.core.model.NoteArrow
import com.auranotes.android.core.model.PageLayout
import com.auranotes.android.core.model.PenTool
import com.auranotes.android.core.model.SelectMode
import com.auranotes.android.core.model.Stroke
import com.auranotes.android.core.model.StrokeLayer
import com.auranotes.android.core.model.StrokePoint
import com.auranotes.android.core.model.TextBlockLayout
import com.auranotes.android.feature.richtext.PictureLayer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class PagePoint(val x: Double, val y: Double)

data class PageBounds(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double
) {
    val right: Double get() = x + width
    val bottom: Double get() = y + height
    val centerX: Double get() = x + width * 0.5
    val centerY: Double get() = y + height * 0.5
}

data class InkTransform(
    val dx: Double = 0.0,
    val dy: Double = 0.0,
    val scale: Double = 1.0,
    val rotationRad: Double = 0.0,
    val centerX: Double = 0.0,
    val centerY: Double = 0.0
) {
    val isIdentity: Boolean
        get() = abs(dx) < 1e-4 && abs(dy) < 1e-4 && abs(scale - 1.0) < 1e-4 && abs(rotationRad) < 1e-4
}

data class MarqueeGeometry(
    val mode: SelectMode,
    val start: PagePoint,
    val end: PagePoint,
    val points: List<PagePoint> = emptyList()
)

data class ArrowTarget(
    val id: String,
    val bounds: PageBounds,
    val placement: TextBlockLayout? = null
)

data class ArrowGeometry(
    val start: PagePoint,
    val end: PagePoint,
    val control: PagePoint,
    val lineEnd: PagePoint,
    val headTip: PagePoint,
    val headLeft: PagePoint,
    val headRight: PagePoint
)

data class ArrowSnap(
    val point: PagePoint,
    val anchor: ArrowAnchor? = null
)

data class LayerItem(
    val keys: List<String>,
    val selected: Boolean,
    val rank: Int
)

/**
 * Pure-Kotlin port of `src/utils/inkSelection.ts`, `src/utils/pageObjects.ts`,
 * `src/utils/noteArrows.ts`, and `src/utils/pageLayers.ts`.
 */
object SelectionAndArrowsMath {
    const val ARROW_SNAP_DISTANCE = 16.0
    const val OBJECT_SNAP_TOLERANCE = 8.0
    const val CANVAS_TEXT_INSET = 96.0
    private const val MAX_EDITOR_CONTAINER_WIDTH = 896.0 // Tailwind max-w-4xl (56rem)

    /**
     * Exact top-left offset of Web's `.editable-note-content` container inside `.note-paper`
     * (matching `src/components/TextEditor.tsx` `max-w-4xl mx-auto px-6 py-8 md:px-10 md:py-10`
     * and `src/components/InkCanvas.tsx` `CANVAS_TEXT_INSET = 96`).
     *
     * Positioned HTML elements (`left`, `top`) are stored relative to `.editable-note-content`,
     * while ink strokes and arrows are stored in `.note-paper` coordinates.
     */
    fun editorOrigin(layout: PageLayout, pageWidth: Double, isTablet: Boolean): PagePoint {
        val padX = if (isTablet) 40.0 else 24.0
        val padY = if (isTablet) 40.0 else 32.0
        return when (layout) {
            PageLayout.CANVAS -> PagePoint(CANVAS_TEXT_INSET + padX, CANVAS_TEXT_INSET + padY)
            PageLayout.LANDSCAPE -> {
                val centerMargin = max(0.0, (pageWidth - MAX_EDITOR_CONTAINER_WIDTH) * 0.5)
                PagePoint(centerMargin + padX, padY)
            }
            PageLayout.PORTRAIT -> PagePoint(padX, padY)
        }
    }

    // ---- Bounds & Ink Transform ----

    fun getStrokeBounds(stroke: Stroke): PageBounds? {
        if (stroke.points.isEmpty()) return null
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (p in stroke.points) {
            if (p.x < minX) minX = p.x
            if (p.y < minY) minY = p.y
            if (p.x > maxX) maxX = p.x
            if (p.y > maxY) maxY = p.y
        }
        val pad = stroke.width * 0.5
        return PageBounds(
            x = minX - pad,
            y = minY - pad,
            width = max(1.0, (maxX - minX) + pad * 2.0),
            height = max(1.0, (maxY - minY) + pad * 2.0)
        )
    }

    fun getStrokesBounds(strokes: List<Stroke>): PageBounds? {
        var acc: PageBounds? = null
        for (s in strokes) {
            val b = getStrokeBounds(s) ?: continue
            acc = if (acc == null) b else unionBounds(acc, b)
        }
        return acc
    }

    fun unionBounds(a: PageBounds, b: PageBounds): PageBounds {
        val minX = min(a.x, b.x)
        val minY = min(a.y, b.y)
        val maxX = max(a.right, b.right)
        val maxY = max(a.bottom, b.bottom)
        return PageBounds(minX, minY, max(1.0, maxX - minX), max(1.0, maxY - minY))
    }

    fun transformPoint(p: PagePoint, t: InkTransform): PagePoint {
        val rx = (p.x - t.centerX) * t.scale
        val ry = (p.y - t.centerY) * t.scale
        val c = cos(t.rotationRad)
        val s = sin(t.rotationRad)
        return PagePoint(
            x = t.centerX + (rx * c - ry * s) + t.dx,
            y = t.centerY + (rx * s + ry * c) + t.dy
        )
    }

    fun transformStroke(stroke: Stroke, t: InkTransform): Stroke {
        if (t.isIdentity) return stroke
        val newPoints = stroke.points.map { p ->
            val tp = transformPoint(PagePoint(p.x, p.y), t)
            StrokePoint(x = tp.x, y = tp.y, pressure = p.pressure, time = p.time)
        }
        val newWidth = (stroke.width * t.scale).coerceIn(0.5, 128.0)
        return stroke.copy(points = newPoints, width = newWidth)
    }

    fun transformTextBlockPoint(p: PagePoint, layout: TextBlockLayout): PagePoint {
        val c = cos(layout.rotation)
        val s = sin(layout.rotation)
        val sx = p.x * layout.scale
        val sy = p.y * layout.scale
        return PagePoint(
            x = layout.x + sx * c - sy * s,
            y = layout.y + sx * s + sy * c
        )
    }

    fun pointInTextLayer(p: PagePoint, layout: TextBlockLayout): PagePoint {
        val safeScale = if (abs(layout.scale) < 1e-6) 1.0 else layout.scale
        val x = (p.x - layout.x) / safeScale
        val y = (p.y - layout.y) / safeScale
        val c = cos(layout.rotation)
        val s = sin(layout.rotation)
        return PagePoint(x * c + y * s, y * c - x * s)
    }

    // ---- Marquee & Tap Hit-Testing ----

    fun selectStrokeIds(
        strokes: List<Stroke>,
        marquee: MarqueeGeometry,
        enclosed: Boolean = false
    ): Set<String> {
        val minX = min(marquee.start.x, marquee.end.x)
        val minY = min(marquee.start.y, marquee.end.y)
        val maxX = max(marquee.start.x, marquee.end.x)
        val maxY = max(marquee.start.y, marquee.end.y)
        val rect = PageBounds(minX, minY, max(1.0, maxX - minX), max(1.0, maxY - minY))

        val directHits = strokes.filter { stroke ->
            if (stroke.tool == PenTool.ERASER || stroke.points.isEmpty()) return@filter false
            when (marquee.mode) {
                SelectMode.LASSO -> {
                    val poly = marquee.points.takeIf { it.size >= 3 }
                    if (enclosed) {
                        if (poly == null) return@filter false
                        stroke.points.indices.all { i ->
                            val pt = PagePoint(stroke.points[i].x, stroke.points[i].y)
                            pointInPolygon(pt, poly) && (i == 0 || !segmentHitsPolygonBoundary(
                                PagePoint(stroke.points[i - 1].x, stroke.points[i - 1].y), pt, poly
                            ))
                        }
                    } else if (poly != null) {
                        strokeHitsPolygon(stroke, poly)
                    } else {
                        strokeHitsRect(stroke, rect)
                    }
                }
                SelectMode.ELLIPSE -> strokeHitsEllipse(
                    stroke,
                    rect.centerX,
                    rect.centerY,
                    max(1.0, rect.width * 0.5),
                    max(1.0, rect.height * 0.5)
                )
                SelectMode.RECT -> strokeHitsRect(stroke, rect)
            }
        }
        return expandStrokeGroups(strokes, directHits.map { it.id }.toSet())
    }

    fun expandStrokeGroups(strokes: List<Stroke>, seedIds: Set<String>): Set<String> {
        if (seedIds.isEmpty()) return emptySet()
        val groupIds = strokes
            .filter { it.id in seedIds }
            .mapNotNull { it.groupId }
            .toSet()
        if (groupIds.isEmpty()) return seedIds
        return strokes
            .filter { it.id in seedIds || (it.groupId != null && it.groupId in groupIds) }
            .map { it.id }
            .toSet()
    }

    fun marqueeSelectsBox(marquee: MarqueeGeometry, bounds: PageBounds): Boolean {
        val corners = listOf(
            PagePoint(bounds.x, bounds.y),
            PagePoint(bounds.right, bounds.y),
            PagePoint(bounds.x, bounds.bottom),
            PagePoint(bounds.right, bounds.bottom)
        )
        return when (marquee.mode) {
            SelectMode.LASSO -> {
                val poly = marquee.points.takeIf { it.size >= 3 } ?: return false
                corners.all { pointInPolygon(it, poly) }
            }
            SelectMode.ELLIPSE -> {
                val minX = min(marquee.start.x, marquee.end.x)
                val minY = min(marquee.start.y, marquee.end.y)
                val w = max(1.0, abs(marquee.end.x - marquee.start.x))
                val h = max(1.0, abs(marquee.end.y - marquee.start.y))
                val cx = minX + w * 0.5
                val cy = minY + h * 0.5
                corners.all { pointInEllipse(it, cx, cy, w * 0.5, h * 0.5) }
            }
            SelectMode.RECT -> {
                val minX = min(marquee.start.x, marquee.end.x)
                val minY = min(marquee.start.y, marquee.end.y)
                val maxX = max(marquee.start.x, marquee.end.x)
                val maxY = max(marquee.start.y, marquee.end.y)
                bounds.x >= minX && bounds.y >= minY && bounds.right <= maxX && bounds.bottom <= maxY
            }
        }
    }

    fun hitTestStroke(strokes: List<Stroke>, point: PagePoint, tolerance: Double = 10.0): Stroke? {
        for (i in strokes.lastIndex downTo 0) {
            val stroke = strokes[i]
            if (stroke.tool == PenTool.ERASER || stroke.points.isEmpty()) continue
            val radius = max(tolerance, stroke.width * 0.5 + tolerance)
            val r2 = radius * radius
            for (p in stroke.points) {
                val dx = p.x - point.x
                val dy = p.y - point.y
                if (dx * dx + dy * dy <= r2) return stroke
            }
            for (j in 1 until stroke.points.size) {
                val a = PagePoint(stroke.points[j - 1].x, stroke.points[j - 1].y)
                val b = PagePoint(stroke.points[j].x, stroke.points[j].y)
                if (distanceToSegmentSquared(point, a, b) <= r2) return stroke
            }
        }
        return null
    }

    fun hitTestArrow(
        arrows: List<NoteArrow>,
        targets: List<ArrowTarget>,
        point: PagePoint,
        tolerance: Double = 14.0
    ): NoteArrow? {
        for (i in arrows.lastIndex downTo 0) {
            val arrow = arrows[i]
            val geom = arrowGeometry(arrow, targets)
            val r = max(tolerance, arrow.width * 0.5 + tolerance)
            val r2 = r * r
            if (arrow.kind == ArrowKind.CURVED) {
                var prev = geom.start
                val steps = 16
                for (k in 1..steps) {
                    val t = k.toDouble() / steps
                    val inv = 1.0 - t
                    val cur = PagePoint(
                        inv * inv * geom.start.x + 2.0 * inv * t * geom.control.x + t * t * geom.end.x,
                        inv * inv * geom.start.y + 2.0 * inv * t * geom.control.y + t * t * geom.end.y
                    )
                    if (distanceToSegmentSquared(point, prev, cur) <= r2) return arrow
                    prev = cur
                }
            } else {
                if (distanceToSegmentSquared(point, geom.start, geom.end) <= r2) return arrow
            }
        }
        return null
    }

    // ---- Edge Snapping for Object Moves ----

    fun snapObjectMove(
        bounds: PageBounds,
        delta: PagePoint,
        neighbors: List<PageBounds>,
        tolerance: Double = OBJECT_SNAP_TOLERANCE
    ): PagePoint {
        val left = bounds.x + delta.x
        val right = left + bounds.width
        val top = bounds.y + delta.y
        val bottom = top + bounds.height
        var dx = 0.0
        var dy = 0.0
        var bestX = tolerance + 1e-9
        var bestY = tolerance + 1e-9

        for (n in neighbors) {
            val nr = n.right
            val nb = n.bottom
            if (top <= nb + tolerance && bottom >= n.y - tolerance) {
                for (off in doubleArrayOf(n.x - left, nr - right, n.x - right, nr - left)) {
                    if (abs(off) < bestX) {
                        bestX = abs(off)
                        dx = off
                    }
                }
            }
            if (left <= nr + tolerance && right >= n.x - tolerance) {
                for (off in doubleArrayOf(n.y - top, nb - bottom, n.y - bottom, nb - top)) {
                    if (abs(off) < bestY) {
                        bestY = abs(off)
                        dy = off
                    }
                }
            }
        }
        return PagePoint(delta.x + dx, delta.y + dy)
    }

    // ---- Snapping Arrows (exact port of src/utils/noteArrows.ts) ----

    fun arrowControlPoint(start: PagePoint, end: PagePoint): PagePoint {
        val dx = end.x - start.x
        val dy = end.y - start.y
        val length = hypot(dx, dy)
        if (length < 1.0) return start
        return PagePoint(
            x = (start.x + end.x) * 0.5 - (dy / length) * length * 0.22,
            y = (start.y + end.y) * 0.5 + (dx / length) * length * 0.22
        )
    }

    fun lockArrowSides(arrow: NoteArrow, targets: List<ArrowTarget>): NoteArrow {
        fun lock(anchor: ArrowAnchor?, pt: ArrowPoint): ArrowAnchor? {
            if (anchor == null || anchor.side != null) return anchor
            val target = targets.firstOrNull { it.id == anchor.objectId } ?: return anchor
            val objPt = toObject(target, PagePoint(pt.x, pt.y))
            return anchor.copy(side = nearestEdge(target.bounds, objPt).side)
        }
        val sa = lock(arrow.startAnchor, arrow.start)
        val ea = lock(arrow.endAnchor, arrow.end)
        return if (sa == arrow.startAnchor && ea == arrow.endAnchor) arrow
        else arrow.copy(startAnchor = sa, endAnchor = ea)
    }

    fun arrowGeometry(arrow: NoteArrow, targets: List<ArrowTarget>): ArrowGeometry {
        val locked = lockArrowSides(arrow, targets)
        val startTarget = locked.startAnchor?.objectId?.let { id -> targets.firstOrNull { it.id == id } }
        val endTarget = locked.endAnchor?.objectId?.let { id -> targets.firstOrNull { it.id == id } }

        val start = if (startTarget != null && locked.startAnchor?.side != null) {
            toPage(startTarget, edgeCenter(startTarget.bounds, locked.startAnchor.side))
        } else {
            PagePoint(arrow.start.x, arrow.start.y)
        }
        val end = if (endTarget != null && locked.endAnchor?.side != null) {
            toPage(endTarget, edgeCenter(endTarget.bounds, locked.endAnchor.side))
        } else {
            PagePoint(arrow.end.x, arrow.end.y)
        }

        val control = if (arrow.kind == ArrowKind.CURVED) {
            arrow.bend?.let { PagePoint(it.x, it.y) } ?: arrowControlPoint(start, end)
        } else {
            PagePoint((start.x + end.x) * 0.5, (start.y + end.y) * 0.5)
        }

        val headLength = max(9.0, arrow.width * 3.2)
        val tail = if (arrow.kind == ArrowKind.CURVED) control else start
        val dx = end.x - tail.x
        val dy = end.y - tail.y
        val dir = hypot(dx, dy)
        val ux = if (dir > 0.001) dx / dir else 1.0
        val uy = if (dir > 0.001) dy / dir else 0.0
        val baseX = end.x - ux * headLength
        val baseY = end.y - uy * headLength
        val halfW = headLength * 0.4

        return ArrowGeometry(
            start = start,
            end = end,
            control = control,
            lineEnd = PagePoint(end.x - ux * headLength * 0.85, end.y - uy * headLength * 0.85),
            headTip = end,
            headLeft = PagePoint(baseX - uy * halfW, baseY + ux * halfW),
            headRight = PagePoint(baseX + uy * halfW, baseY - ux * halfW)
        )
    }

    fun snapArrowPoint(
        point: PagePoint,
        targets: List<ArrowTarget>,
        tolerance: Double = ARROW_SNAP_DISTANCE
    ): ArrowSnap {
        var best = ArrowSnap(point, null)
        var bestDist = Double.POSITIVE_INFINITY
        for (target in targets) {
            if (target.bounds.width <= 0.0 || target.bounds.height <= 0.0) continue
            val edge = nearestEdge(target.bounds, toObject(target, point))
            val dist = edge.distance * (target.placement?.scale ?: 1.0)
            if (dist > tolerance || dist >= bestDist) continue
            bestDist = dist
            best = ArrowSnap(
                point = toPage(target, edge.point),
                anchor = ArrowAnchor(objectId = target.id, side = edge.side)
            )
        }
        return best
    }

    fun moveArrow(arrow: NoteArrow, delta: PagePoint): NoteArrow = arrow.copy(
        start = ArrowPoint(arrow.start.x + delta.x, arrow.start.y + delta.y),
        end = ArrowPoint(arrow.end.x + delta.x, arrow.end.y + delta.y),
        bend = arrow.bend?.let { ArrowPoint(it.x + delta.x, it.y + delta.y) },
        startAnchor = null,
        endAnchor = null
    )

    fun withArrowKind(arrow: NoteArrow, kind: ArrowKind): NoteArrow = arrow.copy(
        kind = kind,
        bend = if (kind == ArrowKind.STRAIGHT) null else arrow.bend
    )

    // ---- Z-Order Layering (exact port of src/utils/pageLayers.ts) ----

    fun stepLayers(items: List<LayerItem>, direction: String): List<String>? {
        val stack = items.sortedBy { it.rank }.toMutableList()
        val step = if (direction == "front") 1 else -1
        var moved = false
        var i = if (step == 1) stack.size - 2 else 1
        while (i >= 0 && i < stack.size) {
            if (stack[i].selected && !stack[i + step].selected) {
                val tmp = stack[i]
                stack[i] = stack[i + step]
                stack[i + step] = tmp
                moved = true
            }
            i -= step
        }
        return if (moved) stack.flatMap { it.keys } else null
    }

    fun layerRanks(order: List<String>?): Map<String, Int> {
        if (order.isNullOrEmpty()) return emptyMap()
        val ranks = LinkedHashMap<String, Int>(order.size)
        order.forEachIndexed { i, key -> ranks[key] = i - order.size - 20 }
        return ranks
    }

    fun inkRank(stroke: Stroke, ranks: Map<String, Int>): Int {
        val key = "ink:${stroke.id}"
        val saved = ranks[key] ?: if (key.contains("~e")) ranks[key.substringBefore("~e")] else null
        return saved ?: if (stroke.layer == StrokeLayer.BACK) -10 else 30
    }

    fun objectRank(objectId: String, pictureLayer: PictureLayer?, ranks: Map<String, Int>): Int {
        return ranks["object:$objectId"] ?: when (pictureLayer) {
            PictureLayer.FRONT -> 37
            PictureLayer.BACK -> -11
            null -> 0
        }
    }

    fun arrowRank(arrowId: String, ranks: Map<String, Int>): Int {
        return ranks["arrow:$arrowId"] ?: 35
    }

    // ---- Internal Geometry Helpers ----

    private data class EdgeCandidate(val point: PagePoint, val side: ArrowSide, val distance: Double, val normal: Double)

    private fun toPage(target: ArrowTarget, pt: PagePoint): PagePoint =
        target.placement?.let { transformTextBlockPoint(pt, it) } ?: pt

    private fun toObject(target: ArrowTarget, pt: PagePoint): PagePoint =
        target.placement?.let { pointInTextLayer(pt, it) } ?: pt

    private fun edgeCenter(b: PageBounds, side: ArrowSide): PagePoint = PagePoint(
        x = when (side) {
            ArrowSide.LEFT -> b.x
            ArrowSide.RIGHT -> b.right
            else -> b.centerX
        },
        y = when (side) {
            ArrowSide.TOP -> b.y
            ArrowSide.BOTTOM -> b.bottom
            else -> b.centerY
        }
    )

    private fun nearestEdge(b: PageBounds, pt: PagePoint): EdgeCandidate {
        val candidates = ArrowSide.entries.map { side ->
            val edgeX = when (side) {
                ArrowSide.LEFT -> b.x
                ArrowSide.RIGHT -> b.right
                else -> pt.x.coerceIn(b.x, b.right)
            }
            val edgeY = when (side) {
                ArrowSide.TOP -> b.y
                ArrowSide.BOTTOM -> b.bottom
                else -> pt.y.coerceIn(b.y, b.bottom)
            }
            val dist = hypot(edgeX - pt.x, edgeY - pt.y)
            val normal = if (side == ArrowSide.LEFT || side == ArrowSide.RIGHT) abs(edgeX - pt.x) else abs(edgeY - pt.y)
            EdgeCandidate(edgeCenter(b, side), side, dist, normal)
        }
        return candidates.reduce { best, c ->
            if (c.distance < best.distance || (c.distance == best.distance && c.normal > best.normal)) c else best
        }
    }

    private fun pointInRect(pt: PagePoint, r: PageBounds): Boolean =
        pt.x >= r.x && pt.x <= r.right && pt.y >= r.y && pt.y <= r.bottom

    private fun pointInEllipse(pt: PagePoint, cx: Double, cy: Double, rx: Double, ry: Double): Boolean {
        val dx = (pt.x - cx) / max(1.0, rx)
        val dy = (pt.y - cy) / max(1.0, ry)
        return dx * dx + dy * dy <= 1.0
    }

    private fun orientation(a: PagePoint, b: PagePoint, c: PagePoint): Double =
        (b.y - a.y) * (c.x - b.x) - (b.x - a.x) * (c.y - b.y)

    private fun onSegment(a: PagePoint, b: PagePoint, c: PagePoint): Boolean =
        min(a.x, c.x) <= b.x && b.x <= max(a.x, c.x) &&
            min(a.y, c.y) <= b.y && b.y <= max(a.y, c.y)

    fun segmentsIntersect(a: PagePoint, b: PagePoint, c: PagePoint, d: PagePoint): Boolean {
        val o1 = orientation(a, b, c)
        val o2 = orientation(a, b, d)
        val o3 = orientation(c, d, a)
        val o4 = orientation(c, d, b)
        if (o1 * o2 < 0.0 && o3 * o4 < 0.0) return true
        if (o1 == 0.0 && onSegment(a, c, b)) return true
        if (o2 == 0.0 && onSegment(a, d, b)) return true
        if (o3 == 0.0 && onSegment(c, a, d)) return true
        if (o4 == 0.0 && onSegment(c, b, d)) return true
        return false
    }

    private fun segmentCrossesRect(a: PagePoint, b: PagePoint, r: PageBounds): Boolean {
        val tl = PagePoint(r.x, r.y)
        val tr = PagePoint(r.right, r.y)
        val br = PagePoint(r.right, r.bottom)
        val bl = PagePoint(r.x, r.bottom)
        return segmentsIntersect(a, b, tl, tr) ||
            segmentsIntersect(a, b, tr, br) ||
            segmentsIntersect(a, b, br, bl) ||
            segmentsIntersect(a, b, bl, tl)
    }

    private fun segmentCrossesEllipse(
        a: PagePoint,
        b: PagePoint,
        cx: Double,
        cy: Double,
        rx: Double,
        ry: Double
    ): Boolean {
        val ax = (a.x - cx) / rx
        val ay = (a.y - cy) / ry
        val bx = (b.x - cx) / rx
        val by = (b.y - cy) / ry
        val dx = bx - ax
        val dy = by - ay
        val qa = dx * dx + dy * dy
        if (qa == 0.0) return false
        val qb = 2.0 * (ax * dx + ay * dy)
        val qc = ax * ax + ay * ay - 1.0
        val disc = qb * qb - 4.0 * qa * qc
        if (disc < 0.0) return false
        val root = kotlin.math.sqrt(disc)
        val t1 = (-qb - root) / (2.0 * qa)
        val t2 = (-qb + root) / (2.0 * qa)
        val eps = 1e-6
        return (t1 >= -eps && t1 <= 1.0 + eps) || (t2 >= -eps && t2 <= 1.0 + eps)
    }

    private fun pointInPolygon(pt: PagePoint, polygon: List<PagePoint>): Boolean {
        var inside = false
        var j = polygon.lastIndex
        for (i in polygon.indices) {
            val a = polygon[i]
            val b = polygon[j]
            val intersects = (a.y > pt.y) != (b.y > pt.y) &&
                pt.x < ((b.x - a.x) * (pt.y - a.y)) / (b.y - a.y) + a.x
            if (intersects) inside = !inside
            j = i
        }
        return inside
    }

    private fun segmentHitsPolygonBoundary(a: PagePoint, b: PagePoint, polygon: List<PagePoint>): Boolean {
        var j = polygon.lastIndex
        for (i in polygon.indices) {
            if (segmentsIntersect(a, b, polygon[j], polygon[i])) return true
            j = i
        }
        return false
    }

    private fun strokeHitsRect(stroke: Stroke, rect: PageBounds): Boolean {
        for (p in stroke.points) {
            if (pointInRect(PagePoint(p.x, p.y), rect)) return true
        }
        for (i in 1 until stroke.points.size) {
            val a = PagePoint(stroke.points[i - 1].x, stroke.points[i - 1].y)
            val b = PagePoint(stroke.points[i].x, stroke.points[i].y)
            if (segmentCrossesRect(a, b, rect)) return true
        }
        return false
    }

    private fun strokeHitsEllipse(stroke: Stroke, cx: Double, cy: Double, rx: Double, ry: Double): Boolean {
        for (p in stroke.points) {
            if (pointInEllipse(PagePoint(p.x, p.y), cx, cy, rx, ry)) return true
        }
        for (i in 1 until stroke.points.size) {
            val a = PagePoint(stroke.points[i - 1].x, stroke.points[i - 1].y)
            val b = PagePoint(stroke.points[i].x, stroke.points[i].y)
            if (segmentCrossesEllipse(a, b, cx, cy, rx, ry)) return true
        }
        return false
    }

    private fun strokeHitsPolygon(stroke: Stroke, polygon: List<PagePoint>): Boolean {
        for (p in stroke.points) {
            if (pointInPolygon(PagePoint(p.x, p.y), polygon)) return true
        }
        for (i in 1 until stroke.points.size) {
            val a = PagePoint(stroke.points[i - 1].x, stroke.points[i - 1].y)
            val b = PagePoint(stroke.points[i].x, stroke.points[i].y)
            if (segmentHitsPolygonBoundary(a, b, polygon)) return true
        }
        return false
    }

    fun distanceToSegmentSquared(point: PagePoint, a: PagePoint, b: PagePoint): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        val t = if (len2 > 0.0) {
            (((point.x - a.x) * dx + (point.y - a.y) * dy) / len2).coerceIn(0.0, 1.0)
        } else 0.0
        val x = a.x + t * dx
        val y = a.y + t * dy
        val px = point.x - x
        val py = point.y - y
        return px * px + py * py
    }
}
