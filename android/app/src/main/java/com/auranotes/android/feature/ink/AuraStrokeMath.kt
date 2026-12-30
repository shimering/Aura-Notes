package com.auranotes.android.feature.ink

import com.auranotes.android.core.model.PenTool
import com.auranotes.android.core.model.Stroke
import com.auranotes.android.core.model.StrokePoint
import com.auranotes.android.core.model.WritingOptions
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Exact Kotlin port of Aura Notes web ink math (`src/utils/inkSmoothing.ts` & `src/utils/writing.ts`).
 * All geometry runs in CSS-px page coordinates for 100% parity with the web PWA.
 */
object AuraStrokeMath {

    fun getPressureWidth(baseWidth: Double, pressure: Double, tool: PenTool): Double {
        if (tool == PenTool.HIGHLIGHTER) return baseWidth * 2.8
        if (tool == PenTool.ERASER) return baseWidth * 2.5
        val normalized = if (pressure > 0.0) pressure else 0.5
        return if (tool == PenTool.FOUNTAIN) {
            baseWidth * (0.2 + 1.6 * normalized.pow(1.3))
        } else {
            baseWidth * (0.5 + 0.9 * normalized)
        }
    }

    fun distance(a: StrokePoint, b: StrokePoint): Double = hypot(a.x - b.x, a.y - b.y)

    fun distanceToSegmentSquared(
        px: Double,
        py: Double,
        ax: Double,
        ay: Double,
        bx: Double,
        by: Double
    ): Double {
        val dx = bx - ax
        val dy = by - ay
        val lenSq = dx * dx + dy * dy
        if (lenSq == 0.0) {
            val ex = px - ax
            val ey = py - ay
            return ex * ex + ey * ey
        }
        val t = (((px - ax) * dx + (py - ay) * dy) / lenSq).coerceIn(0.0, 1.0)
        val cx = ax + dx * t
        val cy = ay + dy * t
        val ex = px - cx
        val ey = py - cy
        return ex * ex + ey * ey
    }

    fun isPointNearStroke(stroke: Stroke, px: Double, py: Double, radius: Double = 24.0): Boolean {
        val r2 = radius * radius
        val pts = stroke.points
        for (i in pts.indices) {
            val pt = pts[i]
            val dx = pt.x - px
            val dy = pt.y - py
            if (dx * dx + dy * dy <= r2) return true
            if (i > 0) {
                val prev = pts[i - 1]
                if (distanceToSegmentSquared(px, py, prev.x, prev.y, pt.x, pt.y) <= r2) {
                    return true
                }
            }
        }
        return false
    }

    data class EraseResult(val remaining: List<Stroke>, val hasErased: Boolean)

    fun eraseStrokesNearPoint(
        strokes: List<Stroke>,
        px: Double,
        py: Double,
        radius: Double = 24.0
    ): EraseResult {
        var hasErased = false
        val remaining = strokes.filter { s ->
            if (s.tool == PenTool.ERASER) return@filter false
            val hit = isPointNearStroke(s, px, py, radius)
            if (hit) hasErased = true
            !hit
        }
        return EraseResult(remaining, hasErased)
    }

    private fun interpolatePoint(a: StrokePoint, b: StrokePoint, t: Double): StrokePoint =
        StrokePoint(
            x = a.x + (b.x - a.x) * t,
            y = a.y + (b.y - a.y) * t,
            pressure = a.pressure + (b.pressure - a.pressure) * t,
            time = (a.time + (b.time - a.time) * t).toLong()
        )

    private fun segmentCircleIntersections(
        a: StrokePoint,
        b: StrokePoint,
        cx: Double,
        cy: Double,
        radius: Double
    ): List<Double> {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val fx = a.x - cx
        val fy = a.y - cy
        val a2 = dx * dx + dy * dy
        if (a2 == 0.0) return emptyList()
        val b2 = 2.0 * (fx * dx + fy * dy)
        val c2 = fx * fx + fy * fy - radius * radius
        val disc = b2 * b2 - 4.0 * a2 * c2
        if (disc < 0.0) return emptyList()
        val sqrtD = sqrt(disc)
        val eps = 1e-6
        val t1 = (-b2 - sqrtD) / (2.0 * a2)
        val t2 = (-b2 + sqrtD) / (2.0 * a2)
        val result = mutableListOf<Double>()
        if (t1 >= -eps && t1 <= 1.0 + eps) result.add(t1.coerceIn(0.0, 1.0))
        if (t2 >= -eps && t2 <= 1.0 + eps) {
            val clamped = t2.coerceIn(0.0, 1.0)
            if (result.isEmpty() || abs(clamped - result.last()) > eps) {
                result.add(clamped)
            }
        }
        return result
    }

    private fun splitStrokeAroundCircle(
        stroke: Stroke,
        cx: Double,
        cy: Double,
        radius: Double
    ): List<List<StrokePoint>>? {
        val points = stroke.points
        if (points.isEmpty()) return null
        val rSq = radius * radius
        fun inside(p: StrokePoint): Boolean {
            val dx = p.x - cx
            val dy = p.y - cy
            return dx * dx + dy * dy <= rSq
        }

        val firstInside = inside(points[0])
        var changed = firstInside
        var current = if (firstInside) mutableListOf() else mutableListOf(points[0])
        val pieces = mutableListOf<List<StrokePoint>>()

        fun endRun() {
            if (current.isNotEmpty()) {
                pieces.add(current)
                current = mutableListOf()
            }
        }

        fun addPoint(p: StrokePoint) {
            val last = current.lastOrNull()
            if (last == null || last.x != p.x || last.y != p.y) {
                current.add(p)
            }
        }

        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            val aIn = inside(a)
            val bIn = inside(b)
            when {
                !aIn && !bIn -> {
                    val ts = segmentCircleIntersections(a, b, cx, cy, radius)
                    if (ts.size >= 2) {
                        addPoint(interpolatePoint(a, b, ts[0]))
                        endRun()
                        current = mutableListOf(interpolatePoint(a, b, ts[1]))
                        addPoint(b)
                        changed = true
                    } else {
                        addPoint(b)
                    }
                }
                aIn && bIn -> endRun()
                !aIn && bIn -> {
                    val ts = segmentCircleIntersections(a, b, cx, cy, radius)
                    if (ts.isNotEmpty()) addPoint(interpolatePoint(a, b, ts[0]))
                    endRun()
                    changed = true
                }
                else -> {
                    val ts = segmentCircleIntersections(a, b, cx, cy, radius)
                    val exitT = if (ts.isNotEmpty()) ts.last() else 0.0
                    current = mutableListOf(interpolatePoint(a, b, exitT))
                    addPoint(b)
                    changed = true
                }
            }
        }
        endRun()
        return if (changed) pieces else null
    }

    fun eraseStrokesPartial(
        strokes: List<Stroke>,
        px: Double,
        py: Double,
        radius: Double = 24.0
    ): EraseResult {
        if (strokes.isEmpty()) return EraseResult(strokes, false)
        val safeRadius = max(1.0, radius)
        val remaining = mutableListOf<Stroke>()
        var hasErased = false

        for (stroke in strokes) {
            if (stroke.tool == PenTool.ERASER) continue
            val padding = if (stroke.tool == PenTool.HIGHLIGHTER) stroke.width * 1.4 else stroke.width / 2.0
            val pieces = splitStrokeAroundCircle(stroke, px, py, safeRadius + padding)
            if (pieces == null) {
                remaining.add(stroke)
                continue
            }
            hasErased = true
            val baseId = stroke.id.substringBefore("~e")
            pieces.forEachIndexed { index, piece ->
                remaining.add(
                    stroke.copy(
                        id = "$baseId~e$index",
                        points = piece
                    )
                )
            }
        }
        return EraseResult(remaining, hasErased)
    }

    // ---- Writing refinement & single-stroke shape recognition ----

    private fun pathLength(path: List<StrokePoint>): Double {
        var sum = 0.0
        for (i in 1 until path.size) {
            sum += distance(path[i - 1], path[i])
        }
        return sum
    }

    private fun resample(points: List<StrokePoint>, count: Int): List<StrokePoint> {
        val lengths = DoubleArray(points.size)
        for (i in 1 until points.size) {
            lengths[i] = lengths[i - 1] + distance(points[i - 1], points[i])
        }
        val total = lengths.last()
        var j = 1
        val raw = List(count) { i ->
            val target = total * i / (count - 1)
            while (j < points.size - 1 && lengths[j] < target) j++
            val a = points[j - 1]
            val b = points[j]
            val seg = lengths[j] - lengths[j - 1]
            val t = if (seg == 0.0) 0.0 else (target - lengths[j - 1]) / seg
            a.copy(
                x = a.x + (b.x - a.x) * t,
                y = a.y + (b.y - a.y) * t
            )
        }
        return raw.mapIndexed { i, p ->
            if (i == 0 || i == count - 1) p
            else {
                val a = raw[i - 1]
                val b = raw[i + 1]
                p.copy(
                    x = (a.x + 2.0 * p.x + b.x) / 4.0,
                    y = (a.y + 2.0 * p.y + b.y) / 4.0
                )
            }
        }
    }

    private fun recognizePolygon(
        points: List<StrokePoint>,
        length: Double,
        tolerance: Double
    ): List<StrokePoint>? {
        fun farthest(from: StrokePoint): StrokePoint =
            points.maxBy { distance(from, it) }

        val startIdx = points.indexOf(farthest(farthest(points[0]))).coerceAtLeast(0)
        val loop = points.subList(startIdx, points.size) + points.subList(0, startIdx + 1)
        val corners = mutableListOf(0, loop.lastIndex)

        while (corners.size <= 5) {
            var largest = tolerance
            var insertAt = 0
            var splitIdx = 0
            for (j in 1 until corners.size) {
                val a = loop[corners[j - 1]]
                val b = loop[corners[j]]
                val span = distance(a, b)
                for (i in (corners[j - 1] + 1) until corners[j]) {
                    val p = loop[i]
                    val deviation = if (span > 0.0) {
                        abs((p.x - a.x) * (b.y - a.y) - (p.y - a.y) * (b.x - a.x)) / span
                    } else {
                        distance(a, p)
                    }
                    if (deviation > largest) {
                        largest = deviation
                        insertAt = j
                        splitIdx = i
                    }
                }
            }
            if (insertAt == 0) break
            corners.add(insertAt, splitIdx)
        }

        val vertices = corners.dropLast(1).map { loop[it] }.toMutableList()
        val n = vertices.size
        if (n != 3 && n != 4) return null

        var perimeter = 0.0
        for (i in 0 until n) {
            val a = vertices[i]
            val b = vertices[(i + 1) % n]
            val c = vertices[(i + 2) % n]
            val edge = distance(a, b)
            val nextEdge = distance(b, c)
            if (edge < 4.0 * tolerance || nextEdge == 0.0) return null
            perimeter += edge
            val cosine = ((a.x - b.x) * (c.x - b.x) + (a.y - b.y) * (c.y - b.y)) / (edge * nextEdge)
            if (abs(cosine) > if (n == 4) 0.38 else 0.93) return null
        }
        if (abs(length / perimeter - 1.0) > 0.22) return null

        if (n == 4) {
            val a = vertices[0]
            val b = vertices[1]
            val c = vertices[2]
            val d = vertices[3]
            val angle = atan2(b.y - a.y + c.y - d.y, b.x - a.x + c.x - d.x)
            val axis = round(angle / (PI / 2.0)) * (PI / 2.0)
            val theta = if (abs(angle - axis) < 0.1) axis else angle
            val cosT = cos(theta)
            val sinT = sin(theta)
            val u = vertices.map { it.x * cosT + it.y * sinT }
            val v = vertices.map { it.y * cosT - it.x * sinT }
            for (i in 0 until 4) {
                val along = (u[i] + u[3 - i]) / 2.0
                val across = (v[i] + v[i xor 1]) / 2.0
                vertices[i] = vertices[i].copy(
                    x = along * cosT - across * sinT,
                    y = along * sinT + across * cosT
                )
            }
        }

        // Duplicate interior vertices so the midpoint Bézier renderer draws sharp corners.
        val out = mutableListOf<StrokePoint>()
        out.add(vertices[0])
        for (i in 1 until vertices.size) {
            out.add(vertices[i])
            out.add(vertices[i])
        }
        out.add(vertices[0])
        return out
    }

    private fun recognizeOval(
        path: List<StrokePoint>,
        first: StrokePoint,
        last: StrokePoint
    ): List<StrokePoint>? {
        val ring = resample(path + path[0], 97).dropLast(1)
        val meanX = ring.sumOf { it.x } / ring.size
        val meanY = ring.sumOf { it.y } / ring.size
        var cross = 0.0
        var diff = 0.0
        for (p in ring) {
            val x = p.x - meanX
            val y = p.y - meanY
            cross += 2.0 * x * y
            diff += x * x - y * y
        }
        val tilt = atan2(cross, diff) / 2.0
        val cosT = cos(tilt)
        val sinT = sin(tilt)
        fun u(p: StrokePoint) = cosT * p.x + sinT * p.y
        fun v(p: StrokePoint) = cosT * p.y - sinT * p.x

        fun bounds(values: List<Double>): Pair<Double, Double> {
            val sorted = values.sorted()
            val low = sorted[2]
            val high = sorted[sorted.size - 3]
            return ((high + low) / 2.0) to ((high - low) / 2.0)
        }

        val (cx, rx) = bounds(ring.map(::u))
        val (cy, ry) = bounds(ring.map(::v))
        if (min(rx, ry) < 10.0) return null

        fun angleOf(p: StrokePoint) = atan2((v(p) - cy) / ry, (u(p) - cx) / rx)
        val start = angleOf(first)
        var prev = start
        var error = 0.0
        var rotation = 0.0
        for (p in path) {
            val delta = hypot((u(p) - cx) / rx, (v(p) - cy) / ry) - 1.0
            if (abs(delta) > 0.36) return null
            error += delta * delta
            val cur = angleOf(p)
            rotation += atan2(sin(cur - prev), cos(cur - prev))
            prev = cur
        }
        if (error / path.size > 0.011 || abs(abs(rotation) - 2.0 * PI) > 0.95) return null

        val isRound = abs(rx - ry) < 0.13 * max(rx, ry)
        val a = if (isRound) (rx + ry) / 2.0 else rx
        val b = if (isRound) a else ry
        val rotSign = if (rotation == 0.0) 1.0 else sign(rotation)

        return List(65) { i ->
            val theta = start + rotSign * 2.0 * PI * i / 64.0
            val lx = cx + a * cos(theta)
            val ly = cy + b * sin(theta)
            StrokePoint(
                x = cosT * lx - sinT * ly,
                y = sinT * lx + cosT * ly,
                pressure = first.pressure,
                time = first.time + ((last.time - first.time) * i / 64L)
            )
        }
    }

    private fun recognizeShape(points: List<StrokePoint>): List<StrokePoint>? {
        val first = points.first()
        val last = points.last()
        val span = distance(first, last)
        if (span >= 36.0) {
            val line = resample(points, 24)
            val limit = (span * 0.065).coerceIn(3.0, 12.0)
            if (pathLength(line) < span * 1.12 &&
                line.all { p ->
                    abs((p.x - first.x) * (last.y - first.y) - (p.y - first.y) * (last.x - first.x)) <= span * limit
                }
            ) {
                return listOf(first, last)
            }
        }
        if (points.size < 4) return null
        val path = if (points.size < 12) points else resample(points, 65)
        val minX = path.minOf { it.x }
        val maxX = path.maxOf { it.x }
        val minY = path.minOf { it.y }
        val maxY = path.maxOf { it.y }
        val width = maxX - minX
        val height = maxY - minY
        val size = min(width, height)
        val length = pathLength(path)
        if (size < 24.0 || span > min(length * 0.14, hypot(width, height) * 0.29)) return null

        val tolerance = (size * 0.10).coerceIn(3.0, 18.0)
        var corners = recognizePolygon(path, length, tolerance)
        if (corners == null) {
            val ellipse = if (points.size >= 8) recognizeOval(path, first, last) else null
            corners = ellipse ?: recognizePolygon(path, length, tolerance * 1.4)
        }
        return corners?.let { shape ->
            val avgPressure = points.sumOf { it.pressure } / points.size
            val denom = max(1, shape.size - 1)
            shape.mapIndexed { i, p ->
                p.copy(
                    pressure = avgPressure,
                    time = first.time + ((last.time - first.time) * i / denom)
                )
            }
        }
    }

    fun refineInk(points: List<StrokePoint>, options: WritingOptions, tool: PenTool): List<StrokePoint> {
        if (points.size < 3 || tool == PenTool.HIGHLIGHTER || tool == PenTool.ERASER) return points
        if (options.shapes) {
            recognizeShape(points)?.let { return it }
        }
        if (!options.smoothing) return points
        return points.mapIndexed { i, p ->
            if (i == 0 || i == points.lastIndex) return@mapIndexed p
            val a = points[i - 1]
            val b = points[i + 1]
            if ((p.x - a.x) * (b.x - p.x) + (p.y - a.y) * (b.y - p.y) <= 0.0) return@mapIndexed p
            val dx = (a.x + b.x - 2.0 * p.x) / 4.0
            val dy = (a.y + b.y - 2.0 * p.y) / 4.0
            val scale = max(1.0, hypot(dx, dy) / 1.5)
            p.copy(x = p.x + dx / scale, y = p.y + dy / scale)
        }
    }

    fun getPageBaseSize(layout: com.auranotes.android.core.model.PageLayout?): Pair<Float, Float> =
        when (layout) {
            com.auranotes.android.core.model.PageLayout.LANDSCAPE -> 1123f to 794f
            com.auranotes.android.core.model.PageLayout.CANVAS -> 390f to 844f
            else -> 794f to 1123f
        }

    fun getPageDimensions(
        layout: com.auranotes.android.core.model.PageLayout?,
        strokes: List<Stroke>
    ): Pair<Float, Float> {
        val (baseW, baseH) = getPageBaseSize(layout)
        if (layout != com.auranotes.android.core.model.PageLayout.CANVAS) {
            return baseW to baseH
        }
        var maxX = baseW
        var maxY = baseH
        for (stroke in strokes) {
            if (stroke.tool == PenTool.ERASER) continue
            for (pt in stroke.points) {
                if (pt.x.toFloat() > maxX) maxX = pt.x.toFloat()
                if (pt.y.toFloat() > maxY) maxY = pt.y.toFloat()
            }
        }
        return kotlin.math.ceil(maxX + 195f) to kotlin.math.ceil(maxY + 422f)
    }
}

/**
 * Snapshot-based Undo/Redo stack matching `src/utils/inkHistory.ts` (cap = 100).
 */
class InkHistory(private val maxSteps: Int = 100) {
    private val past = ArrayDeque<List<Stroke>>()
    private val future = ArrayDeque<List<Stroke>>()

    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    fun clear() {
        past.clear()
        future.clear()
    }

    fun record(before: List<Stroke>) {
        if (past.size >= maxSteps) {
            past.removeFirst()
        }
        past.addLast(before)
        future.clear()
    }

    fun undo(current: List<Stroke>): List<Stroke>? {
        val previous = past.removeLastOrNull() ?: return null
        if (future.size >= maxSteps) {
            future.removeFirst()
        }
        future.addLast(current)
        return previous
    }

    fun redo(current: List<Stroke>): List<Stroke>? {
        val next = future.removeLastOrNull() ?: return null
        if (past.size >= maxSteps) {
            past.removeFirst()
        }
        past.addLast(current)
        return next
    }
}

/**
 * Velocity-adaptive exponential filter that damps 240Hz S-Pen micro-jitter
 * and pressure spikes on small slow writing while tracking fast sweeps 1:1.
 */
class StrokeSmoother {
    private var sx = 0.0
    private var sy = 0.0
    private var sp = 0.5
    private var initialized = false

    fun reset(first: StrokePoint): StrokePoint {
        sx = first.x
        sy = first.y
        sp = first.pressure
        initialized = true
        return first
    }

    fun filter(raw: StrokePoint): StrokePoint {
        if (!initialized) return reset(raw)
        val dist = hypot(raw.x - sx, raw.y - sy)
        val alphaPos = (0.45 + (dist / 10.0) * 0.45).coerceIn(0.45, 0.90)
        sx += (raw.x - sx) * alphaPos
        sy += (raw.y - sy) * alphaPos
        sp = sp * 0.72 + raw.pressure * 0.28
        return StrokePoint(x = sx, y = sy, pressure = sp, time = raw.time)
    }
}
