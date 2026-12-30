package com.auranotes.android.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class StrokePoint(
    val x: Double,
    val y: Double,
    val pressure: Double = 0.5,
    val time: Long = 0L
)

@Serializable
enum class PenTool {
    @SerialName("pen") PEN,
    @SerialName("fountain") FOUNTAIN,
    @SerialName("highlighter") HIGHLIGHTER,
    @SerialName("eraser") ERASER,
    @SerialName("text") TEXT,
    @SerialName("select") SELECT;

    val isWritingTool: Boolean
        get() = this == PEN || this == FOUNTAIN || this == HIGHLIGHTER

    val isDrawingTool: Boolean
        get() = isWritingTool || this == ERASER
}

@Serializable
enum class SelectMode {
    @SerialName("rect") RECT,
    @SerialName("ellipse") ELLIPSE,
    @SerialName("lasso") LASSO
}

@Serializable
enum class StrokeLayer {
    @SerialName("front") FRONT,
    @SerialName("back") BACK
}

@Serializable
enum class EraserMode {
    @SerialName("object") OBJECT,
    @SerialName("pixel") PIXEL
}

@Serializable
enum class InkBackground {
    @SerialName("none") NONE,
    @SerialName("ruled") RULED,
    @SerialName("grid") GRID,
    @SerialName("dotted") DOTTED
}

@Serializable
enum class ArrowSide {
    @SerialName("left") LEFT,
    @SerialName("right") RIGHT,
    @SerialName("top") TOP,
    @SerialName("bottom") BOTTOM
}

@Serializable
data class ArrowAnchor(
    val objectId: String,
    val side: ArrowSide? = null
)

@Serializable
enum class ArrowKind {
    @SerialName("straight") STRAIGHT,
    @SerialName("curved") CURVED
}

@Serializable
data class ArrowPoint(
    val x: Double,
    val y: Double
)

@Serializable
data class NoteArrow(
    val id: String,
    val kind: ArrowKind,
    val start: ArrowPoint,
    val end: ArrowPoint,
    val bend: ArrowPoint? = null,
    val color: String,
    val width: Double,
    val startAnchor: ArrowAnchor? = null,
    val endAnchor: ArrowAnchor? = null
)

@Serializable
enum class PageLayout {
    @SerialName("portrait") PORTRAIT,
    @SerialName("landscape") LANDSCAPE,
    @SerialName("canvas") CANVAS
}

@Serializable
data class Stroke(
    val id: String,
    val points: List<StrokePoint>,
    val color: String,
    val width: Double,
    val tool: PenTool,
    val opacity: Double? = null,
    val groupId: String? = null,
    val layer: StrokeLayer? = null
)

@Serializable
data class TextBlockLayout(
    val x: Double,
    val y: Double,
    val scale: Double,
    val rotation: Double
)

@Serializable
data class NotePage(
    val id: String,
    val content: String = "",
    val inkStrokes: List<Stroke> = emptyList(),
    val inkPreviewUrl: String? = null,
    val inkBackground: InkBackground? = null,
    val pageColor: String? = null,
    val pageLayout: PageLayout? = null,
    val textLayout: TextBlockLayout? = null,
    val layerOrder: List<String>? = null,
    val arrows: List<NoteArrow>? = null,
    val pdfImage: String? = null,
    val pdfText: String? = null,
    val bookmarked: Boolean? = null,
    val recognizedText: String? = null
)

@Serializable
data class Note(
    val id: String,
    val title: String,
    val parentId: String? = null,
    val isFolder: Boolean? = null,
    val linkedNoteIds: List<String>? = null,
    val isTemplate: Boolean? = null,
    val firstPageId: String? = null,
    val extraPages: List<NotePage>? = null,
    val tags: List<String> = emptyList(),
    val color: String = "#3b82f6",
    val pinned: Boolean? = null,
    val createdAt: Long,
    val updatedAt: Long,
    // First page fields (flattened to match src/types/note.ts)
    val content: String = "",
    val inkStrokes: List<Stroke> = emptyList(),
    val inkPreviewUrl: String? = null,
    val inkBackground: InkBackground? = null,
    val pageColor: String? = null,
    val pageLayout: PageLayout? = null,
    val textLayout: TextBlockLayout? = null,
    val layerOrder: List<String>? = null,
    val arrows: List<NoteArrow>? = null,
    val pdfImage: String? = null,
    val pdfText: String? = null,
    val bookmarked: Boolean? = null,
    val recognizedText: String? = null
) {
    val isFolderEntry: Boolean
        get() = isFolder == true

    val isPinned: Boolean
        get() = pinned == true

    val effectiveFirstPageId: String
        get() = firstPageId ?: id

    fun allPages(): List<NotePage> {
        val first = NotePage(
            id = effectiveFirstPageId,
            content = content,
            inkStrokes = inkStrokes,
            inkPreviewUrl = inkPreviewUrl,
            inkBackground = inkBackground,
            pageColor = pageColor,
            pageLayout = pageLayout,
            textLayout = textLayout,
            layerOrder = layerOrder,
            arrows = arrows,
            pdfImage = pdfImage,
            pdfText = pdfText,
            bookmarked = bookmarked,
            recognizedText = recognizedText
        )
        return listOf(first) + (extraPages ?: emptyList())
    }

    fun pageCount(): Int = 1 + (extraPages?.size ?: 0)

    fun pageAt(index: Int): NotePage {
        val pages = allPages()
        return pages.getOrElse(index.coerceIn(0, pages.lastIndex)) { pages.first() }
    }

    fun withUpdatedPage(index: Int, transform: (NotePage) -> NotePage): Note {
        val pages = allPages().toMutableList()
        val safeIdx = index.coerceIn(0, pages.lastIndex)
        pages[safeIdx] = transform(pages[safeIdx])
        val first = pages.first()
        val rest = if (pages.size > 1) pages.drop(1) else null
        return copy(
            firstPageId = first.id,
            content = first.content,
            inkStrokes = first.inkStrokes,
            inkPreviewUrl = first.inkPreviewUrl,
            inkBackground = first.inkBackground,
            pageColor = first.pageColor,
            pageLayout = first.pageLayout,
            textLayout = first.textLayout,
            layerOrder = first.layerOrder,
            arrows = first.arrows,
            pdfImage = first.pdfImage,
            pdfText = first.pdfText,
            bookmarked = first.bookmarked,
            recognizedText = first.recognizedText,
            extraPages = rest,
            updatedAt = System.currentTimeMillis()
        )
    }

    fun withAddedPage(newPage: NotePage): Note {
        val updatedExtras = (extraPages ?: emptyList()) + newPage
        return copy(
            extraPages = updatedExtras,
            updatedAt = System.currentTimeMillis()
        )
    }

    fun withDeletedPage(index: Int): Note {
        val pages = allPages()
        if (pages.size <= 1) return this
        val safeIdx = index.coerceIn(0, pages.lastIndex)
        val remaining = pages.filterIndexed { i, _ -> i != safeIdx }
        val first = remaining.first()
        val rest = if (remaining.size > 1) remaining.drop(1) else null
        return copy(
            firstPageId = first.id,
            content = first.content,
            inkStrokes = first.inkStrokes,
            inkPreviewUrl = first.inkPreviewUrl,
            inkBackground = first.inkBackground,
            pageColor = first.pageColor,
            pageLayout = first.pageLayout,
            textLayout = first.textLayout,
            layerOrder = first.layerOrder,
            arrows = first.arrows,
            pdfImage = first.pdfImage,
            pdfText = first.pdfText,
            bookmarked = first.bookmarked,
            recognizedText = first.recognizedText,
            extraPages = rest,
            updatedAt = System.currentTimeMillis()
        )
    }
}
