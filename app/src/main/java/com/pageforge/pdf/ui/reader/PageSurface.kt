package com.pageforge.pdf.ui.reader

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pageforge.pdf.core.Geometry
import com.pageforge.pdf.core.PageInfo
import com.pageforge.pdf.core.SignatureStroke
import com.pageforge.pdf.core.Tool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val MAX_PINCH = 5f

/**
 * Renders one page and routes gestures. Gesture callbacks receive coordinates in
 * cropped display points: the origin is the top-left corner of the visible page
 * area after rotation and cropping, measured in PDF points.
 *
 * Pan and pinch live on the page box itself, so pointer coordinates inside the
 * callbacks stay in page space and the transform is applied for us.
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
    var scale by remember(pageIndex) { mutableStateOf(1f) }
    var offset by remember(pageIndex) { mutableStateOf(Offset.Zero) }

    // Drawing a stroke or dragging a selection must not fight the pan gesture.
    val drawing = vm.tool == Tool.INK || vm.tool == Tool.SELECT_TEXT

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        val widthDp = maxWidth * zoom
        val heightDp = with(density) { (widthDp.toPx() * (visH / visW)).toDp() }
        val targetPx = with(density) { widthDp.toPx() }.roundToInt().coerceIn(240, 3200)
        val pxPerPt = with(density) { targetPx.toFloat() } / visW
        val boxW = constraints.maxWidth.toFloat()
        val boxH = constraints.maxHeight.toFloat()

        LaunchedEffect(pageIndex, targetPx, vm.nightMode, crop) {
            bitmap = withContext(Dispatchers.IO) { vm.renderPage(pageIndex, targetPx) }
        }
        LaunchedEffect(pageIndex) {
            scale = 1f
            offset = Offset.Zero
        }

        Box(
            modifier = Modifier
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
                .width(widthDp)
                .height(heightDp)
                .background(Color.White)
                .pointerInput(pageIndex, drawing) {
                    if (drawing) return@pointerInput
                    detectTransformGestures { _, pan, zoomChange, _ ->
                        val next = (scale * zoomChange).coerceIn(1f, MAX_PINCH)
                        scale = next
                        offset = clampOffset(
                            offset + pan,
                            next,
                            with(density) { widthDp.toPx() },
                            with(density) { heightDp.toPx() },
                            boxW,
                            boxH
                        )
                    }
                }
                .pointerInput(pageIndex, vm.tool, pxPerPt) {
                    detectTapGestures(
                        onTap = { p ->
                            onTap(
                                Offset(p.x / pxPerPt + crop.left, p.y / pxPerPt + crop.top)
                            )
                        },
                        onDoubleTap = { p ->
                            if (scale > 1.02f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.4f
                                offset = clampOffset(
                                    Offset(
                                        (boxW / 2f - p.x) * (scale - 1f),
                                        (boxH / 2f - p.y) * (scale - 1f)
                                    ),
                                    scale,
                                    with(density) { widthDp.toPx() },
                                    with(density) { heightDp.toPx() },
                                    boxW,
                                    boxH
                                )
                            }
                        }
                    )
                }
                .pointerInput(pageIndex, vm.tool, pxPerPt) {
                    if (!drawing) return@pointerInput
                    detectDragGestures(
                        onDragStart = { p ->
                            val pt = toPoint(p, pxPerPt, crop.left, crop.top)
                            if (vm.tool == Tool.INK) {
                                inkPoints.clear()
                                inkPoints.add(toPdf(pt, info))
                            }
                            onDragStart(pt)
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val pt = toPoint(change.position, pxPerPt, crop.left, crop.top)
                            if (vm.tool == Tool.INK) {
                                inkPoints.add(toPdf(pt, info))
                                inkVersion++
                            } else {
                                onDragSelect(pt)
                            }
                        },
                        onDragEnd = {
                            if (vm.tool == Tool.INK) {
                                if (inkPoints.size >= 2) {
                                    vm.addInk(
                                        strokes = listOf(
                                            SignatureStroke(
                                                points = inkPoints.toList(),
                                                colorArgb = vm.inkColor,
                                                widthPt = vm.inkWidth
                                            )
                                        ),
                                        pageIndex = pageIndex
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

            val painted = vm.annotations.filter { it.pageIndex == pageIndex }
            if (painted.isNotEmpty()) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    painted.forEach { a ->
                        val r = Geometry.pdfRectToDisplay(
                            a.rect.left, a.rect.bottom, a.rect.right, a.rect.top,
                            info.widthPt, info.heightPt, info.rotation
                        )
                        val left = (r.left - crop.left) * pxPerPt
                        val top = (r.top - crop.top) * pxPerPt
                        val w = r.width() * pxPerPt
                        val h = r.height() * pxPerPt
                        if (a.type == com.pageforge.pdf.core.AnnoType.INK) {
                            drawRect(
                                color = Color(a.color).copy(alpha = 0.12f),
                                topLeft = Offset(left, top),
                                size = Size(w, h)
                            )
                        } else if (a.type == com.pageforge.pdf.core.AnnoType.NOTE) {
                            drawCircle(
                                color = Color(a.color),
                                radius = 7f,
                                center = Offset(left + 7f, top + 7f)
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
                        val x = (dx - crop.left) * pxPerPt
                        val y = (dy - crop.top) * pxPerPt
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path = path,
                        color = Color(vm.inkColor),
                        style = Stroke(
                            width = (vm.inkWidth * pxPerPt).coerceAtLeast(1.6f),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            }

            SelectionOverlay(vm, pageIndex, info, pxPerPt)
        }
    }
}

/** Keeps the page from being dragged off screen; centred on both axes. */
private fun clampOffset(
    proposed: Offset,
    scale: Float,
    pageW: Float,
    pageH: Float,
    boxW: Float,
    boxH: Float
): Offset {
    val maxX = ((pageW * scale - boxW) / 2f).coerceAtLeast(0f)
    val maxY = ((pageH * scale - boxH) / 2f).coerceAtLeast(0f)
    return Offset(
        proposed.x.coerceIn(-maxX, maxX),
        proposed.y.coerceIn(-maxY, maxY)
    )
}

private fun toPoint(p: Offset, pxPerPt: Float, cropLeft: Float, cropTop: Float): Offset =
    Offset(p.x / pxPerPt + cropLeft, p.y / pxPerPt + cropTop)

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
