package com.auranotes.android.feature.tools

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Base64
import com.auranotes.android.core.model.InkBackground
import com.auranotes.android.core.model.Note
import com.auranotes.android.core.model.NotePage
import com.auranotes.android.core.model.PageLayout
import com.auranotes.android.feature.ink.ArrowTarget
import com.auranotes.android.feature.ink.AuraCanvasRenderer
import com.auranotes.android.feature.ink.AuraStrokeMath
import com.auranotes.android.feature.ink.PageBounds
import com.auranotes.android.feature.ink.PageCamera
import com.auranotes.android.feature.ink.RenderScene
import com.auranotes.android.feature.richtext.NoteHtmlCodec
import com.auranotes.android.feature.richtext.PictureObject
import com.auranotes.android.feature.richtext.TextBoxObject
import com.auranotes.android.feature.table.NoteTableObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Native Android PDF import (`PdfRenderer`) and multi-page PDF export (`PdfDocument`)
 * producing 100% web-compatible `NotePage.pdfImage` pages and crisp exported PDFs.
 */
object PdfEngine {

    private const val MAX_IMPORT_PAGES = 25
    private const val MAX_IMPORT_WIDTH = 1320

    suspend fun importPdfToPages(context: Context, uri: Uri): Result<List<NotePage>> = withContext(Dispatchers.IO) {
        runCatching {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                ?: error("Could not open PDF file")
            pfd.use { fd ->
                PdfRenderer(fd).use { renderer ->
                    val count = renderer.pageCount.coerceAtMost(MAX_IMPORT_PAGES)
                    if (count <= 0) error("PDF has no pages")
                    val pages = mutableListOf<NotePage>()
                    for (i in 0 until count) {
                        renderer.openPage(i).use { pdfPage ->
                            val isLandscape = pdfPage.width > pdfPage.height
                            val scale = (MAX_IMPORT_WIDTH.toFloat() / pdfPage.width.coerceAtLeast(1)).coerceAtMost(2.0f)
                            val bmpW = (pdfPage.width * scale).roundToInt().coerceAtLeast(100)
                            val bmpH = (pdfPage.height * scale).roundToInt().coerceAtLeast(100)
                            val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            pdfPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                            val out = ByteArrayOutputStream()
                            bmp.compress(Bitmap.CompressFormat.JPEG, 84, out)
                            bmp.recycle()
                            val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                            pages += NotePage(
                                id = "pdf-${UUID.randomUUID().toString().replace("-", "").take(10)}",
                                content = "",
                                inkStrokes = emptyList(),
                                pageLayout = if (isLandscape) PageLayout.LANDSCAPE else PageLayout.PORTRAIT,
                                pdfImage = "data:image/jpeg;base64,$b64"
                            )
                        }
                    }
                    pages
                }
            }
        }
    }

    suspend fun exportNoteToPdf(
        context: Context,
        note: Note,
        outputUri: Uri
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val doc = PdfDocument()
            val renderer = AuraCanvasRenderer()
            val pages = note.allPages()

            try {
                pages.forEachIndexed { index, page ->
                    val layout = page.pageLayout ?: PageLayout.PORTRAIT
                    val (pw, ph) = AuraStrokeMath.getPageDimensions(layout, page.inkStrokes)
                    val pageW = pw.roundToInt().coerceIn(400, 4096)
                    val pageH = ph.roundToInt().coerceIn(400, 4096)

                    val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, index + 1).create()
                    val pdfPage = doc.startPage(pageInfo)
                    val canvas = pdfPage.canvas

                    val objects = NoteHtmlCodec.parse(page.content)
                    val editorOrigin = com.auranotes.android.feature.ink.SelectionAndArrowsMath.editorOrigin(
                        layout,
                        pageW.toDouble(),
                        isTablet = true
                    )
                    val arrowTargets = objects.map { o ->
                        ArrowTarget(
                            o.id,
                            PageBounds(editorOrigin.x + o.x, editorOrigin.y + o.y, o.width * o.scale, o.height * o.scale)
                        )
                    }

                    // 1. Paper, PDF background, ruling, strokes & arrows
                    val scene = RenderScene(
                        strokes = page.inkStrokes,
                        inkBackground = page.inkBackground ?: InkBackground.NONE,
                        pageColor = page.pageColor,
                        pageLayout = layout,
                        isDark = false,
                        isTablet = true,
                        camera = PageCamera(zoom = 1f, panX = 0f, panY = 0f),
                        pageWidth = pageW.toFloat(),
                        pageHeight = pageH.toFloat(),
                        arrows = page.arrows.orEmpty(),
                        arrowTargets = arrowTargets,
                        layerOrder = page.layerOrder,
                        pdfImageDataUri = page.pdfImage
                    )
                    renderer.drawScene(canvas, pageW, pageH, scene)

                    // 2. Render text boxes, pictures & tables directly onto PDF canvas
                    drawPageObjectsToPdfCanvas(canvas, objects, editorOrigin)

                    doc.finishPage(pdfPage)
                }

                context.contentResolver.openOutputStream(outputUri)?.use { out ->
                    doc.writeTo(out)
                } ?: error("Could not open PDF destination")
                pages.size
            } finally {
                doc.close()
            }
        }
    }

    private fun drawPageObjectsToPdfCanvas(
        canvas: Canvas,
        objects: List<com.auranotes.android.feature.richtext.PageObject>,
        editorOrigin: com.auranotes.android.feature.ink.PagePoint
    ) {
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1E293B.toInt()
            textSize = 18f
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0xFFCBD5E1.toInt()
            strokeWidth = 1f
        }
        val cellBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        for (obj in objects) {
            canvas.save()
            canvas.translate((editorOrigin.x + obj.x).toFloat(), (editorOrigin.y + obj.y).toFloat())
            if (kotlin.math.abs(obj.rotationDeg) > 0.01) {
                canvas.rotate(obj.rotationDeg.toFloat())
            }
            if (kotlin.math.abs(obj.scale - 1.0) > 0.001) {
                canvas.scale(obj.scale.toFloat(), obj.scale.toFloat())
            }

            when (obj) {
                is TextBoxObject -> {
                    val plain = NoteHtmlCodec.extractPlainText(obj.innerHtml)
                    if (plain.isNotBlank()) {
                        val align = when (obj.textAlign) {
                            "center" -> Layout.Alignment.ALIGN_CENTER
                            "right" -> Layout.Alignment.ALIGN_OPPOSITE
                            else -> Layout.Alignment.ALIGN_NORMAL
                        }
                        val sl = StaticLayout.Builder.obtain(
                            plain,
                            0,
                            plain.length,
                            textPaint,
                            obj.width.roundToInt().coerceAtLeast(40)
                        ).setAlignment(align).build()
                        sl.draw(canvas)
                    }
                }
                is PictureObject -> {
                    decodeBase64Bitmap(obj.src)?.let { bmp ->
                        val h = (obj.width * (bmp.height.toDouble() / bmp.width.coerceAtLeast(1))).toFloat()
                        canvas.drawBitmap(bmp, null, RectF(0f, 0f, obj.width.toFloat(), h), null)
                        bmp.recycle()
                    }
                }
                is NoteTableObject -> {
                    var y = 0f
                    val seen = mutableSetOf<String>()
                    val colLefts = FloatArray(obj.colCount + 1)
                    for (c in obj.colWidths.indices) colLefts[c + 1] = colLefts[c] + obj.colWidths[c].toFloat()
                    val rowTops = FloatArray(obj.rowCount + 1)
                    for (r in obj.rowHeights.indices) rowTops[r + 1] = rowTops[r] + obj.rowHeights[r].toFloat()
                    for (r in 0 until obj.rowCount) {
                        for (c in 0 until obj.colCount) {
                            val cell = obj.grid[r][c]
                            if (!seen.add(cell.id)) continue
                            val cEnd = (c + cell.colSpan).coerceAtMost(obj.colCount)
                            val rEnd = (r + cell.rowSpan).coerceAtMost(obj.rowCount)
                            val rect = RectF(colLefts[c], rowTops[r], colLefts[cEnd], rowTops[rEnd])
                            cellBgPaint.color = cell.style.bgColor?.let {
                                runCatching { Color.parseColor(it) }.getOrNull()
                            } ?: Color.WHITE
                            canvas.drawRect(rect, cellBgPaint)
                            canvas.drawRect(rect, borderPaint)
                            if (cell.text.isNotBlank()) {
                                textPaint.textSize = 13f
                                canvas.drawText(cell.text, rect.left + 6f, rect.top + 20f, textPaint)
                            }
                        }
                        y += obj.rowHeights[r].toFloat()
                    }
                    textPaint.textSize = 16f
                }
            }
            canvas.restore()
        }
    }

    internal fun decodeBase64Bitmap(dataUri: String, maxEdgePx: Int = 2048): Bitmap? = runCatching {
        if (!dataUri.startsWith("data:image/", ignoreCase = true)) return null
        val comma = dataUri.indexOf(',')
        if (comma < 0) return null
        val bytes = Base64.decode(dataUri.substring(comma + 1), Base64.DEFAULT)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null
        var sample = 1
        while (w / sample > maxEdgePx || h / sample > maxEdgePx) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }.getOrNull()
}
