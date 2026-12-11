package com.pageforge.pdf.core

import android.graphics.Bitmap
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFontDescriptor
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.rendering.ImageType
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File

object PdfEngine {

    fun load(file: File, password: String? = null): PDDocument =
        if (password.isNullOrEmpty()) PDDocument.load(file) else PDDocument.load(file, password)

    fun needsPassword(file: File): Boolean {
        val doc = try {
            PDDocument.load(file)
        } catch (e: Exception) {
            return e is com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
        }
        doc.close()
        return false
    }

    fun pageInfos(doc: PDDocument): List<PageInfo> {
        val out = ArrayList<PageInfo>(doc.numberOfPages)
        for (i in 0 until doc.numberOfPages) {
            val page = doc.getPage(i)
            val box = page.cropBox
            out.add(PageInfo(i, box.width, box.height, page.rotation))
        }
        return out
    }

    fun displaySize(info: PageInfo): Pair<Float, Float> =
        if (info.rotation == 90 || info.rotation == 270) info.heightPt to info.widthPt
        else info.widthPt to info.heightPt

    fun renderer(doc: PDDocument): PDFRenderer = PDFRenderer(doc).apply {
        isSubsamplingAllowed = true
    }

    fun renderPage(r: PDFRenderer, pageIndex: Int, targetWidthPx: Int, info: PageInfo): Bitmap {
        val (dw, _) = displaySize(info)
        val scale = if (dw <= 0f) 1f else (targetWidthPx / dw).coerceIn(0.2f, 6f)
        return r.renderImage(pageIndex, scale, ImageType.RGB)
    }

    fun renderThumbnail(r: PDFRenderer, pageIndex: Int, targetWidthPx: Int): Bitmap =
        r.renderImage(pageIndex, targetWidthPx / 600f, ImageType.RGB)

    // ---- page operations -------------------------------------------------

    fun rotatePage(doc: PDDocument, pageIndex: Int, delta: Int) {
        val page = doc.getPage(pageIndex)
        var r = (page.rotation + delta) % 360
        if (r < 0) r += 360
        page.rotation = r
    }

    fun deletePages(doc: PDDocument, indices: Collection<Int>): Int {
        val sorted = indices.distinct().sortedDescending()
        var removed = 0
        for (i in sorted) {
            if (i in 0 until doc.numberOfPages) {
                doc.pages.remove(i)
                removed++
            }
        }
        return removed
    }

    fun duplicatePages(doc: PDDocument, indices: Collection<Int>): Int {
        var added = 0
        indices.distinct().sorted().forEach { src ->
            if (src in 0 until doc.numberOfPages) {
                val copy = doc.importPage(doc.getPage(src))
                movePage(doc, doc.numberOfPages - 1, src + 1)
                added++
            }
        }
        return added
    }

    fun insertBlank(doc: PDDocument, afterIndex: Int, sizeFromIndex: Int = afterIndex): Int {
        val src = doc.getPage(sizeFromIndex.coerceIn(0, doc.numberOfPages - 1))
        val blank = PDPage(PDRectangle(src.cropBox.width, src.cropBox.height))
        doc.pages.add(blank)
        val at = (afterIndex + 1).coerceIn(0, doc.numberOfPages - 1)
        movePage(doc, doc.numberOfPages - 1, at)
        return at
    }

    fun importPagesFrom(doc: PDDocument, source: PDDocument, pageIndices: List<Int>, atIndex: Int): Int {
        var at = atIndex.coerceIn(0, doc.numberOfPages)
        var n = 0
        for (i in pageIndices) {
            if (i !in 0 until source.numberOfPages) continue
            doc.importPage(source.getPage(i))
            movePage(doc, doc.numberOfPages - 1, at)
            at++
            n++
        }
        return n
    }

    fun movePage(doc: PDDocument, from: Int, to: Int) {
        if (from == to) return
        if (from !in 0 until doc.numberOfPages) return
        val page = doc.getPage(from)
        doc.pages.remove(from)
        val target = to.coerceIn(0, doc.numberOfPages)
        if (target >= doc.numberOfPages) doc.pages.add(page)
        else doc.pages.insertBefore(page, doc.pages.get(target))
    }

    fun movePages(doc: PDDocument, sources: List<Int>, to: Int): Int {
        val ordered = sources.filter { it in 0 until doc.numberOfPages }.distinct().sorted()
        if (ordered.isEmpty()) return to
        val pages = ordered.map { doc.getPage(it) }
        ordered.sortedDescending().forEach { doc.pages.remove(it) }
        var at = to.coerceIn(0, doc.numberOfPages)
        pages.forEach { p ->
            if (at >= doc.numberOfPages) doc.pages.add(p)
            else doc.pages.insertBefore(p, doc.pages.get(at))
            at++
        }
        return at - pages.size
    }

    // ---- outline ---------------------------------------------------------

    fun outline(doc: PDDocument): List<OutlineNode> {
        val catalog = doc.documentCatalog ?: return emptyList()
        val root: PDDocumentOutline = catalog.documentOutline ?: return emptyList()
        return readSiblings(root, doc, 0)
    }

    private fun readSiblings(parent: PDOutlineNode, doc: PDDocument, depth: Int): List<OutlineNode> {
        if (depth > 12) return emptyList()
        val out = ArrayList<OutlineNode>()
        var child = parent.firstChild
        var guard = 0
        while (child != null && guard++ < 5000) {
            val page = try {
                child.findDestinationPage(doc)
            } catch (e: Exception) {
                null
            }
            val idx = if (page == null) -1 else doc.pages.indexOf(page)
            val children = readSiblings(child, doc, depth + 1)
            out.add(OutlineNode(child.title ?: "", idx, children))
            child = child.nextSibling
        }
        return out
    }

    // ---- text with quads -------------------------------------------------

    private class Collector : PDFTextStripper() {
        val items = ArrayList<TextPosition>()
        override fun processTextPosition(text: TextPosition) {
            items.add(text)
        }
    }

    fun extractPageText(doc: PDDocument, pageIndex: Int): PageText {
        val collector = Collector()
        collector.startPage = pageIndex + 1
        collector.endPage = pageIndex + 1
        collector.sortByPosition = true
        collector.getText(doc)
        val page = doc.getPage(pageIndex)
        val crop = page.cropBox
        val rot = page.rotation
        val chars = ArrayList<CharBox>(collector.items.size)
        var lastY = Float.NaN
        var line = 0
        for (t in collector.items) {
            val raw = t.unicode ?: continue
            val text = raw.replace('\u0000', ' ')
            if (text.isEmpty()) continue
            val quad = quadFor(t, crop, rot) ?: continue
            if (lastY.isNaN() || kotlin.math.abs(t.yDirAdj - lastY) > 1.2f) {
                if (!lastY.isNaN()) line++
                lastY = t.yDirAdj
            }
            chars.add(CharBox(text, quad, line, t.fontSizeInPt, text.isBlank()))
        }
        val lines = ArrayList<IntRange>()
        var start = 0
        for (i in 1..chars.size) {
            if (i == chars.size || chars[i].lineIndex != chars[i - 1].lineIndex) {
                lines.add(start until i)
                start = i
            }
        }
        return PageText(pageIndex, chars, lines)
    }

    private const val DEFAULT_ASCENT = 0.75f
    private const val DEFAULT_DESCENT = 0.25f

    private fun ascDesc(font: com.tom_roush.pdfbox.pdmodel.font.PDFont): Pair<Float, Float> {
        return try {
            val fd: PDFontDescriptor? = font.fontDescriptor
            if (fd == null) return DEFAULT_ASCENT to DEFAULT_DESCENT
            val a = if (fd.ascent > 0f) fd.ascent / 1000f else DEFAULT_ASCENT
            val d = if (fd.descent < 0f) -fd.descent / 1000f else DEFAULT_DESCENT
            a to d
        } catch (e: Exception) {
            DEFAULT_ASCENT to DEFAULT_DESCENT
        }
    }

    /**
     * Builds the four corners of one glyph in unrotated PDF user space, in the
     * order QuadPoints expects: upper-left, upper-right, lower-left, lower-right.
     */
    private fun quadFor(t: TextPosition, crop: PDRectangle, rotation: Int): FloatArray? {
        val size = t.fontSizeInPt
        if (size <= 0f) return null
        val (asc, desc) = ascDesc(t.font)
        // advance direction for the page rotation
        var ax: Float
        var ay: Float
        when (rotation) {
            90 -> { ax = 0f; ay = 1f }
            180 -> { ax = -1f; ay = 0f }
            270 -> { ax = 0f; ay = -1f }
            else -> { ax = 1f; ay = 0f }
        }
        if (t.dir == 180f) { ax = -ax; ay = -ay }
        val ux = ay
        val uy = -ax
        val px = t.x
        val py = t.y
        val w = t.widthDirAdj
        val c1x = px + ux * asc * size
        val c1y = py + uy * asc * size
        val c2x = c1x + ax * w
        val c2y = c1y + ay * w
        val c4x = px - ux * desc * size
        val c4y = py - uy * desc * size
        val c3x = c4x + ax * w
        val c3y = c4y + ay * w
        val ox = crop.lowerLeftX
        val oy = crop.lowerLeftY
        return floatArrayOf(
            c1x + ox, c1y + oy,
            c2x + ox, c2y + oy,
            c4x + ox, c4y + oy,
            c3x + ox, c3y + oy
        )
    }

    fun searchPage(text: PageText, query: String): List<SearchHit> {
        if (query.isEmpty() || text.chars.isEmpty()) return emptyList()
        val joined = StringBuilder(text.chars.size)
        text.chars.forEach { joined.append(it.ch) }
        val hay = joined.toString()
        val needle = query
        val hits = ArrayList<SearchHit>()
        var from = 0
        while (true) {
            val idx = hay.indexOf(needle, from, ignoreCase = true)
            if (idx < 0) break
            val end = idx + needle.length - 1
            if (end < text.chars.size) {
                val quads = ArrayList<FloatArray>(end - idx + 1)
                for (i in idx..end) quads.add(text.chars[i].quad)
                val snippet = hay.substring(
                    (idx - 24).coerceAtLeast(0),
                    (end + 25).coerceAtMost(hay.length)
                ).replace('\n', ' ')
                hits.add(SearchHit(text.pageIndex, idx, end, snippet, quads))
            }
            from = idx + needle.length.coerceAtLeast(1)
            if (hits.size > 400) break
        }
        return hits
    }

    fun searchAll(doc: PDDocument, query: String, limit: Int = 300): List<SearchHit> {
        val out = ArrayList<SearchHit>()
        for (i in 0 until doc.numberOfPages) {
            out.addAll(searchPage(extractPageText(doc, i), query))
            if (out.size >= limit) break
        }
        return out
    }

    // ---- misc ------------------------------------------------------------

    fun stats(doc: PDDocument): DocumentStats {
        var annos = 0
        for (i in 0 until doc.numberOfPages) {
            annos += try {
                doc.getPage(i).annotations.size
            } catch (e: Exception) {
                0
            }
        }
        val form = try {
            doc.documentCatalog?.acroForm
        } catch (e: Exception) {
            null
        }
        val fields = try {
            form?.fields?.size ?: 0
        } catch (e: Exception) {
            0
        }
        val hasOutline = try {
            doc.documentCatalog?.documentOutline != null
        } catch (e: Exception) {
            false
        }
        return DocumentStats(doc.numberOfPages, annos, fields, hasOutline, doc.isEncrypted)
    }
}
