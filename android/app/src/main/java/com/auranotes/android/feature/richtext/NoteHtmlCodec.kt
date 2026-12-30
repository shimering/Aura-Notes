package com.auranotes.android.feature.richtext

import com.auranotes.android.feature.table.NoteTableEngine
import com.auranotes.android.feature.table.NoteTableObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Lossless bidirectional codec between Aura Notes `NotePage.content` HTML
 * (matching `src/utils/noteHtml.ts` & `src/utils/pageObjects.ts`) and typed [PageObject]s.
 */
object NoteHtmlCodec {

    private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9_-]{6,64}$")
    private val PX_REGEX = Regex("^(-?\\d+(?:\\.\\d+)?)px$", RegexOption.IGNORE_CASE)
    private val DEG_REGEX = Regex("^(-?\\d+(?:\\.\\d+)?)deg$", RegexOption.IGNORE_CASE)
    private val SAFE_IMAGE_SRC = Regex(
        "^(?:data:image/(?:png|jpeg|gif|webp|avif|bmp);base64,[A-Za-z0-9+/=]+|/api/media/[A-Za-z0-9_-]{16,64})$",
        RegexOption.IGNORE_CASE
    )

    fun parse(html: String): List<PageObject> {
        if (html.isBlank()) return emptyList()
        val doc = Jsoup.parseBodyFragment(html)
        doc.outputSettings().prettyPrint(false)

        val result = mutableListOf<PageObject>()
        val flowNodes = mutableListOf<Node>()
        var autoIdx = 0

        fun flushFlow() {
            if (flowNodes.isEmpty()) return
            val combined = flowNodes.joinToString("") { it.outerHtml() }.trim()
            flowNodes.clear()
            val plainText = Jsoup.parseBodyFragment(combined).text().trim()
            if (plainText.isNotEmpty() || combined.contains("<hr", ignoreCase = true)) {
                result += TextBoxObject(
                    id = "obj-flow-${autoIdx++}",
                    x = 0.0,
                    y = 0.0,
                    width = 714.0,
                    height = estimateTextHeight(plainText, 714.0),
                    innerHtml = combined,
                    isFlowBox = true
                )
            }
        }

        for (node in doc.body().childNodes()) {
            if (node is Element) {
                when {
                    node.attr("data-note-positioned") == "true" && (node.tagName() == "div" || node.tagName() == "p") -> {
                        flushFlow()
                        result += parsePositionedBox(node, autoIdx++)
                    }
                    node.tagName() == "img" -> {
                        flushFlow()
                        parsePictureElement(node, autoIdx++)?.let { result += it }
                    }
                    else -> {
                        // Check if this non-positioned wrapper contains a free-positioned img inside
                        val freeImgs = node.select("img[data-picture-wrap=free]")
                        if (freeImgs.isNotEmpty() && node.text().isBlank() && node.childrenSize() == freeImgs.size) {
                            flushFlow()
                            for (img in freeImgs) {
                                parsePictureElement(img, autoIdx++)?.let { result += it }
                            }
                        } else {
                            flowNodes.add(node)
                        }
                    }
                }
            } else if (node is TextNode && !node.isBlank) {
                flowNodes.add(node)
            }
        }
        flushFlow()
        return result
    }

    fun serialize(objects: List<PageObject>): String {
        if (objects.isEmpty()) return ""
        val sb = StringBuilder()
        for (obj in objects) {
            when (obj) {
                is TextBoxObject -> {
                    if (obj.isFlowBox) {
                        sb.append(obj.innerHtml)
                    } else {
                        val styles = buildList {
                            add("left: ${obj.x.roundToInt()}px;")
                            add("top: ${obj.y.roundToInt()}px;")
                            add("width: ${obj.width.roundToInt().coerceIn(72, 4096)}px;")
                            obj.minHeight?.let { mh ->
                                add("min-height: ${mh.roundToInt().coerceIn(24, 4096)}px;")
                            }
                            if (kotlin.math.abs(obj.scale - 1.0) > 0.0005) {
                                add("scale: ${formatDecimal(obj.scale)};")
                            }
                            if (kotlin.math.abs(obj.rotationDeg) > 0.005) {
                                add("rotate: ${formatDecimal(obj.rotationDeg)}deg;")
                            }
                            obj.textAlign?.takeIf { it in setOf("left", "right", "center", "justify") }?.let {
                                add("text-align: $it;")
                            }
                        }.joinToString(" ")
                        val safeId = ensureSafeId(obj.id)
                        sb.append("<div data-note-positioned=\"true\" data-note-id=\"")
                            .append(escapeAttr(safeId))
                            .append("\" style=\"")
                            .append(styles)
                            .append("\">")
                            .append(obj.innerHtml)
                            .append("</div>")
                    }
                }
                is PictureObject -> {
                    val safeSrc = obj.src.trim()
                    if (!SAFE_IMAGE_SRC.matches(safeSrc)) continue
                    val styles = buildList {
                        add("left: ${obj.x.roundToInt()}px;")
                        add("top: ${obj.y.roundToInt()}px;")
                        add("width: ${obj.width.roundToInt().coerceIn(1, 8192)}px;")
                        if (kotlin.math.abs(obj.rotationDeg) > 0.005) {
                            add("rotate: ${formatDecimal(obj.rotationDeg)}deg;")
                        }
                    }.joinToString(" ")
                    val safeId = ensureSafeId(obj.id)
                    sb.append("<img data-note-id=\"").append(escapeAttr(safeId)).append("\"")
                    sb.append(" data-picture-wrap=\"").append(obj.wrap.wireValue).append("\"")
                    obj.layer?.let { layer ->
                        sb.append(" data-picture-layer=\"").append(layer.wireValue).append("\"")
                    }
                    obj.mediaId?.takeIf { it.isNotBlank() }?.let { mid ->
                        sb.append(" data-media-id=\"").append(escapeAttr(mid)).append("\"")
                    }
                    if (obj.alt.isNotBlank()) {
                        sb.append(" alt=\"").append(escapeAttr(obj.alt)).append("\"")
                    }
                    sb.append(" src=\"").append(escapeAttr(safeSrc)).append("\"")
                    sb.append(" style=\"").append(styles).append("\">")
                }
                is NoteTableObject -> {
                    sb.append(NoteTableEngine.serializeTable(obj))
                }
                is RawPositionedHtmlObject -> {
                    val frag = Jsoup.parseBodyFragment(obj.rawOuterHtml)
                    frag.outputSettings().prettyPrint(false)
                    val el = frag.body().children().firstOrNull()
                    if (el != null) {
                        val existingStyles = parseInlineStyles(el.attr("style")).toMutableMap()
                        existingStyles["left"] = "${obj.x.roundToInt()}px"
                        existingStyles["top"] = "${obj.y.roundToInt()}px"
                        if (!obj.isTable) {
                            existingStyles["width"] = "${obj.width.roundToInt().coerceIn(72, 4096)}px"
                        }
                        if (kotlin.math.abs(obj.scale - 1.0) > 0.0005) {
                            existingStyles["scale"] = formatDecimal(obj.scale)
                        } else {
                            existingStyles.remove("scale")
                        }
                        if (kotlin.math.abs(obj.rotationDeg) > 0.005) {
                            existingStyles["rotate"] = "${formatDecimal(obj.rotationDeg)}deg"
                        } else {
                            existingStyles.remove("rotate")
                        }
                        el.attr("data-note-positioned", "true")
                        el.attr("data-note-id", ensureSafeId(obj.id))
                        el.attr("style", existingStyles.entries.joinToString(" ") { "${it.key}: ${it.value};" })
                        sb.append(el.outerHtml())
                    } else {
                        sb.append(obj.rawOuterHtml)
                    }
                }
                else -> Unit
            }
        }
        return sb.toString()
    }

    /** Extracts clean plain text for search/preview/summary without HTML tags. */
    fun extractPlainText(html: String): String {
        if (html.isBlank()) return ""
        val doc = Jsoup.parseBodyFragment(html)
        doc.outputSettings(Document.OutputSettings().prettyPrint(false))
        doc.select("br").append("\n")
        doc.select("p, div, li, h1, h2, h3, blockquote, tr").prepend("\n")
        return doc.text().replace(Regex("\\s+"), " ").trim()
    }

    private fun parsePositionedBox(el: Element, idx: Int): PageObject {
        val styles = parseInlineStyles(el.attr("style"))
        val id = el.attr("data-note-id").takeIf { SAFE_ID_REGEX.matches(it) } ?: "obj-box-$idx-${el.hashCode().ushr(16)}"
        val x = parsePx(styles["left"]) ?: 64.0
        val y = parsePx(styles["top"]) ?: 64.0
        val width = parsePx(styles["width"]) ?: 280.0
        val minH = parsePx(styles["min-height"])
        val scale = styles["scale"]?.toDoubleOrNull()?.coerceIn(0.2, 8.0) ?: 1.0
        val rotDeg = parseDeg(styles["rotate"]) ?: 0.0
        val textAlign = styles["text-align"]?.lowercase(Locale.US)

        val isTable = el.attr("data-note-table") == "true" || el.selectFirst("table") != null
        if (isTable) {
            NoteTableEngine.parseTableElement(el, id, x, y, scale, rotDeg)?.let { return it }
            val rows = el.select("tr").size.coerceAtLeast(1)
            val cols = el.selectFirst("tr")?.select("td,th")?.size?.coerceAtLeast(1) ?: 1
            val tableW = parsePx(parseInlineStyles(el.selectFirst("table")?.attr("style").orEmpty())["width"])
                ?: parsePx(styles["width"])
                ?: (cols * 110.0).coerceIn(220.0, 680.0)
            val tableH = max(72.0, rows * 38.0 + 18.0)
            val summary = "Table ($rows × $cols)"
            return RawPositionedHtmlObject(
                id = id,
                x = x,
                y = y,
                width = tableW,
                height = tableH,
                scale = scale,
                rotationDeg = rotDeg,
                rawOuterHtml = el.outerHtml(),
                isTable = true,
                previewSummary = summary
            )
        }

        val innerHtml = el.html()
        val estHeight = max(minH ?: 44.0, estimateTextHeight(el.text(), width))
        return TextBoxObject(
            id = id,
            x = x,
            y = y,
            width = width.coerceIn(72.0, 4096.0),
            height = estHeight,
            scale = scale,
            rotationDeg = rotDeg,
            innerHtml = innerHtml,
            minHeight = minH,
            textAlign = textAlign,
            isFlowBox = false
        )
    }

    private fun parsePictureElement(img: Element, idx: Int): PictureObject? {
        val src = img.attr("src").trim()
        if (src.isEmpty() || !SAFE_IMAGE_SRC.matches(src)) return null
        val styles = parseInlineStyles(img.attr("style"))
        val id = img.attr("data-note-id").takeIf { SAFE_ID_REGEX.matches(it) } ?: "obj-img-$idx-${src.hashCode().ushr(16)}"
        val x = parsePx(styles["left"]) ?: 96.0
        val y = parsePx(styles["top"]) ?: 96.0
        val width = (parsePx(styles["width"]) ?: 280.0).coerceIn(40.0, 8192.0)
        val rotDeg = parseDeg(styles["rotate"]) ?: 0.0
        val wrap = PictureWrap.fromWire(img.attr("data-picture-wrap"))
        val layer = PictureLayer.fromWire(img.attr("data-picture-layer"))
        val mediaId = img.attr("data-media-id").takeIf { it.isNotBlank() }
        val alt = img.attr("alt")

        return PictureObject(
            id = id,
            x = x,
            y = y,
            width = width,
            height = width * 0.75, // Updated dynamically once bitmap dimensions load
            rotationDeg = rotDeg,
            src = src,
            mediaId = mediaId,
            alt = alt,
            wrap = wrap,
            layer = layer
        )
    }

    internal fun parseInlineStyles(styleAttr: String): Map<String, String> {
        if (styleAttr.isBlank()) return emptyMap()
        val map = linkedMapOf<String, String>()
        for (decl in styleAttr.split(';')) {
            val idx = decl.indexOf(':')
            if (idx <= 0) continue
            val prop = decl.substring(0, idx).trim().lowercase(Locale.US)
            val value = decl.substring(idx + 1).trim()
            if (prop.isNotEmpty() && value.isNotEmpty()) {
                map[prop] = value
            }
        }
        return map
    }

    private fun parsePx(raw: String?): Double? {
        if (raw.isNullOrBlank()) return null
        return PX_REGEX.matchEntire(raw.trim())?.groupValues?.getOrNull(1)?.toDoubleOrNull()
    }

    private fun parseDeg(raw: String?): Double? {
        if (raw.isNullOrBlank()) return null
        return DEG_REGEX.matchEntire(raw.trim())?.groupValues?.getOrNull(1)?.toDoubleOrNull()
    }

    private fun estimateTextHeight(plainText: String, widthPx: Double): Double {
        if (plainText.isBlank()) return 48.0
        val charsPerLine = max(8.0, (widthPx - 20.0) / 8.5)
        val lines = plainText.split('\n').sumOf { line ->
            max(1, kotlin.math.ceil(line.length / charsPerLine).toInt())
        }
        return (lines * 24.0 + 20.0).coerceAtLeast(48.0)
    }

    private fun ensureSafeId(id: String): String =
        if (SAFE_ID_REGEX.matches(id)) id else newObjectId()

    private fun formatDecimal(value: Double): String {
        val rounded = kotlin.math.round(value * 1000.0) / 1000.0
        return if (rounded == rounded.toLong().toDouble()) {
            rounded.toLong().toString()
        } else {
            String.format(Locale.US, "%.3f", rounded).trimEnd('0').trimEnd('.')
        }
    }

    private fun escapeAttr(value: String): String = value
        .replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
}
