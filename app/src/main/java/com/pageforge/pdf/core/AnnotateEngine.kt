package com.pageforge.pdf.core

import android.graphics.PointF
import android.graphics.RectF
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationTextMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream

/**
 * Writes annotations into a PDF. Text markup uses real QuadPoints; freehand ink
 * is stored as an /Ink annotation with an explicit appearance stream because the
 * Android port of PDFBox does not ship a PDAnnotationInk class.
 */
object AnnotateEngine {

    fun colorComponents(argb: Int): FloatArray = floatArrayOf(
        ((argb shr 16) and 0xFF) / 255f,
        ((argb shr 8) and 0xFF) / 255f,
        (argb and 0xFF) / 255f
    )

    private fun pdColor(argb: Int): PDColor = PDColor(colorComponents(argb), PDDeviceRGB.INSTANCE)

    private fun bounds(quads: List<FloatArray>): PDRectangle {
        var l = Float.MAX_VALUE
        var b = Float.MAX_VALUE
        var r = -Float.MAX_VALUE
        var t = -Float.MAX_VALUE
        quads.forEach { q ->
            var i = 0
            while (i < q.size) {
                l = minOf(l, q[i]); r = maxOf(r, q[i])
                b = minOf(b, q[i + 1]); t = maxOf(t, q[i + 1])
                i += 2
            }
        }
        if (l > r || b > t) return PDRectangle(0f, 0f, 1f, 1f)
        return PDRectangle(l, b, maxOf(r - l, 1f), maxOf(t - b, 1f))
    }

    fun addTextMarkup(
        doc: PDDocument,
        pageIndex: Int,
        type: AnnoType,
        quads: List<FloatArray>,
        colorArgb: Int
    ): Boolean {
        if (quads.isEmpty() || pageIndex !in 0 until doc.numberOfPages) return false
        val flat = FloatArray(quads.size * 8)
        var k = 0
        quads.forEach { q ->
            for (i in 0 until minOf(8, q.size)) {
                flat[k++] = q[i]
            }
        }
        if (k != flat.size) return false
        val subtype = when (type) {
            AnnoType.UNDERLINE -> PDAnnotationTextMarkup.SUB_TYPE_UNDERLINE
            AnnoType.STRIKEOUT -> PDAnnotationTextMarkup.SUB_TYPE_STRIKEOUT
            else -> PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT
        }
        val page = doc.getPage(pageIndex)
        val anno = PDAnnotationTextMarkup(subtype)
        anno.quadPoints = flat
        anno.rectangle = bounds(quads)
        anno.color = pdColor(colorArgb)
        anno.contents = ""
        anno.constantOpacity = 1f
        page.annotations.add(anno)
        return true
    }

    fun addInk(
        doc: PDDocument,
        pageIndex: Int,
        strokes: List<SignatureStroke>,
        pageRotation: Int
    ): Boolean {
        if (strokes.isEmpty() || pageIndex !in 0 until doc.numberOfPages) return false
        val page = doc.getPage(pageIndex)
        val crop = page.cropBox
        var l = Float.MAX_VALUE
        var b = Float.MAX_VALUE
        var r = -Float.MAX_VALUE
        var t = -Float.MAX_VALUE
        strokes.forEach { s ->
            s.points.forEach { p ->
                l = minOf(l, p.x); r = maxOf(r, p.x)
                b = minOf(b, p.y); t = maxOf(t, p.y)
            }
        }
        if (l > r) return false
        val maxWidth = strokes.maxOf { it.widthPt }
        val pad = maxWidth * 2f + 2f
        val rect = PDRectangle(l - pad, b - pad, (r - l) + pad * 2f, (t - b) + pad * 2f)
        val dict = COSDictionary()
        dict.setItem(COSName.TYPE, COSName.getPDFName("Annot"))
        dict.setItem(COSName.SUBTYPE, COSName.getPDFName("Ink"))
        dict.setItem(COSName.RECT, rect)
        dict.setItem(COSName.F, COSInteger.get(4))
        val inkList = COSArray()
        strokes.forEach { s ->
            val line = COSArray()
            s.points.forEach { p ->
                line.add(COSFloat(p.x))
                line.add(COSFloat(p.y))
            }
            if (line.size() >= 4) inkList.add(line)
        }
        dict.setItem(COSName.getPDFName("InkList"), inkList)
        val first = strokes.first()
        dict.setItem(COSName.C, COSArray().also {
            val c = colorComponents(first.colorArgb)
            it.add(COSFloat(c[0])); it.add(COSFloat(c[1])); it.add(COSFloat(c[2]))
        })
        val bs = COSDictionary()
        bs.setItem(COSName.W, COSFloat(maxWidth))
        bs.setItem(COSName.S, COSName.getPDFName("S"))
        dict.setItem(COSName.getPDFName("BS"), bs)

        val anno = PDAnnotationMarkup(dict)
        anno.appearance = appearanceFor(doc, anno, strokes, rect, pageRotation)
        page.annotations.add(anno)
        return true
    }

    private fun appearanceFor(
        doc: PDDocument,
        anno: PDAnnotation,
        strokes: List<SignatureStroke>,
        rect: PDRectangle,
        pageRotation: Int
    ): PDAppearanceDictionary {
        val ap = PDAppearanceStream(doc)
        ap.bBox = PDRectangle(rect.width, rect.height)
        ap.resources = PDResources()
        val cs = PDPageContentStream(doc, ap)
        val ox = rect.lowerLeftX
        val oy = rect.lowerLeftY
        strokes.forEach { s ->
            if (s.points.size < 2) return@forEach
            val c = colorComponents(s.colorArgb)
            cs.setStrokingColor(c[0], c[1], c[2])
            cs.setLineWidth(s.widthPt)
            cs.setLineCapStyle(1)
            cs.setLineJoinStyle(1)
            cs.moveTo(s.points[0].x - ox, s.points[0].y - oy)
            for (i in 1 until s.points.size) {
                cs.lineTo(s.points[i].x - ox, s.points[i].y - oy)
            }
            cs.stroke()
        }
        cs.close()
        val apDict = PDAppearanceDictionary()
        apDict.setNormalAppearance(ap)
        return apDict
    }

    fun addNote(doc: PDDocument, pageIndex: Int, xPt: Float, yPt: Float, text: String, colorArgb: Int): Boolean {
        if (pageIndex !in 0 until doc.numberOfPages) return false
        val page = doc.getPage(pageIndex)
        val note = PDAnnotationText()
        note.rectangle = PDRectangle(xPt, yPt, 22f, 22f)
        note.contents = text
        note.color = pdColor(colorArgb)
        note.name = PDAnnotationText.NAME_NOTE
        note.setOpen(false)
        page.annotations.add(note)
        return true
    }

    fun list(doc: PDDocument): List<AnnoInfo> {
        val out = ArrayList<AnnoInfo>()
        for (i in 0 until doc.numberOfPages) {
            val page = doc.getPage(i)
            val annots = try {
                page.annotations
            } catch (e: Exception) {
                emptyList()
            }
            annots.forEachIndexed { idx, a ->
                val type = when (a) {
                    is PDAnnotationTextMarkup -> when {
                        a.subtype == PDAnnotationTextMarkup.SUB_TYPE_UNDERLINE -> AnnoType.UNDERLINE
                        a.subtype == PDAnnotationTextMarkup.SUB_TYPE_STRIKEOUT -> AnnoType.STRIKEOUT
                        else -> AnnoType.HIGHLIGHT
                    }
                    is PDAnnotationText -> AnnoType.NOTE
                    is PDAnnotationWidget -> return@forEachIndexed
                    is PDAnnotationLink -> return@forEachIndexed
                    else -> if (a.subtype == "Ink") AnnoType.INK else return@forEachIndexed
                }
                val rect = a.rectangle ?: PDRectangle(0f, 0f, 0f, 0f)
                val color = try {
                    a.color?.components?.let { comps ->
                        when (comps.size) {
                            3 -> (0xFF shl 24) or ((comps[0] * 255).toInt() shl 16) or
                                ((comps[1] * 255).toInt() shl 8) or (comps[2] * 255).toInt()
                            1 -> {
                                val g = (comps[0] * 255).toInt()
                                (0xFF shl 24) or (g shl 16) or (g shl 8) or g
                            }
                            else -> 0xFFFFC107.toInt()
                        }
                    } ?: 0xFFFFC107.toInt()
                } catch (e: Exception) {
                    0xFFFFC107.toInt()
                }
                out.add(
                    AnnoInfo(
                        pageIndex = i,
                        annotIndex = idx,
                        type = type,
                        color = color,
                        text = a.contents ?: "",
                        rect = RectF(rect.lowerLeftX, rect.upperRightY, rect.upperRightX, rect.lowerLeftY)
                    )
                )
            }
        }
        return out
    }

    fun removeAt(doc: PDDocument, pageIndex: Int, annotIndex: Int): Boolean {
        if (pageIndex !in 0 until doc.numberOfPages) return false
        return try {
            val annots = doc.getPage(pageIndex).annotations
            if (annotIndex !in annots.indices) return false
            annots.removeAt(annotIndex)
            true
        } catch (e: Exception) {
            false
        }
    }

    fun remove(doc: PDDocument, infos: List<AnnoInfo>): Int {
        var n = 0
        infos.groupBy { it.pageIndex }.forEach { (page, list) ->
            list.map { it.annotIndex }.sortedDescending().forEach { idx ->
                if (removeAt(doc, page, idx)) n++
            }
        }
        return n
    }

    fun inkHits(inPage: RectF, annoRect: RectF, tolerancePt: Float): Boolean {
        val grown = RectF(annoRect)
        grown.inset(-tolerancePt, -tolerancePt)
        return RectF.intersects(grown, inPage)
    }

    fun pointsToStrokes(points: List<List<PointF>>, colorArgb: Int, widthPt: Float): List<SignatureStroke> =
        points.map { SignatureStroke(it, colorArgb, widthPt) }
}
