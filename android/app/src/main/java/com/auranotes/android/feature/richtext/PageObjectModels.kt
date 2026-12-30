package com.auranotes.android.feature.richtext

import java.util.UUID

enum class PictureLayer(val wireValue: String) {
    FRONT("front"),
    BACK("back");

    companion object {
        fun fromWire(raw: String?): PictureLayer? = when (raw?.lowercase()) {
            "front" -> FRONT
            "back" -> BACK
            else -> null
        }
    }
}

enum class PictureWrap(val wireValue: String) {
    INLINE("inline"),
    LEFT("left"),
    RIGHT("right"),
    FREE("free");

    companion object {
        fun fromWire(raw: String?): PictureWrap = when (raw?.lowercase()) {
            "inline" -> INLINE
            "left" -> LEFT
            "right" -> RIGHT
            else -> FREE
        }
    }
}

/**
 * Typed page-space object AST parsed losslessly from `NotePage.content` HTML.
 * Coordinates are in CSS/page pixels matching the web editor (`794x1123` A4 portrait).
 */
interface PageObject {
    val id: String
    val x: Double
    val y: Double
    val width: Double
    val height: Double
    val scale: Double
    val rotationDeg: Double

    fun withGeometry(
        x: Double = this.x,
        y: Double = this.y,
        width: Double = this.width,
        height: Double = this.height,
        scale: Double = this.scale,
        rotationDeg: Double = this.rotationDeg
    ): PageObject
}

data class TextBoxObject(
    override val id: String = newObjectId(),
    override val x: Double = 64.0,
    override val y: Double = 64.0,
    override val width: Double = 280.0,
    override val height: Double = 56.0,
    override val scale: Double = 1.0,
    override val rotationDeg: Double = 0.0,
    val innerHtml: String = "",
    val minHeight: Double? = null,
    val textAlign: String? = null,
    val isFlowBox: Boolean = false
) : PageObject {
    override fun withGeometry(
        x: Double,
        y: Double,
        width: Double,
        height: Double,
        scale: Double,
        rotationDeg: Double
    ): TextBoxObject = copy(
        x = x,
        y = y,
        width = width.coerceIn(72.0, 4096.0),
        height = height.coerceAtLeast(32.0),
        scale = scale.coerceIn(0.2, 8.0),
        rotationDeg = normalizeDegrees(rotationDeg),
        isFlowBox = false
    )
}

data class PictureObject(
    override val id: String = newObjectId(),
    override val x: Double = 96.0,
    override val y: Double = 96.0,
    override val width: Double = 280.0,
    override val height: Double = 210.0,
    override val scale: Double = 1.0,
    override val rotationDeg: Double = 0.0,
    val src: String,
    val mediaId: String? = null,
    val alt: String = "",
    val wrap: PictureWrap = PictureWrap.FREE,
    val layer: PictureLayer? = null
) : PageObject {
    override fun withGeometry(
        x: Double,
        y: Double,
        width: Double,
        height: Double,
        scale: Double,
        rotationDeg: Double
    ): PictureObject = copy(
        x = x,
        y = y,
        width = width.coerceIn(40.0, 8192.0),
        height = height.coerceAtLeast(32.0),
        scale = 1.0,
        rotationDeg = normalizeDegrees(rotationDeg),
        wrap = PictureWrap.FREE
    )
}

/**
 * Lossless preservation wrapper for `<div data-note-table="true">` (native editing arrives in M4)
 * and any other unrecognized positioned HTML widgets synced from web.
 */
data class RawPositionedHtmlObject(
    override val id: String = newObjectId(),
    override val x: Double = 64.0,
    override val y: Double = 64.0,
    override val width: Double = 420.0,
    override val height: Double = 180.0,
    override val scale: Double = 1.0,
    override val rotationDeg: Double = 0.0,
    val rawOuterHtml: String,
    val isTable: Boolean = false,
    val previewSummary: String = ""
) : PageObject {
    override fun withGeometry(
        x: Double,
        y: Double,
        width: Double,
        height: Double,
        scale: Double,
        rotationDeg: Double
    ): RawPositionedHtmlObject = copy(
        x = x,
        y = y,
        width = width.coerceIn(80.0, 4096.0),
        height = height.coerceAtLeast(48.0),
        scale = scale.coerceIn(0.2, 8.0),
        rotationDeg = normalizeDegrees(rotationDeg)
    )
}

enum class RichFormatCommand {
    BOLD,
    ITALIC,
    UNDERLINE,
    STRIKETHROUGH,
    SUBSCRIPT,
    SUPERSCRIPT,
    HEADING_1,
    HEADING_2,
    QUOTE,
    BODY,
    BULLET_LIST,
    NUMBERED_LIST,
    ALIGN_LEFT,
    ALIGN_CENTER,
    ALIGN_RIGHT,
    CLEAR_FORMATTING
}

fun newObjectId(): String = "obj-${UUID.randomUUID().toString().replace("-", "").take(12)}"

fun normalizeDegrees(deg: Double): Double {
    val mod = deg % 360.0
    val normalized = when {
        mod > 180.0 -> mod - 360.0
        mod < -180.0 -> mod + 360.0
        else -> mod
    }
    return kotlin.math.round(normalized * 1000.0) / 1000.0
}
