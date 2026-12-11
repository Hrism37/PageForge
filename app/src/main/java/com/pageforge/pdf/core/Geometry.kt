package com.pageforge.pdf.core

import android.graphics.RectF
import kotlin.math.abs

/**
 * Conversions between the rendered page image (top-left origin, rotation
 * applied, measured in points) and unrotated PDF user space with the crop box
 * lower-left corner as the origin.
 */
object Geometry {

    fun displaySize(widthPt: Float, heightPt: Float, rotation: Int): Pair<Float, Float> =
        if (rotation == 90 || rotation == 270) heightPt to widthPt else widthPt to heightPt

    /** Display point (top-left origin) to unrotated user space. */
    fun displayToPdf(xd: Float, yd: Float, w: Float, h: Float, rotation: Int): Pair<Float, Float> =
        when (rotation) {
            90 -> yd to xd
            180 -> (w - xd) to yd
            270 -> (w - yd) to (h - xd)
            else -> xd to (h - yd)
        }

    /** Unrotated user space to display point (top-left origin). */
    fun pdfToDisplay(x: Float, y: Float, w: Float, h: Float, rotation: Int): Pair<Float, Float> =
        when (rotation) {
            90 -> y to x
            180 -> (w - x) to y
            270 -> (h - y) to (w - x)
            else -> x to (h - y)
        }

    fun quadToDisplayRect(quad: FloatArray, w: Float, h: Float, rotation: Int): RectF {
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var i = 0
        while (i < 8) {
            val (dx, dy) = pdfToDisplay(quad[i], quad[i + 1], w, h, rotation)
            if (dx < minX) minX = dx
            if (dx > maxX) maxX = dx
            if (dy < minY) minY = dy
            if (dy > maxY) maxY = dy
            i += 2
        }
        return RectF(minX, minY, maxX, maxY)
    }

    /** Bounding rectangle of a PDF-space rectangle, expressed in display points. */
    fun pdfRectToDisplay(
        left: Float,
        bottom: Float,
        right: Float,
        top: Float,
        w: Float,
        h: Float,
        rotation: Int
    ): RectF {
        val corners = floatArrayOf(left, bottom, right, bottom, left, top, right, top)
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var i = 0
        while (i < 8) {
            val (dx, dy) = pdfToDisplay(corners[i], corners[i + 1], w, h, rotation)
            if (dx < minX) minX = dx
            if (dx > maxX) maxX = dx
            if (dy < minY) minY = dy
            if (dy > maxY) maxY = dy
            i += 2
        }
        return RectF(minX, minY, maxX, maxY)
    }

    /** Union of every quad of a text selection, in display points. */
    fun selectionRect(quads: List<FloatArray>, w: Float, h: Float, rotation: Int): RectF? {
        if (quads.isEmpty()) return null
        val out = RectF()
        var first = true
        quads.forEach { q ->
            val r = quadToDisplayRect(q, w, h, rotation)
            if (first) {
                out.set(r)
                first = false
            } else {
                out.union(r)
            }
        }
        return out
    }

    fun quadContains(quad: FloatArray, px: Float, py: Float, w: Float, h: Float, rotation: Int): Boolean {
        val r = quadToDisplayRect(quad, w, h, rotation)
        return px >= r.left && px <= r.right && py >= r.top && py <= r.bottom
    }
}

/**
 * Character level selection over one page. Coordinates are display points so
 * the caller only needs a scale factor to reach pixels.
 */
object Selection {

    /** Index of the closest character to a point, preferring the same line. */
    fun nearest(text: PageText, x: Float, y: Float, w: Float, h: Float, rotation: Int): Int {
        if (text.chars.isEmpty()) return -1
        var best = -1
        var bestCost = Float.MAX_VALUE
        for (i in text.chars.indices) {
            val c = text.chars[i]
            val r = Geometry.quadToDisplayRect(c.quad, w, h, rotation)
            val dx = when {
                x < r.left -> r.left - x
                x > r.right -> x - r.right
                else -> 0f
            }
            val dy = when {
                y < r.top -> r.top - y
                y > r.bottom -> y - r.bottom
                else -> 0f
            }
            // vertical distance dominates: pick the line first, then the caret
            val cost = dy * 4f + dx
            if (cost < bestCost) {
                bestCost = cost
                best = i
            }
        }
        return best
    }

    fun build(text: PageText, anchor: Int, focus: Int): TextSelection {
        if (anchor < 0 || focus < 0 || text.chars.isEmpty()) {
            return TextSelection(text.pageIndex, -1, -1, emptyList(), "")
        }
        val from = minOf(anchor, focus).coerceIn(0, text.chars.lastIndex)
        val to = maxOf(anchor, focus).coerceIn(0, text.chars.lastIndex)
        val quads = ArrayList<FloatArray>(to - from + 1)
        val sb = StringBuilder()
        var lastLine = -1
        for (i in from..to) {
            val c = text.chars[i]
            quads.add(c.quad)
            if (lastLine != -1 && c.lineIndex != lastLine) sb.append('\n')
            sb.append(c.ch)
            lastLine = c.lineIndex
        }
        return TextSelection(text.pageIndex, from, to, quads, sb.toString().trim())
    }

    fun wordAt(text: PageText, index: Int): Pair<Int, Int> = text.wordRangeAt(index)

    fun lineBounds(text: PageText, index: Int): Pair<Int, Int> {
        if (index !in text.chars.indices) return 0 to 0
        val line = text.chars[index].lineIndex
        var s = index
        var e = index
        while (s > 0 && text.chars[s - 1].lineIndex == line) s--
        while (e < text.chars.lastIndex && text.chars[e + 1].lineIndex == line) e++
        return s to e
    }

    fun verticalDistance(a: CharBox, b: CharBox): Float = abs(a.centerY - b.centerY)
}
