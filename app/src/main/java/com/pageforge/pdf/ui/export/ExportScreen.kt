package com.pageforge.pdf.ui.export

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.pageforge.pdf.R
import com.pageforge.pdf.core.CompressOptions
import com.pageforge.pdf.core.ExportEngine
import com.pageforge.pdf.core.ImageExportOptions
import com.pageforge.pdf.core.ImageFormat
import com.pageforge.pdf.core.PageNumberOptions
import com.pageforge.pdf.core.PrintEngine
import com.pageforge.pdf.core.WatermarkOptions
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.pageforge.pdf.ui.reader.ReaderViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportScreen(vm: ReaderViewModel, wide: Boolean, onDone: () -> Unit) {
    val appContext = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()

    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var showWatermark by remember { mutableStateOf(false) }
    var showNumbers by remember { mutableStateOf(false) }

    var format by remember { mutableStateOf(ImageFormat.PNG) }
    var dpi by remember { mutableStateOf(150f) }
    var quality by remember { mutableStateOf(90f) }
    var compressDpi by remember { mutableStateOf(110f) }
    var compressQuality by remember { mutableStateOf(0.6f) }
    var showSplit by remember { mutableStateOf(false) }
    var splitSize by remember { mutableStateOf(1f) }
    var merging by remember { mutableStateOf(false) }

    val mergeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || vm.doc == null) return@rememberLauncherForActivityResult
        merging = true
        scope.launch {
            val ok = vm.editPages(vm.state.pageCount - 1) { doc ->
                val temp = File(appContext.cacheDir, "merge.pdf")
                try {
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        temp.outputStream().use { out -> input.copyTo(out) }
                    } ?: return@editPages
                    PDDocument.load(temp).use { source ->
                        ExportEngine.mergeInto(doc, listOf(source))
                    }
                } finally {
                    temp.delete()
                }
            }
            merging = false
            if (!ok) message = appContext.getString(R.string.error_open)
        }
    }

    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri == null || vm.doc == null) return@rememberLauncherForActivityResult
        busy = true
        vm.saveTo(uri) { ok ->
            busy = false
            message = if (ok) null else appContext.getString(R.string.error_save)
        }
    }

    fun runBlock(label: Int, block: suspend () -> File?) {
        if (vm.doc == null) return
        busy = true
        message = null
        scope.launch {
            val file = runCatching { block() }.getOrNull()
            busy = false
            if (file == null) {
                message = appContext.getString(R.string.error_save)
                return@launch
            }
            shareFile(appContext, file, label)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.export_title)) },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // ---- Save ----
                SectionLabel(stringResource(R.string.export_save))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { saveAs.launch(vm.state.title.ifBlank { "document.pdf" }) },
                        enabled = !busy && vm.doc != null,
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.action_save_as)) }
                    OutlinedButton(
                        onClick = {
                            val f = vm.saveToCache()
                            if (f != null) shareFile(appContext, f, R.string.export_share)
                            else message = appContext.getString(R.string.error_save)
                        },
                        enabled = !busy && vm.doc != null,
                        modifier = Modifier.weight(1f)
                    ) { Text(stringResource(R.string.export_share)) }
                }
                OutlinedButton(
                    onClick = {
                        val f = vm.saveToCache()
                        if (f != null) {
                            PrintEngine.printDocument(
                                appContext,
                                f,
                                vm.state.title.ifBlank { "document" }
                            )
                        } else {
                            message = appContext.getString(R.string.error_save)
                        }
                    },
                    enabled = !busy && vm.doc != null,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.export_print)) }

                HorizontalDivider()
                SectionLabel(stringResource(R.string.export_images))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ImageFormat.entries.forEach { f ->
                        FilterChip(
                            selected = format == f,
                            onClick = { format = f },
                            label = { Text(f.name) }
                        )
                    }
                }
                SliderRow(
                    label = stringResource(R.string.export_dpi, dpi.toInt()),
                    value = dpi,
                    range = 72f..300f,
                    steps = 2,
                    onValue = { dpi = it }
                )
                if (format != ImageFormat.PNG) {
                    SliderRow(
                        label = stringResource(R.string.export_quality, quality.toInt()),
                        value = quality,
                        range = 40f..100f,
                        steps = 5,
                        onValue = { quality = it }
                    )
                }
                Button(
                    onClick = {
                        runBlock(R.string.export_share) {
                            val opts = ImageExportOptions(
                                dpi = dpi.toInt(),
                                format = format,
                                quality = quality.toInt(),
                                pages = (0 until vm.state.pageCount).toList()
                            )
                            val files = vm.withDoc { d ->
                                val outDir = File(appContext.cacheDir, "images")
                                outDir.mkdirs()
                                outDir.listFiles()?.forEach { it.delete() }
                                ExportEngine.exportImages(d, outDir, opts)
                            } ?: return@runBlock null
                            val zip = File(appContext.cacheDir, "images.zip")
                            ZipOutputStream(zip.outputStream().buffered()).use { zos ->
                                files.forEach { f ->
                                    zos.putNextEntry(ZipEntry(f.name))
                                    f.inputStream().use { it.copyTo(zos) }
                                    zos.closeEntry()
                                }
                            }
                            zip
                        }
                    },
                    enabled = !busy && vm.doc != null,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.export_images)) }

                HorizontalDivider()
                SectionLabel(stringResource(R.string.export_text))
                Button(
                    onClick = {
                        runBlock(R.string.export_share) {
                            val f = File(appContext.cacheDir, "text.txt")
                            vm.withDoc { d -> ExportEngine.extractText(d, f) }
                                ?: return@runBlock null
                            f
                        }
                    },
                    enabled = !busy && vm.doc != null,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.export_text)) }

                HorizontalDivider()
                SectionLabel(stringResource(R.string.export_compress))
                SliderRow(
                    label = stringResource(R.string.export_dpi, compressDpi.toInt()),
                    value = compressDpi,
                    range = 72f..160f,
                    steps = 3,
                    onValue = { compressDpi = it }
                )
                SliderRow(
                    label = stringResource(R.string.export_quality, (compressQuality * 100).toInt()),
                    value = compressQuality,
                    range = 0.3f..0.9f,
                    steps = 5,
                    onValue = { compressQuality = it }
                )
                Button(
                    onClick = {
                        runBlock(R.string.export_share) {
                            val f = File(appContext.cacheDir, "compressed.pdf")
                            val opts = CompressOptions(compressDpi.toInt(), compressQuality, true)
                            vm.withDoc { d ->
                                f.outputStream().buffered().use { out ->
                                    ExportEngine.compress(d, out, opts)
                                }
                            } ?: return@runBlock null
                            f
                        }
                    },
                    enabled = !busy && vm.doc != null,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.export_compress)) }

                HorizontalDivider()
                SectionLabel(stringResource(R.string.export_merge))
                Button(
                    onClick = { runCatching { mergeLauncher.launch(arrayOf("application/pdf")) } },
                    enabled = !busy && !merging && vm.doc != null,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.export_merge)) }

                SectionLabel(stringResource(R.string.export_split))
                Button(
                    onClick = { showSplit = true },
                    enabled = !busy && vm.doc != null,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.export_split)) }

                HorizontalDivider()
                SectionLabel(stringResource(R.string.export_watermark))
                Button(
                    onClick = { showWatermark = true },
                    enabled = !busy && vm.doc != null,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.export_watermark)) }

                SectionLabel(stringResource(R.string.export_page_numbers))
                Button(
                    onClick = { showNumbers = true },
                    enabled = !busy && vm.doc != null,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.export_page_numbers)) }

                Spacer(Modifier.height(30.dp))
            }

            if (busy) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator() }
            }
        }
    }

    if (showWatermark) {
        WatermarkDialog(
            onDismiss = { showWatermark = false },
            onConfirm = { opts ->
                showWatermark = false
                runBlock(R.string.export_share) {
                    val copy = vm.copyForExport() ?: return@runBlock null
                    val f = File(appContext.cacheDir, "watermark.pdf")
                    try {
                        ExportEngine.addWatermark(copy, opts)
                        copy.save(f)
                    } finally {
                        runCatching { copy.close() }
                    }
                    f
                }
            }
        )
    }

    if (showNumbers) {
        NumbersDialog(
            onDismiss = { showNumbers = false },
            onConfirm = { opts ->
                showNumbers = false
                runBlock(R.string.export_share) {
                    val copy = vm.copyForExport() ?: return@runBlock null
                    val f = File(appContext.cacheDir, "numbered.pdf")
                    try {
                        ExportEngine.addPageNumbers(copy, opts)
                        copy.save(f)
                    } finally {
                        runCatching { copy.close() }
                    }
                    f
                }
            }
        )
    }

    if (showSplit) {
        AlertDialog(
            onDismissRequest = { showSplit = false },
            title = { Text(stringResource(R.string.export_split)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SliderRow(
                        stringResource(R.string.export_split_every) + " " + splitSize.toInt(),
                        splitSize,
                        1f..12f,
                        0,
                        { splitSize = it }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showSplit = false
                    val per = splitSize.toInt().coerceAtLeast(1)
                    runBlock(R.string.export_share) {
                        val files = vm.withDoc { d ->
                            val outDir = File(appContext.cacheDir, "split")
                            outDir.mkdirs()
                            outDir.listFiles()?.forEach { it.delete() }
                            ExportEngine.splitPages(d, outDir, ExportEngine.splitEvery(d, per))
                        } ?: return@runBlock null
                        if (files.isEmpty()) return@runBlock null
                        val zip = File(appContext.cacheDir, "split.zip")
                        ZipOutputStream(zip.outputStream().buffered()).use { zos ->
                            files.forEach { f ->
                                zos.putNextEntry(ZipEntry(f.name))
                                f.inputStream().use { it.copyTo(zos) }
                                zos.closeEntry()
                            }
                        }
                        zip
                    }
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showSplit = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    message?.let { text ->
        AlertDialog(
            onDismissRequest = { message = null },
            title = { Text(stringResource(R.string.error_save)) },
            text = { Text(text) },
            confirmButton = {
                TextButton(onClick = { message = null }) { Text(stringResource(R.string.action_ok)) }
            }
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValue: (Float) -> Unit
) {
    Column {
        Text(label, style = MaterialTheme.typography.bodySmall)
        Slider(value = value, onValueChange = onValue, valueRange = range, steps = steps)
    }
}

@Composable
private fun WatermarkDialog(
    onDismiss: () -> Unit,
    onConfirm: (WatermarkOptions) -> Unit
) {
    var text by remember { mutableStateOf("") }
    var size by remember { mutableStateOf(42f) }
    var opacity by remember { mutableStateOf(0.18f) }
    var tiled by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.export_watermark)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                SliderRow(stringResource(R.string.export_size, size.toInt()), size, 12f..90f, 5) { size = it }
                SliderRow(stringResource(R.string.export_opacity, (opacity * 100).toInt()), opacity, 0.05f..0.6f, 5) { opacity = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = tiled, onCheckedChange = { tiled = it })
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.export_tiled), style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (text.isNotBlank()) {
                        onConfirm(
                            WatermarkOptions(
                                text = text,
                                sizePt = size,
                                opacity = opacity,
                                tiled = tiled
                            )
                        )
                    }
                },
                enabled = text.isNotBlank()
            ) { Text(stringResource(R.string.action_apply)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun NumbersDialog(
    onDismiss: () -> Unit,
    onConfirm: (PageNumberOptions) -> Unit
) {
    var pattern by remember { mutableStateOf("%d / %d") }
    var size by remember { mutableStateOf(9f) }
    var margin by remember { mutableStateOf(24f) }
    var skipFirst by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.export_page_numbers)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = pattern,
                    onValueChange = { pattern = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                SliderRow(stringResource(R.string.export_size, size.toInt()), size, 6f..24f, 6) { size = it }
                SliderRow(stringResource(R.string.export_margin, margin.toInt()), margin, 8f..60f, 5) { margin = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = skipFirst, onCheckedChange = { skipFirst = it })
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.export_skip_first), style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(
                    PageNumberOptions(
                        pattern = pattern,
                        sizePt = size,
                        marginPt = margin,
                        skipFirst = skipFirst
                    )
                )
            }) { Text(stringResource(R.string.action_apply)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

internal fun shareFile(context: android.content.Context, file: File, titleRes: Int) {
    runCatching {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = when (file.extension.lowercase()) {
                "png" -> "image/png"
                "jpg" -> "image/jpeg"
                "txt" -> "text/plain"
                "zip" -> "application/zip"
                else -> "application/pdf"
            }
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, context.getString(titleRes)))
    }
}
