package com.pageforge.pdf.ui.sign

import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pageforge.pdf.R
import com.pageforge.pdf.core.Geometry
import com.pageforge.pdf.core.SignatureStroke
import com.pageforge.pdf.ui.reader.ReaderViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignScreen(vm: ReaderViewModel, onDone: () -> Unit) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var width by remember { mutableStateOf(2.6f) }
    var placed by remember { mutableStateOf(false) }

    fun place() {
        val info = vm.pages.getOrNull(vm.state.currentPage) ?: return
        val all = strokes.flatMap { it }
        if (all.size < 2) return
        val minX = all.minOf { it.x }
        val maxX = all.maxOf { it.x }
        val minY = all.minOf { it.y }
        val maxY = all.maxOf { it.y }
        if (maxX - minX <= 0f || maxY - minY <= 0f) return
        val (dw, dh) = Geometry.displaySize(info.widthPt, info.heightPt, info.rotation)
        val targetW = dw * 0.42f
        val scale = targetW / (maxX - minX)
        val originX = dw * 0.94f - targetW
        val originY = dh * 0.86f
        val converted = strokes.mapNotNull { stroke ->
            val points = stroke.map { p ->
                val nx = originX + (p.x - minX) * scale
                val ny = originY + (p.y - minY) * scale
                val (px, py) = Geometry.displayToPdf(nx, ny, dw, dh, info.rotation)
                PointF(px, py)
            }
            if (points.size < 2) null else SignatureStroke(points, 0xFF1B1B1B.toInt(), width * 1.1f)
        }
        if (converted.isEmpty()) return
        placed = vm.addInk(converted)
        if (placed) strokes.clear()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sign_title)) },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.anno_width),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Slider(
                        value = width,
                        onValueChange = { width = it },
                        valueRange = 1f..6f,
                        modifier = Modifier.weight(1f).padding(start = 12.dp)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            strokes.clear()
                            current = emptyList()
                            placed = false
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.sign_clear)) }
                    Button(
                        onClick = { place() },
                        enabled = strokes.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.sign_place)) }
                }
                if (placed) {
                    Text(
                        stringResource(R.string.action_done),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            Text(
                text = stringResource(R.string.sign_draw),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp))
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { current = listOf(it) },
                            onDragEnd = {
                                if (current.size > 1) strokes.add(current)
                                current = emptyList()
                            },
                            onDragCancel = { current = emptyList() },
                            onDrag = { change, _ -> current = current + change.position }
                        )
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val ink = Color(0xFF1B1B1B)
                    strokes.forEach { s -> drawInk(s, ink, width) }
                    drawInk(current, ink, width)
                }
            }
        }
    }
}

private fun DrawScope.drawInk(points: List<Offset>, color: Color, widthDp: Float) {
    if (points.isEmpty()) return
    if (points.size == 1) {
        drawCircle(color, radius = widthDp * 1.4f, center = points[0])
        return
    }
    val path = Path().apply {
        moveTo(points[0].x, points[0].y)
        var i = 1
        while (i < points.size) {
            val prev = points[i - 1]
            val cur = points[i]
            val mid = Offset((prev.x + cur.x) / 2f, (prev.y + cur.y) / 2f)
            quadraticTo(prev.x, prev.y, mid.x, mid.y)
            i++
        }
        lineTo(points.last().x, points.last().y)
    }
    drawPath(path, color, style = Stroke(width = widthDp * 2f, cap = StrokeCap.Round))
}
