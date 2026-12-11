package com.pageforge.pdf.ui.reader

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.pageforge.pdf.core.Geometry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Page preview for the thumbnail strips. Rendering goes through the view model
 * so that every preview shares the single document lock.
 */
@Composable
fun ThumbCard(
    vm: ReaderViewModel,
    index: Int,
    selected: Boolean,
    widthFraction: Float = 0.78f,
    modifier: Modifier = Modifier
) {
    val info = vm.pages.getOrNull(index) ?: return
    val (dw, dh) = Geometry.displaySize(info.widthPt, info.heightPt, info.rotation)
    val aspect = if (dh > 0f) dw / dh else 0.7f
    var bmp by remember(index, vm.doc) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(index, vm.doc) {
        if (bmp == null) {
            bmp = withContext(Dispatchers.IO) { vm.renderThumb(index) }
        }
    }

    val border = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Box(
        modifier = modifier
            .fillMaxWidth(widthFraction)
            .aspectRatio(aspect.coerceIn(0.3f, 2.5f))
            .clip(RoundedCornerShape(4.dp))
            .background(Color.White)
            .border(if (selected) 2.dp else 1.dp, border, RoundedCornerShape(4.dp))
    ) {
        val b = bmp
        if (b != null && !b.isRecycled) {
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
