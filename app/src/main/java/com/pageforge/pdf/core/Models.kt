package com.pageforge.pdf.core

import android.graphics.RectF

enum class ViewMode { SINGLE, SPREAD, CONTINUOUS }

enum class AnnoType(val pdfSubtype: String) {
    HIGHLIGHT("Highlight"),
    UNDERLINE("Underline"),
    STRIKEOUT("StrikeOut"),
    INK("Ink"),
    NOTE("Text")
}

enum class Tool { NONE, SELECT_TEXT, HIGHLIGHT, UNDERLINE, STRIKEOUT, INK, ERASER, NOTE }

data class PageInfo(
    val index: Int,
    val widthPt: Float,
    val heightPt: Float,
    val rotation: Int,
    val label: String = (index + 1).toString()
)

data class AnnoInfo(
    val pageIndex: Int,
    val annotIndex: Int,
    val type: AnnoType,
    val color: Int,
    val text: String,
    val rect: RectF
)

data class OutlineNode(
    val title: String,
    val pageIndex: Int,
    val children: List<OutlineNode> = emptyList()
) {
    fun flatten(depth: Int = 0, out: MutableList<Pair<OutlineNode, Int>> = mutableListOf()): List<Pair<OutlineNode, Int>> {
        out.add(this to depth)
        children.forEach { it.flatten(depth + 1, out) }
        return out
    }
}

data class CharBox(
    val ch: String,
    val quad: FloatArray,
    val lineIndex: Int,
    val sizePt: Float,
    val isSpace: Boolean
) {
    val left: Float get() = minOf(quad[0], quad[2], quad[4], quad[6])
    val right: Float get() = maxOf(quad[0], quad[2], quad[4], quad[6])
    val top: Float get() = maxOf(quad[1], quad[3], quad[5], quad[7])
    val bottom: Float get() = minOf(quad[1], quad[3], quad[5], quad[7])
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun buildText(start: Int, end: Int, chars: List<CharBox>): String {
        val sb = StringBuilder()
        for (i in start..end) sb.append(chars[i].ch)
        return sb.toString()
    }
}

data class PageText(
    val pageIndex: Int,
    val chars: List<CharBox>,
    val lines: List<IntRange>
) {
    fun wordRangeAt(index: Int): Pair<Int, Int> {
        if (chars.isEmpty()) return 0 to 0
        var s = index.coerceIn(0, chars.lastIndex)
        var e = s
        while (s > 0 && !chars[s - 1].isSpace) s--
        while (e < chars.lastIndex && !chars[e + 1].isSpace) e++
        return s to e
    }
}

data class TextSelection(
    val pageIndex: Int,
    val first: Int,
    val last: Int,
    val quads: List<FloatArray>,
    val text: String
) {
    val isEmpty: Boolean get() = quads.isEmpty()
}

data class SearchHit(
    val pageIndex: Int,
    val charStart: Int,
    val charEnd: Int,
    val snippet: String,
    val quads: List<FloatArray>
)

data class FormFieldInfo(
    val name: String,
    val type: FieldType,
    val value: String,
    val options: List<String> = emptyList(),
    val checked: Boolean = false,
    val readOnly: Boolean = false,
    val pageIndex: Int = -1,
    val rect: RectF = RectF(),
    val multiline: Boolean = false
)

enum class FieldType { TEXT, CHECKBOX, RADIO, CHOICE, SIGNATURE, UNKNOWN }

data class CropInsets(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    companion object { val NONE = CropInsets(0f, 0f, 0f, 0f) }
}

data class ImageExportOptions(
    val dpi: Int = 150,
    val format: ImageFormat = ImageFormat.PNG,
    val quality: Int = 90,
    val pages: List<Int> = emptyList()
)

enum class ImageFormat(val ext: String, val mime: String) {
    PNG("png", "image/png"),
    JPEG("jpg", "image/jpeg"),
    WEBP("webp", "image/webp")
}

data class CompressOptions(
    val imageDpi: Int = 110,
    val jpegQuality: Float = 0.6f,
    val dropMetadata: Boolean = true
)

data class WatermarkOptions(
    val text: String,
    val sizePt: Float = 42f,
    val opacity: Float = 0.18f,
    val colorArgb: Int = 0xFF6B7A75.toInt(),
    val rotationDeg: Float = 45f,
    val tiled: Boolean = true
)

data class PageNumberOptions(
    val pattern: String = "%d / %d",
    val sizePt: Float = 9f,
    val marginPt: Float = 24f,
    val colorArgb: Int = 0xFF444444.toInt(),
    val startAt: Int = 1,
    val skipFirst: Boolean = false
)

data class SecurityOptions(
    val userPassword: String = "",
    val ownerPassword: String = "",
    val allowPrint: Boolean = true,
    val allowCopy: Boolean = true,
    val allowModify: Boolean = true,
    val allowAnnotate: Boolean = true,
    val allowForms: Boolean = true
)

data class SignatureStroke(
    val points: List<android.graphics.PointF>,
    val colorArgb: Int,
    val widthPt: Float
)

data class DocumentStats(
    val pageCount: Int,
    val annotationCount: Int,
    val formFieldCount: Int,
    val hasOutline: Boolean,
    val encrypted: Boolean
)
