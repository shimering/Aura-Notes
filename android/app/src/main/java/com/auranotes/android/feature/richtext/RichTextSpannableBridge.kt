package com.auranotes.android.feature.richtext

import android.graphics.Color
import android.graphics.Typeface
import android.text.Editable
import android.text.Html
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.QuoteSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.SubscriptSpan
import android.text.style.SuperscriptSpan
import android.text.style.UnderlineSpan
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.em
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.util.Locale

/**
 * Bidirectional bridge between Aura Notes' sanitized rich-text HTML and Android
 * [SpannableStringBuilder] (for native EditText + stylus-to-text editing) as well
 * as Compose [AnnotatedString] (for crisp idle rendering on the canvas).
 */
object RichTextSpannableBridge {

    fun htmlToSpannable(innerHtml: String): SpannableStringBuilder {
        if (innerHtml.isBlank()) return SpannableStringBuilder()
        val spanned = Html.fromHtml(innerHtml, Html.FROM_HTML_MODE_COMPACT)
        val ssb = SpannableStringBuilder(spanned)
        // Trim trailing extra newlines emitted by Html.fromHtml for <p> blocks
        while (ssb.isNotEmpty() && ssb.last() == '\n') {
            ssb.delete(ssb.length - 1, ssb.length)
        }
        return ssb
    }

    /**
     * Serializes an Android [Spanned] back into clean Aura Notes HTML matching `src/utils/noteHtml.ts`.
     */
    fun spannableToHtml(spanned: Spanned): String {
        if (spanned.isEmpty()) return ""
        val raw = Html.toHtml(spanned, Html.TO_HTML_PARAGRAPH_LINES_INDIVIDUAL)
        val doc = Jsoup.parseBodyFragment(raw)
        doc.outputSettings().prettyPrint(false)

        // Normalize Android Html.toHtml <p dir="ltr"> tags to clean <p> or inline fragments
        for (p in doc.select("p")) {
            p.removeAttr("dir")
        }
        // Convert <span style="background-color:#RRGGBB;"> to clean hex without alpha quirks
        for (el in doc.select("[style]")) {
            val cleaned = cleanInlineStyle(el.attr("style"))
            if (cleaned.isEmpty()) el.removeAttr("style") else el.attr("style", cleaned)
        }
        val html = doc.body().html().trim()
        return html
    }

    /**
     * Applies a [RichFormatCommand] to the active selection (or entire editable if collapsed on block ops).
     */
    fun applyCommand(
        editable: Editable,
        selStart: Int,
        selEnd: Int,
        command: RichFormatCommand
    ) {
        val start = minOf(selStart, selEnd).coerceIn(0, editable.length)
        val end = maxOf(selStart, selEnd).coerceIn(0, editable.length)
        val hasSelection = end > start

        when (command) {
            RichFormatCommand.BOLD -> if (hasSelection) toggleStyleSpan(editable, start, end, Typeface.BOLD)
            RichFormatCommand.ITALIC -> if (hasSelection) toggleStyleSpan(editable, start, end, Typeface.ITALIC)
            RichFormatCommand.UNDERLINE -> if (hasSelection) toggleSimpleSpan<UnderlineSpan>(editable, start, end) { UnderlineSpan() }
            RichFormatCommand.STRIKETHROUGH -> if (hasSelection) toggleSimpleSpan<StrikethroughSpan>(editable, start, end) { StrikethroughSpan() }
            RichFormatCommand.SUBSCRIPT -> if (hasSelection) toggleSimpleSpan<SubscriptSpan>(editable, start, end) { SubscriptSpan() }
            RichFormatCommand.SUPERSCRIPT -> if (hasSelection) toggleSimpleSpan<SuperscriptSpan>(editable, start, end) { SuperscriptSpan() }
            RichFormatCommand.HEADING_1 -> {
                val (ls, le) = lineRange(editable, start, end)
                clearBlockHeadingSpans(editable, ls, le)
                editable.setSpan(RelativeSizeSpan(1.5f), ls, le, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                editable.setSpan(StyleSpan(Typeface.BOLD), ls, le, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            RichFormatCommand.HEADING_2 -> {
                val (ls, le) = lineRange(editable, start, end)
                clearBlockHeadingSpans(editable, ls, le)
                editable.setSpan(RelativeSizeSpan(1.25f), ls, le, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                editable.setSpan(StyleSpan(Typeface.BOLD), ls, le, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            RichFormatCommand.QUOTE -> {
                val (ls, le) = lineRange(editable, start, end)
                val existing = editable.getSpans(ls, le, QuoteSpan::class.java)
                if (existing.isNotEmpty()) {
                    existing.forEach { editable.removeSpan(it) }
                } else {
                    editable.setSpan(QuoteSpan(0xFF7C3AED.toInt()), ls, le, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                    editable.setSpan(StyleSpan(Typeface.ITALIC), ls, le, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            RichFormatCommand.BODY -> {
                val (ls, le) = lineRange(editable, start, end)
                clearBlockHeadingSpans(editable, ls, le)
            }
            RichFormatCommand.BULLET_LIST -> toggleLinePrefix(editable, start, end, "• ", numbered = false)
            RichFormatCommand.NUMBERED_LIST -> toggleLinePrefix(editable, start, end, "1. ", numbered = true)
            RichFormatCommand.CLEAR_FORMATTING -> {
                val s = if (hasSelection) start else 0
                val e = if (hasSelection) end else editable.length
                val spans = editable.getSpans(s, e, Any::class.java)
                for (sp in spans) {
                    if (sp is StyleSpan || sp is UnderlineSpan || sp is StrikethroughSpan ||
                        sp is ForegroundColorSpan || sp is BackgroundColorSpan ||
                        sp is RelativeSizeSpan || sp is QuoteSpan ||
                        sp is SubscriptSpan || sp is SuperscriptSpan
                    ) {
                        editable.removeSpan(sp)
                    }
                }
            }
            RichFormatCommand.ALIGN_LEFT,
            RichFormatCommand.ALIGN_CENTER,
            RichFormatCommand.ALIGN_RIGHT -> Unit // Box-level alignment handled by TextBoxObject.textAlign
        }
    }

    fun applyTextColor(editable: Editable, selStart: Int, selEnd: Int, colorInt: Int?) {
        val start = minOf(selStart, selEnd).coerceIn(0, editable.length)
        val end = maxOf(selStart, selEnd).coerceIn(0, editable.length)
        if (end <= start) return
        editable.getSpans(start, end, ForegroundColorSpan::class.java).forEach { editable.removeSpan(it) }
        if (colorInt != null) {
            editable.setSpan(ForegroundColorSpan(colorInt), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    fun applyHighlightColor(editable: Editable, selStart: Int, selEnd: Int, colorInt: Int?) {
        val start = minOf(selStart, selEnd).coerceIn(0, editable.length)
        val end = maxOf(selStart, selEnd).coerceIn(0, editable.length)
        if (end <= start) return
        editable.getSpans(start, end, BackgroundColorSpan::class.java).forEach { editable.removeSpan(it) }
        if (colorInt != null) {
            editable.setSpan(BackgroundColorSpan(colorInt), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /**
     * Converts sanitized Aura Notes HTML into a Compose [AnnotatedString] for fast
     * non-editing display inside positioned text boxes.
     */
    fun htmlToAnnotatedString(innerHtml: String): AnnotatedString {
        if (innerHtml.isBlank()) return AnnotatedString("")
        val doc = Jsoup.parseBodyFragment(innerHtml)
        doc.outputSettings().prettyPrint(false)
        return buildAnnotatedString {
            appendNodes(doc.body().childNodes(), listIndex = null)
        }.let { str ->
            val trimmedEnd = str.text.trimEnd('\n')
            if (trimmedEnd.length < str.length) str.subSequence(0, trimmedEnd.length) else str
        }
    }

    private fun AnnotatedString.Builder.appendNodes(nodes: List<Node>, listIndex: Int?) {
        var olCounter = listIndex ?: 0
        for (node in nodes) {
            when (node) {
                is TextNode -> append(node.text())
                is Element -> {
                    val tag = node.tagName().lowercase(Locale.US)
                    when (tag) {
                        "br" -> append("\n")
                        "hr" -> append("\n──────────\n")
                        "b", "strong" -> {
                            pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                            appendNodes(node.childNodes(), null)
                            pop()
                        }
                        "i", "em" -> {
                            pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                            appendNodes(node.childNodes(), null)
                            pop()
                        }
                        "u" -> {
                            pushStyle(SpanStyle(textDecoration = TextDecoration.Underline))
                            appendNodes(node.childNodes(), null)
                            pop()
                        }
                        "s", "strike", "del" -> {
                            pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
                            appendNodes(node.childNodes(), null)
                            pop()
                        }
                        "sub" -> {
                            pushStyle(SpanStyle(fontSize = 0.75.em, baselineShift = BaselineShift.Subscript))
                            appendNodes(node.childNodes(), null)
                            pop()
                        }
                        "sup" -> {
                            pushStyle(SpanStyle(fontSize = 0.75.em, baselineShift = BaselineShift.Superscript))
                            appendNodes(node.childNodes(), null)
                            pop()
                        }
                        "h1" -> {
                            if (length > 0 && !toAnnotatedString().text.endsWith("\n")) append("\n")
                            pushStyle(SpanStyle(fontSize = 1.65.em, fontWeight = FontWeight.Bold))
                            appendNodes(node.childNodes(), null)
                            pop()
                            append("\n")
                        }
                        "h2", "h3" -> {
                            if (length > 0 && !toAnnotatedString().text.endsWith("\n")) append("\n")
                            pushStyle(SpanStyle(fontSize = 1.35.em, fontWeight = FontWeight.SemiBold))
                            appendNodes(node.childNodes(), null)
                            pop()
                            append("\n")
                        }
                        "blockquote" -> {
                            if (length > 0 && !toAnnotatedString().text.endsWith("\n")) append("\n")
                            pushStyle(SpanStyle(fontStyle = FontStyle.Italic, color = ComposeColor(0xFF6B7280)))
                            append("│ ")
                            appendNodes(node.childNodes(), null)
                            pop()
                            append("\n")
                        }
                        "ul" -> {
                            if (length > 0 && !toAnnotatedString().text.endsWith("\n")) append("\n")
                            appendNodes(node.childNodes(), listIndex = -1)
                        }
                        "ol" -> {
                            if (length > 0 && !toAnnotatedString().text.endsWith("\n")) append("\n")
                            appendNodes(node.childNodes(), listIndex = 1)
                        }
                        "li" -> {
                            val prefix = if (listIndex != null && listIndex > 0) "${olCounter++}. " else "• "
                            append(prefix)
                            appendNodes(node.childNodes(), null)
                            append("\n")
                        }
                        "span", "font", "mark" -> {
                            val style = parseElementSpanStyle(node, tag)
                            if (style != null) {
                                pushStyle(style)
                                appendNodes(node.childNodes(), null)
                                pop()
                            } else {
                                appendNodes(node.childNodes(), null)
                            }
                        }
                        "p", "div" -> {
                            val style = parseElementSpanStyle(node, tag)
                            if (style != null) pushStyle(style)
                            appendNodes(node.childNodes(), null)
                            if (style != null) pop()
                            if (length > 0 && !toAnnotatedString().text.endsWith("\n")) append("\n")
                        }
                        else -> appendNodes(node.childNodes(), null)
                    }
                }
            }
        }
    }

    private fun parseElementSpanStyle(el: Element, tag: String): SpanStyle? {
        val styles = NoteHtmlCodec.parseInlineStyles(el.attr("style"))
        var fg: ComposeColor? = null
        var bg: ComposeColor? = if (tag == "mark") ComposeColor(0x66FACC15) else null
        var weight: FontWeight? = null
        var fontStyle: FontStyle? = null
        var deco: TextDecoration? = null

        val colorAttr = styles["color"] ?: el.attr("color").takeIf { it.isNotBlank() }
        colorAttr?.let { parseCssColor(it) }?.let { fg = ComposeColor(it) }
        styles["background-color"]?.let { parseCssColor(it) }?.let { bg = ComposeColor(it) }
        if (styles["font-weight"] in setOf("bold", "700", "800", "900")) weight = FontWeight.Bold
        if (styles["font-style"] == "italic") fontStyle = FontStyle.Italic
        val td = styles["text-decoration"] ?: styles["text-decoration-line"] ?: ""
        if (td.contains("underline") && td.contains("line-through")) {
            deco = TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
        } else if (td.contains("underline")) {
            deco = TextDecoration.Underline
        } else if (td.contains("line-through")) {
            deco = TextDecoration.LineThrough
        }

        if (fg == null && bg == null && weight == null && fontStyle == null && deco == null) return null
        return SpanStyle(
            color = fg ?: ComposeColor.Unspecified,
            background = bg ?: ComposeColor.Unspecified,
            fontWeight = weight,
            fontStyle = fontStyle,
            textDecoration = deco
        )
    }

    private fun parseCssColor(raw: String): Int? {
        val s = raw.trim()
        if (s.startsWith("#")) {
            return runCatching { Color.parseColor(s) }.getOrNull()
        }
        val rgbMatch = Regex("^rgba?\\((\\d+),\\s*(\\d+),\\s*(\\d+)(?:,\\s*([0-9.]+))?\\)$", RegexOption.IGNORE_CASE).matchEntire(s)
        if (rgbMatch != null) {
            val r = rgbMatch.groupValues[1].toInt().coerceIn(0, 255)
            val g = rgbMatch.groupValues[2].toInt().coerceIn(0, 255)
            val b = rgbMatch.groupValues[3].toInt().coerceIn(0, 255)
            val a = rgbMatch.groupValues[4].toFloatOrNull()?.let { (it * 255f).toInt().coerceIn(0, 255) } ?: 255
            return Color.argb(a, r, g, b)
        }
        return runCatching { Color.parseColor(s) }.getOrNull()
    }

    private fun toggleStyleSpan(editable: Editable, start: Int, end: Int, style: Int) {
        val existing = editable.getSpans(start, end, StyleSpan::class.java).filter { it.style == style }
        if (existing.isNotEmpty()) {
            existing.forEach { editable.removeSpan(it) }
        } else {
            editable.setSpan(StyleSpan(style), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private inline fun <reified T : Any> toggleSimpleSpan(
        editable: Editable,
        start: Int,
        end: Int,
        create: () -> T
    ) {
        val existing = editable.getSpans(start, end, T::class.java)
        if (existing.isNotEmpty()) {
            existing.forEach { editable.removeSpan(it) }
        } else {
            editable.setSpan(create(), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun clearBlockHeadingSpans(editable: Editable, start: Int, end: Int) {
        editable.getSpans(start, end, RelativeSizeSpan::class.java).forEach { editable.removeSpan(it) }
        editable.getSpans(start, end, QuoteSpan::class.java).forEach { editable.removeSpan(it) }
        editable.getSpans(start, end, StyleSpan::class.java).forEach { editable.removeSpan(it) }
    }

    private fun lineRange(editable: Editable, start: Int, end: Int): Pair<Int, Int> {
        val text = editable.toString()
        val ls = text.lastIndexOf('\n', (start - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
        val le = text.indexOf('\n', end).let { if (it < 0) text.length else it }
        return ls to le
    }

    private fun toggleLinePrefix(editable: Editable, start: Int, end: Int, prefix: String, numbered: Boolean) {
        val (ls, le) = lineRange(editable, start, end)
        val slice = editable.subSequence(ls, le).toString()
        val lines = slice.split('\n')
        val allPrefixed = lines.all { it.startsWith("• ") || Regex("^\\d+\\. ").containsMatchIn(it) }
        val replacement = if (allPrefixed) {
            lines.joinToString("\n") { it.removePrefix("• ").replace(Regex("^\\d+\\. "), "") }
        } else {
            lines.mapIndexed { idx, line ->
                val bare = line.removePrefix("• ").replace(Regex("^\\d+\\. "), "")
                if (numbered) "${idx + 1}. $bare" else "$prefix$bare"
            }.joinToString("\n")
        }
        editable.replace(ls, le, replacement)
    }

    private fun cleanInlineStyle(styleAttr: String): String {
        val allowed = setOf(
            "color", "background-color", "font-weight", "font-style",
            "text-decoration", "text-decoration-line", "text-align"
        )
        return NoteHtmlCodec.parseInlineStyles(styleAttr)
            .filterKeys { it in allowed }
            .entries
            .joinToString(" ") { "${it.key}: ${it.value};" }
    }
}
