package com.pageforge.pdf.ui.reader

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.pageforge.pdf.core.CropInsets
import com.pageforge.pdf.core.Geometry
import com.pageforge.pdf.core.PageInfo
import com.pageforge.pdf.core.SignatureStroke
import com.pageforge.pdf.core.Tool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Renders one page and routes gestures. Gesture callbacks receive coordinates in
 * cropped display points: the origin is the top-left corner of the visible page
 * area after rotation and cropping, measured in PDF points.
 */
@Composable
fun PageSurface(
    vm: ReaderViewModel,
    pageIndex: Int,
    zoom: Float,
    onTap: (Offset) -> Unit,
    onDragStart: (Offset) -> Unit,
    onDragSelect: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onRotateRequest: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val info = vm.pages.getOrNull(pageIndex) ?: return
    val (dw, dh) = Geometry.displaySize(info.widthPt, info.heightPt, info.rotation)
    val crop = vm.crop
    val visW = (dw - crop.left - crop.right).coerceAtLeast(1f)
    val visH = (dh - crop.top - crop.bottom).coerceAtLeast(1f)
    val density = LocalDensity.current
    var bitmap by remember(pageIndex) { mutableStateOf<Bitmap?>(null) }
    val inkPoints = remember(pageIndex) { mutableListOf<PointF>() }
    var inkVersion by remember(pageIndex) { mutableStateOf(0) }

    BoxWithConstraints(modifier = modifier) {
        val widthDp = maxWidth * zoom
        val heightDp = with(density) {
            (widthDp.toPx() * (visH / visW)).toDp()
        }
        val targetPx = with(density) { widthDp.toPx() }.roundToInt().coerceIn(240, 3200)
        val scale = with(density) { targetPx.toFloat() } / visW

        LaunchedEffect(pageIndex, targetPx, vm.nightMode, crop) {
            bitmap = withContext(Dispatchers.IO) { vm.renderPage(pageIndex, targetPx) }
        }

        Box(
            modifier = Modifier
                .width(widthDp)
                .height(heightDp)
                .background(Color.White)
                .pointerInput(pageIndex, vm.tool) {
                    detectTapGestures(
                        onTap = { offset ->
                            onTap(
                                Offset(offset.x / scale + crop.left, offset.y / scale + crop.top)
                            )
                        },
                        onDoubleTap = { offset ->
                            val half = with(density) { widthDp.toPx() } / 2f
                            onRotateRequest(if (offset.x < half) -90 else 90)
                        }
                    )
                }
                .pointerInput(pageIndex, vm.tool) {
                    if (vm.tool != Tool.INK && vm.tool != Tool.SELECT_TEXT) return@pointerInput
                    detectDragGestures(
                        onDragStart = { offset ->
                            val p = Offset(offset.x / scale + crop.left, offset.y / scale + crop.top)
                            if (vm.tool == Tool.INK) {
                                inkPoints.clear()
                                inkPoints.add(toPdf(p, info))
                            }
                            onDragStart(p)
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val p = Offset(
                                change.position.x / scale + crop.left,
                                change.position.y / scale + crop.top
                            )
                            if (vm.tool == Tool.INK) {
                                inkPoints.add(toPdf(p, info))
                                inkVersion++
                            } else {
                                onDragSelect(p)
                            }
                        },
                        onDragEnd = {
                            if (vm.tool == Tool.INK) {
                                if (inkPoints.size >= 2) {
                                    vm.addInk(
                                        listOf(
                                            SignatureStroke(
                                                points = inkPoints.toList(),
                                                colorArgb = vm.inkColor,
                                                widthPt = vm.inkWidth
                                            )
                                        )
                                    )
                                }
                                inkPoints.clear()
                                inkVersion++
                            }
                            onDragEnd()
                        },
                        onDragCancel = {
                            inkPoints.clear()
                            inkVersion++
                            onDragEnd()
                        }
                    )
                }
        ) {
            val bmp = bitmap
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (bmp != null && !bmp.isRecycled) drawImage(bmp.asImageBitmap())
            }

            val painted = annotationsFor(vm, pageIndex)
            if (painted.isNotEmpty()) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    painted.forEach { a ->
                        val r = Geometry.pdfRectToDisplay(
                            a.rect.left, a.rect.bottom, a.rect.right, a.rect.top,
                            info.widthPt, info.heightPt, info.rotation
                        )
                        val left = (r.left - crop.left) * scale / density.density
                        val top = (r.top - crop.top) * scale / density.density
                        val w = r.width() * scale / density.density
                        val h = r.height() * scale / density.density
                        if (a.type == com.pageforge.pdf.core.AnnoType.INK) {
                            drawRect(
                                color = Color(a.color).copy(alpha = 0.12f),
                                topLeft = Offset(left, top),
                                size = Size(w, h)
                            )
                        } else if (a.type == com.pageforge.pdf.core.AnnoType.NOTE) {
                            drawCircle(
                                color = Color(a.color),
                                radius = (6 * density.density),
                                center = Offset(left + 6, top + 6)
                            )
                        }
                    }
                }
            }

            if (vm.tool == Tool.INK && inkPoints.size >= 2) {
                val version = inkVersion
                Canvas(modifier = Modifier.fillMaxSize()) {
                    if (version < 0) return@Canvas
                    val path = Path()
                    inkPoints.forEachIndexed { i, p ->
                        val (dx, dy) = Geometry.pdfToDisplay(
                            p.x, p.y, info.widthPt, info.heightPt, info.rotation
                        )
                        val x = (dx - crop.left) * scale / density.density
                        val y = (dy - crop.top) * scale / density.density
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path = path,
                        color = Color(vm.inkColor),
                        style = Stroke(
                            width = (vm.inkWidth * scale / density.density).coerceAtLeast(1.5f),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            }

            SelectionOverlay(vm, pageIndex, info, scale / density.density)
        }
    }
}

private fun annotationsFor(vm: ReaderViewModel, pageIndex: Int) =
    vm.annotations.filter { it.pageIndex == pageIndex }

private fun toPdf(p: Offset, info: PageInfo): PointF {
    val (ux, uy) = Geometry.displayToPdf(p.x, p.y, info.widthPt, info.heightPt, info.rotation)
    return PointF(ux, uy)
}

@Composable
private fun SelectionOverlay(
    vm: ReaderViewModel,
    pageIndex: Int,
    info: PageInfo,
    pxPerPt: Float
) {
    val selection = vm.selection
    if (selection == null || selection.pageIndex != pageIndex || selection.quads.isEmpty()) return
    val accent = MaterialTheme.colorScheme.primary
    val crop = vm.crop
    Canvas(modifier = Modifier.fillMaxSize()) {
        selection.quads.forEach { q ->
            val r = Geometry.quadToDisplayRect(q, info.widthPt, info.heightPt, info.rotation)
            drawRect(
                color = accent.copy(alpha = 0.28f),
                topLeft = Offset((r.left - crop.left) * pxPerPt, (r.top - crop.top) * pxPerPt),
                size = Size(r.width() * pxPerPt, r.height() * pxPerPt)
            )
        }
    }
}
