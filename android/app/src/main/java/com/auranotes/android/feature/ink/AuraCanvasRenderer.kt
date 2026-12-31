package com.auranotes.android.feature.ink

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import com.auranotes.android.core.model.ArrowKind
import com.auranotes.android.core.model.InkBackground
import com.auranotes.android.core.model.NoteArrow
import com.auranotes.android.core.model.PageLayout
import com.auranotes.android.core.model.PenTool
import com.auranotes.android.core.model.SelectMode
import com.auranotes.android.core.model.Stroke
import com.auranotes.android.core.model.StrokeLayer
import com.auranotes.android.core.ui.theme.liftDarkSheetInkColor
import com.auranotes.android.core.ui.theme.parseHexColor
import com.auranotes.android.core.ui.theme.resolvePaperColorInt
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

data class PageCamera(
    val zoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f
) {
    fun screenToPageX(sx: Float): Float = (sx - panX) / zoom
    fun screenToPageY(sy: Float): Float = (sy - panY) / zoom
}

data class RenderScene(
    val strokes: List<Stroke>,
    val inkBackground: InkBackground,
    val pageColor: String?,
    val pageLayout: PageLayout,
    val isDark: Boolean,
    val isTablet: Boolean,
    val camera: PageCamera,
    val pageWidth: Float,
    val pageHeight: Float,
    val arrows: List<NoteArrow> = emptyList(),
    val arrowTargets: List<ArrowTarget> = emptyList(),
    val layerOrder: List<String>? = null,
    val selectedStrokeIds: Set<String> = emptySet(),
    val selectedArrowId: String? = null,
    val selectionTransform: InkTransform? = null,
    val pdfImageDataUri: String? = null,
    /**
     * When non-null, [drawScene] only draws ink strokes and arrows with `rank < maxRankExclusive`
     * so higher-ranked ink/arrows can be interleaved above positioned [PageObject]s in Compose.
     */
    val maxRankExclusive: Int? = null
)

data class HoverCursorUi(
    val screenX: Float,
    val screenY: Float,
    val radiusPx: Float,
    val isEraser: Boolean,
    val colorInt: Int
)

/**
 * High-performance Android Canvas renderer for Aura Notes.
 * - Uses cached BitmapShaders for desk dots & ruling patterns (O(1) draw calls).
 * - Keeps separate `paperClipPath` and `highlighterPath` so clip paths are never mutated.
 * - Uses analytic subdivided `drawLine()` for pen/fountain/eraser strokes instead of
 *   hundreds of tiny `Path.quadTo()` calls, eliminating HWUI/GPU tessellation spikes.
 */
class AuraCanvasRenderer {
    private val deskPaint = Paint()
    private val deskTilePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
    }
    private val rulingTilePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        isDither = true
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val eraserXfer = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    private val multiplyXfer = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
    private val paperClipPath = Path()
    private val highlighterPath = Path()
    private val overlayPath = Path()
    private val arrowPath = Path()
    private val reusableRect = RectF()
    private val shaderMatrix = Matrix()
    private val marqueeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF7C3AED.toInt()
        strokeWidth = 2f
    }
    private val marqueeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x1A7C3AED
    }
    private val snapHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xCC7C3AED.toInt()
        strokeWidth = 2.5f
    }

    // Cached BitmapShader tiles
    private var cachedDeskKey: Long = 0L
    private var cachedDeskShader: BitmapShader? = null

    private var cachedRulingBg: InkBackground? = null
    private var cachedRulingDark: Boolean? = null
    private var cachedRulingShader: BitmapShader? = null

    private var cachedPdfKey: String? = null
    private var cachedPdfBitmap: Bitmap? = null

    private fun getPdfBackgroundBitmap(dataUri: String?): Bitmap? {
        if (dataUri.isNullOrBlank()) return null
        if (cachedPdfKey == dataUri && cachedPdfBitmap != null) return cachedPdfBitmap
        cachedPdfBitmap?.recycle()
        cachedPdfBitmap = null
        cachedPdfKey = dataUri
        val bmp = com.auranotes.android.feature.tools.PdfEngine.decodeBase64Bitmap(dataUri)
        cachedPdfBitmap = bmp
        return bmp
    }

    private fun getDeskShader(spacingPx: Float, isDark: Boolean): BitmapShader {
        val tile = spacingPx.roundToInt().coerceIn(12, 64)
        val key = (tile.toLong() shl 1) or (if (isDark) 1L else 0L)
        if (cachedDeskShader != null && cachedDeskKey == key) return cachedDeskShader!!
        val bmp = Bitmap.createBitmap(tile, tile, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDark) Color.argb(14, 255, 255, 255) else Color.argb(18, 15, 23, 42)
            style = Paint.Style.FILL
        }
        val half = tile * 0.5f
        c.drawCircle(half, half, 1.35f, p)
        return BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).also {
            cachedDeskKey = key
            cachedDeskShader = it
            deskTilePaint.shader = it
        }
    }

    private fun getRulingShader(bg: InkBackground, isDark: Boolean): BitmapShader? {
        if (bg == InkBackground.NONE) return null
        if (cachedRulingShader != null && cachedRulingBg == bg && cachedRulingDark == isDark) {
            return cachedRulingShader
        }
        val step = 32
        val bmp = Bitmap.createBitmap(step, step, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        when (bg) {
            InkBackground.RULED -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (isDark) Color.argb(46, 148, 163, 184) else Color.argb(56, 100, 116, 139)
                    strokeWidth = 1f
                }
                c.drawLine(0f, step - 0.5f, step.toFloat(), step - 0.5f, p)
            }
            InkBackground.GRID -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (isDark) Color.argb(44, 148, 163, 184) else Color.argb(56, 100, 116, 139)
                    strokeWidth = 1f
                }
                c.drawLine(0f, step - 0.5f, step.toFloat(), step - 0.5f, p)
                c.drawLine(step - 0.5f, 0f, step - 0.5f, step.toFloat(), p)
            }
            InkBackground.DOTTED -> {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (isDark) Color.argb(72, 148, 163, 184) else Color.argb(96, 100, 116, 139)
                    style = Paint.Style.FILL
                }
                c.drawCircle(step * 0.5f, step * 0.5f, 1.3f, p)
            }
            InkBackground.NONE -> return null
        }
        return BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).also {
            cachedRulingBg = bg
            cachedRulingDark = isDark
            cachedRulingShader = it
            rulingTilePaint.shader = it
        }
    }

    fun drawScene(canvas: Canvas, width: Int, height: Int, scene: RenderScene) {
        deskPaint.color = if (scene.isDark) 0xFF141319.toInt() else 0xFFEFEEE9.toInt()
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), deskPaint)

        val dotSpacing = 18f * (if (scene.pageLayout == PageLayout.CANVAS) scene.camera.zoom else 1.5f).coerceIn(12f, 48f)
        val deskShader = getDeskShader(dotSpacing, scene.isDark)
        if (scene.pageLayout == PageLayout.CANVAS) {
            shaderMatrix.setTranslate(scene.camera.panX % dotSpacing, scene.camera.panY % dotSpacing)
        } else {
            shaderMatrix.reset()
        }
        deskShader.setLocalMatrix(shaderMatrix)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), deskTilePaint)

        val cam = scene.camera
        canvas.save()
        canvas.translate(cam.panX, cam.panY)
        canvas.scale(cam.zoom, cam.zoom)

        val isCanvas = scene.pageLayout == PageLayout.CANVAS
        val hasCustomColor = !scene.pageColor.isNullOrBlank()
        val sheetCorner = if (scene.isTablet) 10f else 2f

        if (!isCanvas || hasCustomColor) {
            reusableRect.set(0f, 0f, scene.pageWidth, scene.pageHeight)

            if (!isCanvas) {
                val shadowAlpha1 = if (scene.isDark) 90 else 18
                val shadowAlpha2 = if (scene.isDark) 60 else 12
                shadowPaint.color = Color.argb(shadowAlpha1, 31, 21, 48)
                val s1 = RectF(reusableRect)
                s1.offset(0f, 6f / cam.zoom)
                s1.inset(-2f / cam.zoom, -2f / cam.zoom)
                canvas.drawRoundRect(s1, sheetCorner, sheetCorner, shadowPaint)

                shadowPaint.color = Color.argb(shadowAlpha2, 31, 21, 48)
                val s2 = RectF(reusableRect)
                s2.offset(0f, 14f / cam.zoom)
                s2.inset(-6f / cam.zoom, -6f / cam.zoom)
                canvas.drawRoundRect(s2, sheetCorner, sheetCorner, shadowPaint)
            }

            paperPaint.color = resolvePaperColorInt(scene.pageColor, scene.isDark, scene.isTablet)
            canvas.drawRoundRect(reusableRect, sheetCorner, sheetCorner, paperPaint)

            if (!isCanvas) {
                canvas.save()
                paperClipPath.reset()
                paperClipPath.addRoundRect(reusableRect, sheetCorner, sheetCorner, Path.Direction.CW)
                canvas.clipPath(paperClipPath)
            }
        }

        getPdfBackgroundBitmap(scene.pdfImageDataUri)?.let { pdfBmp ->
            reusableRect.set(0f, 0f, scene.pageWidth, scene.pageHeight)
            canvas.drawBitmap(pdfBmp, null, reusableRect, null)
        }

        getRulingShader(scene.inkBackground, scene.isDark)?.let {
            canvas.drawRect(0f, 0f, scene.pageWidth, scene.pageHeight, rulingTilePaint)
        }

        val liftDarkInk = scene.isDark && scene.isTablet && scene.pageColor.isNullOrBlank()
        val ranks = SelectionAndArrowsMath.layerRanks(scene.layerOrder)
        val xform = scene.selectionTransform?.takeIf { !it.isIdentity }
        val maxRank = scene.maxRankExclusive

        val filteredStrokes = if (maxRank == null) {
            scene.strokes
        } else {
            scene.strokes.filter { SelectionAndArrowsMath.inkRank(it, ranks) < maxRank }
        }
        val sortedStrokes = if (ranks.isEmpty()) {
            filteredStrokes.sortedBy { if (it.layer == StrokeLayer.BACK) -10 else 30 }
        } else {
            filteredStrokes.sortedBy { SelectionAndArrowsMath.inkRank(it, ranks) }
        }

        for (i in sortedStrokes.indices) {
            val raw = sortedStrokes[i]
            val s = if (xform != null && raw.id in scene.selectedStrokeIds) {
                SelectionAndArrowsMath.transformStroke(raw, xform)
            } else {
                raw
            }
            drawFullStroke(canvas, s, liftDarkInk)
        }

        val filteredArrows = if (maxRank == null) {
            scene.arrows
        } else {
            scene.arrows.filter { SelectionAndArrowsMath.arrowRank(it.id, ranks) < maxRank }
        }
        if (filteredArrows.isNotEmpty()) {
            val sortedArrows = if (ranks.isEmpty()) {
                filteredArrows
            } else {
                filteredArrows.sortedBy { SelectionAndArrowsMath.arrowRank(it.id, ranks) }
            }
            for (arrow in sortedArrows) {
                drawArrow(
                    canvas = canvas,
                    arrow = arrow,
                    targets = scene.arrowTargets,
                    liftDarkInk = liftDarkInk,
                    isSelected = arrow.id == scene.selectedArrowId
                )
            }
        }

        if (!isCanvas) {
            canvas.restore()
            outlinePaint.color = if (scene.isDark) Color.argb(22, 255, 255, 255) else Color.argb(24, 15, 23, 42)
            outlinePaint.strokeWidth = 1f / cam.zoom
            reusableRect.set(0f, 0f, scene.pageWidth, scene.pageHeight)
            canvas.drawRoundRect(reusableRect, sheetCorner, sheetCorner, outlinePaint)
        }

        canvas.restore()
    }

    /**
     * Draws a single stroke with the exact same camera transform and A4 rounded-rect
     * paper clip used by [drawScene], guaranteeing pixel-identical live vs baked ink.
     */
    fun drawSingleStrokeInScene(canvas: Canvas, scene: RenderScene, stroke: Stroke) {
        val cam = scene.camera
        val isCanvas = scene.pageLayout == PageLayout.CANVAS
        val sheetCorner = if (scene.isTablet) 10f else 2f
        val liftDarkInk = scene.isDark && scene.isTablet && scene.pageColor.isNullOrBlank()

        canvas.save()
        canvas.translate(cam.panX, cam.panY)
        canvas.scale(cam.zoom, cam.zoom)

        if (!isCanvas) {
            reusableRect.set(0f, 0f, scene.pageWidth, scene.pageHeight)
            paperClipPath.reset()
            paperClipPath.addRoundRect(reusableRect, sheetCorner, sheetCorner, Path.Direction.CW)
            canvas.clipPath(paperClipPath)
        }

        drawFullStroke(canvas, stroke, liftDarkInk)
        canvas.restore()
    }

    /**
     * Draws a contiguous z-ordered batch of ink strokes and arrows interleaved between or above
     * positioned [PageObject]s, using the exact same camera transform and paper clip as [drawScene].
     */
    fun drawInterleavedInkAndArrows(
        canvas: Canvas,
        camera: PageCamera,
        pageLayout: PageLayout,
        pageWidth: Float,
        pageHeight: Float,
        isDark: Boolean,
        isTablet: Boolean,
        pageColor: String?,
        strokes: List<Stroke>,
        arrows: List<NoteArrow>,
        arrowTargets: List<ArrowTarget>,
        selectedStrokeIds: Set<String>,
        selectedArrowId: String?,
        selectionTransform: InkTransform?
    ) {
        if (strokes.isEmpty() && arrows.isEmpty()) return
        val isCanvas = pageLayout == PageLayout.CANVAS
        val sheetCorner = if (isTablet) 10f else 2f
        val liftDarkInk = isDark && isTablet && pageColor.isNullOrBlank()
        val xform = selectionTransform?.takeIf { !it.isIdentity }

        canvas.save()
        canvas.translate(camera.panX, camera.panY)
        canvas.scale(camera.zoom, camera.zoom)

        if (!isCanvas) {
            reusableRect.set(0f, 0f, pageWidth, pageHeight)
            paperClipPath.reset()
            paperClipPath.addRoundRect(reusableRect, sheetCorner, sheetCorner, Path.Direction.CW)
            canvas.clipPath(paperClipPath)
        }

        for (i in strokes.indices) {
            val raw = strokes[i]
            val s = if (xform != null && raw.id in selectedStrokeIds) {
                SelectionAndArrowsMath.transformStroke(raw, xform)
            } else {
                raw
            }
            drawFullStroke(canvas, s, liftDarkInk)
        }

        for (i in arrows.indices) {
            val arrow = arrows[i]
            drawArrow(
                canvas = canvas,
                arrow = arrow,
                targets = arrowTargets,
                liftDarkInk = liftDarkInk,
                isSelected = arrow.id == selectedArrowId
            )
        }

        canvas.restore()
    }

    /**
     * Renders transient marquee outlines, live draft arrows, and 16px edge-snap cues
     * directly over `dryBitmap` so interactive drags never rebuild the dry cache.
     */
    fun drawLiveOverlay(
        canvas: Canvas,
        scene: RenderScene,
        liveMarquee: MarqueeGeometry?,
        liveArrowDraft: NoteArrow?,
        snapHighlightTarget: ArrowTarget?,
        snapHighlightPoint: PagePoint?
    ) {
        if (liveMarquee == null && liveArrowDraft == null && snapHighlightTarget == null) return
        val cam = scene.camera
        val liftDarkInk = scene.isDark && scene.isTablet && scene.pageColor.isNullOrBlank()
        canvas.save()
        canvas.translate(cam.panX, cam.panY)
        canvas.scale(cam.zoom, cam.zoom)

        if (snapHighlightTarget != null) {
            snapHighlightPaint.strokeWidth = (2.5f / cam.zoom).coerceAtLeast(1f)
            val b = snapHighlightTarget.bounds
            reusableRect.set(b.x.toFloat(), b.y.toFloat(), b.right.toFloat(), b.bottom.toFloat())
            canvas.drawRoundRect(reusableRect, 6f / cam.zoom, 6f / cam.zoom, snapHighlightPaint)
        }
        if (snapHighlightPoint != null) {
            fillPaint.xfermode = null
            fillPaint.color = 0xFF7C3AED.toInt()
            fillPaint.alpha = 255
            canvas.drawCircle(
                snapHighlightPoint.x.toFloat(),
                snapHighlightPoint.y.toFloat(),
                (6f / cam.zoom).coerceAtLeast(3f),
                fillPaint
            )
        }

        if (liveArrowDraft != null) {
            drawArrow(canvas, liveArrowDraft, scene.arrowTargets, liftDarkInk, isSelected = true)
        }

        if (liveMarquee != null) {
            val invZoom = 1f / cam.zoom
            marqueeStrokePaint.strokeWidth = (1.8f * invZoom).coerceAtLeast(0.8f)
            marqueeStrokePaint.pathEffect = DashPathEffect(floatArrayOf(8f * invZoom, 6f * invZoom), 0f)
            val minX = minOf(liveMarquee.start.x, liveMarquee.end.x).toFloat()
            val minY = minOf(liveMarquee.start.y, liveMarquee.end.y).toFloat()
            val maxX = maxOf(liveMarquee.start.x, liveMarquee.end.x).toFloat()
            val maxY = maxOf(liveMarquee.start.y, liveMarquee.end.y).toFloat()
            when (liveMarquee.mode) {
                SelectMode.RECT -> {
                    reusableRect.set(minX, minY, maxX, maxY)
                    canvas.drawRect(reusableRect, marqueeFillPaint)
                    canvas.drawRect(reusableRect, marqueeStrokePaint)
                }
                SelectMode.ELLIPSE -> {
                    reusableRect.set(minX, minY, maxX, maxY)
                    canvas.drawOval(reusableRect, marqueeFillPaint)
                    canvas.drawOval(reusableRect, marqueeStrokePaint)
                }
                SelectMode.LASSO -> {
                    val pts = liveMarquee.points
                    if (pts.size >= 2) {
                        overlayPath.reset()
                        overlayPath.moveTo(pts[0].x.toFloat(), pts[0].y.toFloat())
                        for (i in 1 until pts.size) {
                            overlayPath.lineTo(pts[i].x.toFloat(), pts[i].y.toFloat())
                        }
                        if (pts.size >= 3) overlayPath.close()
                        canvas.drawPath(overlayPath, marqueeFillPaint)
                        canvas.drawPath(overlayPath, marqueeStrokePaint)
                    }
                }
            }
        }

        canvas.restore()
    }

    private fun drawArrow(
        canvas: Canvas,
        arrow: NoteArrow,
        targets: List<ArrowTarget>,
        liftDarkInk: Boolean,
        isSelected: Boolean
    ) {
        val geom = SelectionAndArrowsMath.arrowGeometry(arrow, targets)
        val rawColor = parseHexColor(arrow.color)
        val displayColor = if (liftDarkInk) liftDarkSheetInkColor(rawColor) else rawColor

        if (isSelected) {
            strokePaint.reset()
            strokePaint.isAntiAlias = true
            strokePaint.style = Paint.Style.STROKE
            strokePaint.strokeCap = Paint.Cap.ROUND
            strokePaint.strokeJoin = Paint.Join.ROUND
            strokePaint.strokeWidth = (arrow.width + 6.0).toFloat()
            strokePaint.color = 0x447C3AED
            drawArrowShaft(canvas, arrow.kind, geom, strokePaint)
        }

        strokePaint.reset()
        strokePaint.isAntiAlias = true
        strokePaint.style = Paint.Style.STROKE
        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.strokeJoin = Paint.Join.ROUND
        strokePaint.strokeWidth = arrow.width.toFloat().coerceAtLeast(1.5f)
        strokePaint.color = displayColor
        drawArrowShaft(canvas, arrow.kind, geom, strokePaint)

        // Filled triangular arrowhead
        arrowPath.reset()
        arrowPath.moveTo(geom.headTip.x.toFloat(), geom.headTip.y.toFloat())
        arrowPath.lineTo(geom.headLeft.x.toFloat(), geom.headLeft.y.toFloat())
        arrowPath.lineTo(geom.headRight.x.toFloat(), geom.headRight.y.toFloat())
        arrowPath.close()
        fillPaint.xfermode = null
        fillPaint.color = displayColor
        fillPaint.alpha = 255
        canvas.drawPath(arrowPath, fillPaint)
    }

    private fun drawArrowShaft(canvas: Canvas, kind: ArrowKind, geom: ArrowGeometry, paint: Paint) {
        if (kind == ArrowKind.CURVED) {
            // Subdivide analytically so HWUI never tessellates a huge quadratic spike
            val steps = 20
            var prevX = geom.start.x.toFloat()
            var prevY = geom.start.y.toFloat()
            for (k in 1..steps) {
                val t = k.toFloat() / steps.toFloat()
                val inv = 1f - t
                val x = inv * inv * geom.start.x.toFloat() + 2f * inv * t * geom.control.x.toFloat() + t * t * geom.lineEnd.x.toFloat()
                val y = inv * inv * geom.start.y.toFloat() + 2f * inv * t * geom.control.y.toFloat() + t * t * geom.lineEnd.y.toFloat()
                canvas.drawLine(prevX, prevY, x, y, paint)
                prevX = x
                prevY = y
            }
        } else {
            canvas.drawLine(
                geom.start.x.toFloat(),
                geom.start.y.toFloat(),
                geom.lineEnd.x.toFloat(),
                geom.lineEnd.y.toFloat(),
                paint
            )
        }
    }

    /**
     * Subdivides a quadratic Bézier curve `(m1 -> p1 -> m2)` analytically into straight
     * line segments so Skia never invokes GPU quadratic path tessellation spikes.
     */
    private fun drawQuadSubdivided(
        canvas: Canvas,
        m1x: Float,
        m1y: Float,
        cx: Float,
        cy: Float,
        m2x: Float,
        m2y: Float,
        paint: Paint
    ) {
        val span = hypot((m2x - m1x).toDouble(), (m2y - m1y).toDouble())
        val steps = if (span > 10.0) 4 else 2
        var prevX = m1x
        var prevY = m1y
        for (k in 1..steps) {
            val t = k.toFloat() / steps.toFloat()
            val inv = 1f - t
            val x = inv * inv * m1x + 2f * inv * t * cx + t * t * m2x
            val y = inv * inv * m1y + 2f * inv * t * cy + t * t * m2y
            canvas.drawLine(prevX, prevY, x, y, paint)
            prevX = x
            prevY = y
        }
    }

    fun drawFullStroke(canvas: Canvas, stroke: Stroke, liftDarkInk: Boolean) {
        val points = stroke.points
        if (points.isEmpty()) return

        val rawColor = parseHexColor(stroke.color)
        val displayColor = if (liftDarkInk && stroke.tool != PenTool.HIGHLIGHTER && stroke.tool != PenTool.ERASER) {
            liftDarkSheetInkColor(rawColor)
        } else {
            rawColor
        }

        if (stroke.tool == PenTool.HIGHLIGHTER) {
            strokePaint.reset()
            strokePaint.isAntiAlias = true
            strokePaint.style = Paint.Style.STROKE
            strokePaint.strokeCap = Paint.Cap.SQUARE
            strokePaint.strokeJoin = Paint.Join.MITER
            strokePaint.strokeWidth = (stroke.width * 2.8).toFloat()
            strokePaint.color = displayColor
            strokePaint.alpha = (0.35f * 255).toInt()
            strokePaint.xfermode = if (liftDarkInk) null else multiplyXfer

            if (points.size == 1) {
                val p = points[0]
                fillPaint.color = displayColor
                fillPaint.alpha = (0.35f * 255).toInt()
                fillPaint.xfermode = strokePaint.xfermode
                val r = (stroke.width * 1.4).toFloat()
                canvas.drawRect(p.x.toFloat() - r, p.y.toFloat() - r, p.x.toFloat() + r, p.y.toFloat() + r, fillPaint)
                fillPaint.xfermode = null
                fillPaint.alpha = 255
                return
            }

            highlighterPath.reset()
            highlighterPath.moveTo(points[0].x.toFloat(), points[0].y.toFloat())
            if (points.size == 2) {
                highlighterPath.lineTo(points[1].x.toFloat(), points[1].y.toFloat())
            } else {
                highlighterPath.lineTo(
                    ((points[0].x + points[1].x) * 0.5).toFloat(),
                    ((points[0].y + points[1].y) * 0.5).toFloat()
                )
                for (i in 1 until points.size - 1) {
                    val p1 = points[i]
                    val p2 = points[i + 1]
                    highlighterPath.quadTo(
                        p1.x.toFloat(),
                        p1.y.toFloat(),
                        ((p1.x + p2.x) * 0.5).toFloat(),
                        ((p1.y + p2.y) * 0.5).toFloat()
                    )
                }
                val last = points.last()
                highlighterPath.lineTo(last.x.toFloat(), last.y.toFloat())
            }
            canvas.drawPath(highlighterPath, strokePaint)
            strokePaint.xfermode = null
            strokePaint.alpha = 255
            return
        }

        val isEraser = stroke.tool == PenTool.ERASER
        val alphaInt = ((stroke.opacity ?: 1.0) * 255.0).toInt().coerceIn(0, 255)

        if (points.size == 1) {
            val p = points[0]
            val r = (AuraStrokeMath.getPressureWidth(stroke.width, p.pressure, stroke.tool) / 2.0).toFloat()
            fillPaint.xfermode = if (isEraser) eraserXfer else null
            fillPaint.color = if (isEraser) Color.BLACK else displayColor
            fillPaint.alpha = if (isEraser) 255 else alphaInt
            canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), max(1f, r), fillPaint)
            fillPaint.xfermode = null
            fillPaint.alpha = 255
            return
        }

        strokePaint.reset()
        strokePaint.isAntiAlias = true
        strokePaint.style = Paint.Style.STROKE
        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.strokeJoin = Paint.Join.ROUND
        strokePaint.xfermode = if (isEraser) eraserXfer else null
        strokePaint.color = if (isEraser) Color.BLACK else displayColor
        strokePaint.alpha = if (isEraser) 255 else alphaInt

        if (points.size == 2) {
            val p0 = points[0]
            val p1 = points[1]
            strokePaint.strokeWidth = AuraStrokeMath.getPressureWidth(
                stroke.width,
                (p0.pressure + p1.pressure) * 0.5,
                stroke.tool
            ).toFloat().coerceAtLeast(1f)
            canvas.drawLine(p0.x.toFloat(), p0.y.toFloat(), p1.x.toFloat(), p1.y.toFloat(), strokePaint)
            strokePaint.xfermode = null
            return
        }

        val pFirst = points[0]
        val pSecond = points[1]
        strokePaint.strokeWidth = AuraStrokeMath.getPressureWidth(stroke.width, pFirst.pressure, stroke.tool).toFloat().coerceAtLeast(1f)
        canvas.drawLine(
            pFirst.x.toFloat(),
            pFirst.y.toFloat(),
            ((pFirst.x + pSecond.x) * 0.5).toFloat(),
            ((pFirst.y + pSecond.y) * 0.5).toFloat(),
            strokePaint
        )

        for (i in 1 until points.size - 1) {
            val p0 = points[i - 1]
            val p1 = points[i]
            val p2 = points[i + 1]
            strokePaint.strokeWidth = AuraStrokeMath.getPressureWidth(stroke.width, p1.pressure, stroke.tool).toFloat().coerceAtLeast(1f)
            val m1x = ((p0.x + p1.x) * 0.5).toFloat()
            val m1y = ((p0.y + p1.y) * 0.5).toFloat()
            val m2x = ((p1.x + p2.x) * 0.5).toFloat()
            val m2y = ((p1.y + p2.y) * 0.5).toFloat()
            drawQuadSubdivided(canvas, m1x, m1y, p1.x.toFloat(), p1.y.toFloat(), m2x, m2y, strokePaint)
        }

        val prev = points[points.size - 2]
        val last = points.last()
        strokePaint.strokeWidth = AuraStrokeMath.getPressureWidth(stroke.width, last.pressure, stroke.tool).toFloat().coerceAtLeast(1f)
        canvas.drawLine(
            ((prev.x + last.x) * 0.5).toFloat(),
            ((prev.y + last.y) * 0.5).toFloat(),
            last.x.toFloat(),
            last.y.toFloat(),
            strokePaint
        )
        strokePaint.xfermode = null
    }
}
