package com.pageforge.pdf.core

import android.graphics.Bitmap
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.rendering.ImageType
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.io.OutputStream

object ExportEngine {

    fun exportImages(doc: PDDocument, outDir: File, options: ImageExportOptions): List<File> {
        outDir.mkdirs()
        val pages = options.pages.ifEmpty { (0 until doc.numberOfPages).toList() }
        val renderer = PDFRenderer(doc)
        renderer.isSubsamplingAllowed = true
        val out = ArrayList<File>(pages.size)
        for (index in pages) {
            if (index !in 0 until doc.numberOfPages) continue
            val bitmap = renderer.renderImageWithDPI(index, options.dpi.toFloat(), ImageType.RGB)
            val file = File(outDir, "page_${(index + 1).toString().padStart(3, '0')}.${options.format.ext}")
            file.outputStream().buffered().use { stream ->
                val fmt = when (options.format) {
                    ImageFormat.PNG -> Bitmap.CompressFormat.PNG
                    ImageFormat.JPEG -> Bitmap.CompressFormat.JPEG
                    ImageFormat.WEBP -> Bitmap.CompressFormat.WEBP
                }
                bitmap.compress(fmt, options.quality.coerceIn(1, 100), stream)
            }
            bitmap.recycle()
            out.add(file)
        }
        return out
    }

    fun extractText(doc: PDDocument, out: File) {
        val stripper = PDFTextStripper()
        stripper.sortByPosition = true
        val text = stripper.getText(doc)
        out.writeText(text)
    }

    /**
     * Re-renders every page as a single compressed bitmap and writes a new document.
     * This is the only reliable way to shrink scanned documents without a JPEG rewrite
     * pass over every embedded image, and it is what the UI exposes as "compress".
     */
    fun compress(doc: PDDocument, out: OutputStream, options: CompressOptions) {
        val renderer = PDFRenderer(doc)
        renderer.isSubsamplingAllowed = true
        PDDocument().use { target ->
            for (index in 0 until doc.numberOfPages) {
                val source = doc.getPage(index)
                val bitmap = renderer.renderImageWithDPI(index, options.imageDpi.toFloat(), ImageType.RGB)
                var quality = options.jpegQuality.coerceIn(0.2f, 0.95f)
                var bytes = encodeJpeg(bitmap, quality)
                while (bytes.size > 240_000 && quality > 0.25f) {
                    quality -= 0.1f
                    bytes = encodeJpeg(bitmap, quality)
                }
                val box = source.cropBox
                val page = PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle(0f, 0f, box.width, box.height))
                target.addPage(page)
                val image = com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory.createFromImage(target, bitmap, quality, options.imageDpi)
                PDPageContentStream(target, page).use { cs ->
                    cs.drawImage(image, 0f, 0f, box.width, box.height)
                }
                bitmap.recycle()
            }
            target.save(out)
        }
    }

    private fun encodeJpeg(bitmap: Bitmap, quality: Float): ByteArray {
        val buffer = java.io.ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, (quality * 100).toInt().coerceIn(1, 100), buffer)
        return buffer.toByteArray()
    }

    fun addWatermark(doc: PDDocument, options: WatermarkOptions) {
        if (options.text.isBlank()) return
        val font = PDType1Font.HELVETICA
        val rgb = rgbOf(options.colorArgb)
        val alpha = options.opacity.coerceIn(0.02f, 1f)
        for (index in 0 until doc.numberOfPages) {
            val page = doc.getPage(index)
            val box = page.cropBox
            val resources = page.resources ?: com.tom_roush.pdfbox.pdmodel.PDResources().also { page.resources = it }
            val state = PDExtendedGraphicsState()
            state.setNonStrokingAlphaConstant(alpha)
            state.setStrokingAlphaConstant(alpha)
            resources.add(state)
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                cs.saveGraphicsState()
                cs.setGraphicsStateParameters(state)
                cs.setNonStrokingColor(rgb[0], rgb[1], rgb[2])
                cs.setFont(font, options.sizePt)
                if (options.tiled) {
                    val stepX = options.sizePt * 5.2f
                    val stepY = options.sizePt * 3.6f
                    var y = 0f
                    var row = 0
                    while (y < box.height + stepY) {
                        var x = if (row % 2 == 0) 0f else stepX / 2f
                        while (x < box.width + stepX) {
                            drawRotatedText(cs, options.text, x, y, options.rotationDeg)
                            x += stepX
                        }
                        y += stepY
                        row++
                    }
                } else {
                    val width = font.getStringWidth(options.text) / 1000f * options.sizePt
                    val cx = (box.width - width) / 2f
                    val cy = box.height / 2f
                    drawRotatedText(cs, options.text, cx, cy, options.rotationDeg)
                }
                cs.restoreGraphicsState()
            }
        }
    }

    private fun drawRotatedText(cs: PDPageContentStream, text: String, x: Float, y: Float, degrees: Float) {
        cs.beginText()
        cs.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(degrees.toDouble()), x, y))
        cs.showText(safeText(text))
        cs.endText()
    }

    fun addPageNumbers(doc: PDDocument, options: PageNumberOptions) {
        val font = PDType1Font.HELVETICA
        val rgb = rgbOf(options.colorArgb)
        val total = doc.numberOfPages
        for (index in 0 until total) {
            if (options.skipFirst && index == 0) continue
            val page = doc.getPage(index)
            val box = page.cropBox
            val display = index + options.startAt
            val label = formatPattern(options.pattern, display, total)
            val width = font.getStringWidth(label) / 1000f * options.sizePt
            val x = (box.width - width) / 2f
            val y = options.marginPt.coerceIn(4f, box.height / 3f)
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                cs.setNonStrokingColor(rgb[0], rgb[1], rgb[2])
                cs.beginText()
                cs.setFont(font, options.sizePt)
                cs.newLineAtOffset(x, y)
                cs.showText(label)
                cs.endText()
            }
        }
    }

    /**
     * Splits a document into one PDF per page range. A range list of 0..0 keeps the whole
     * document in a single file; each entry becomes `<prefix>_<from>-<to>.pdf` in [outDir].
     */
    fun splitPages(doc: PDDocument, outDir: File, ranges: List<IntRange>, prefix: String = "part"): List<File> {
        outDir.mkdirs()
        val last = doc.numberOfPages - 1
        val out = ArrayList<File>(ranges.size)
        ranges.forEachIndexed { order, range ->
            val from = range.first.coerceIn(0, last)
            val to = range.last.coerceIn(from, last)
            PDDocument().use { target ->
                for (index in from..to) target.importPage(doc.getPage(index))
                val name = "${prefix}_${order + 1}_${from + 1}-${to + 1}.pdf"
                val file = File(outDir, name)
                target.save(file)
                out.add(file)
            }
        }
        return out
    }

    /** Even-page split: every `size` pages become one file. */
    fun splitEvery(doc: PDDocument, size: Int): List<IntRange> {
        if (size <= 0 || doc.numberOfPages == 0) return emptyList()
        val ranges = ArrayList<IntRange>()
        var start = 0
        while (start < doc.numberOfPages) {
            ranges.add(start..(start + size - 1).coerceAtMost(doc.numberOfPages - 1))
            start += size
        }
        return ranges
    }

    /** Appends every page of [others] to [doc] and returns how many pages were added. */
    fun mergeInto(doc: PDDocument, others: List<PDDocument>): Int {
        var added = 0
        others.forEach { source ->
            for (index in 0 until source.numberOfPages) {
                doc.importPage(source.getPage(index))
                added++
            }
        }
        return added
    }

    private fun formatPattern(pattern: String, page: Int, total: Int): String {
        return try {
            when {
                pattern.contains("%d") && pattern.count { it == 'd' } >= 2 -> String.format(pattern, page, total)
                pattern.contains("%d") -> String.format(pattern, page)
                else -> "$page / $total"
            }
        } catch (e: Exception) {
            "$page / $total"
        }
    }

    /** Helvetica only covers Latin-1, so anything else is replaced to keep the call stream valid. */
    private fun safeText(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) sb.append(if (ch.code in 32..126) ch else '?')
        return sb.toString()
    }

    private fun rgbOf(argb: Int): FloatArray = floatArrayOf(
        ((argb shr 16) and 0xFF) / 255f,
        ((argb shr 8) and 0xFF) / 255f,
        (argb and 0xFF) / 255f
    )
}
