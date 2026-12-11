package com.pageforge.pdf.ui.pages

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pageforge.pdf.R
import com.pageforge.pdf.core.ExportEngine
import com.pageforge.pdf.core.PdfEngine
import com.pageforge.pdf.ui.reader.ReaderViewModel
import com.pageforge.pdf.ui.export.shareFile
import com.pageforge.pdf.ui.reader.ThumbCard
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PagesScreen(
    vm: ReaderViewModel,
    wide: Boolean,
    onDone: () -> Unit
) {
    val selected = remember { mutableStateListOf<Int>() }
    var confirmDelete by remember { mutableStateOf(false) }
    var showMove by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var extracting by remember { mutableStateOf(false) }
    val appContext = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (vm.doc == null) return@rememberLauncherForActivityResult
        importing = true
        scope.launch {
            val at = vm.state.currentPage + 1
            val added = vm.editPages(at.coerceAtMost(vm.pages.size)) { doc ->
                val temp = File(appContext.cacheDir, "import.pdf")
                try {
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        temp.outputStream().use { out -> input.copyTo(out) }
                    } ?: return@editPages
                    PDDocument.load(temp).use { source ->
                        PdfEngine.importPagesFrom(doc, source, (0 until source.numberOfPages).toList(), at)
                    }
                } finally {
                    temp.delete()
                }
            }
            importing = false
            if (!added) message = appContext.getString(R.string.error_open)
        }
    }

    fun extractSelected() {
        val picks = selected.sorted().toList()
        if (picks.isEmpty()) return
        extracting = true
        scope.launch {
            val file = vm.withDoc { doc ->
                val outDir = File(appContext.cacheDir, "extract").apply { mkdirs() }
                ExportEngine.splitPages(doc, outDir, listOf(picks.first()..picks.last()), "extract")
            }?.firstOrNull()
            if (file != null) {
                shareFile(appContext, file, R.string.pages_extract)
                message = appContext.getString(R.string.export_extract_done, 1)
            } else {
                message = appContext.getString(R.string.error_save)
            }
            extracting = false
            selected.clear()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (selected.isEmpty()) stringResource(R.string.pages_title)
                        else stringResource(R.string.pages_selected, selected.size)
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                actions = {
                    if (selected.isNotEmpty()) {
                        IconButton(onClick = { showMove = true }) {
                            Icon(Icons.Filled.SwapVert, contentDescription = stringResource(R.string.pages_move))
                        }
                        IconButton(onClick = { selected.clear() }) {
                            Icon(Icons.AutoMirrored.Filled.List, contentDescription = stringResource(R.string.action_cancel))
                        }
                        IconButton(
                            onClick = { extractSelected() },
                            enabled = selected.isNotEmpty() && !extracting
                        ) {
                            Icon(Icons.Filled.FileDownload, contentDescription = stringResource(R.string.pages_extract))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            Surface(tonalElevation = 2.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    ActionButton(Icons.AutoMirrored.Filled.RotateLeft, R.string.pages_rotate_left, selected.isNotEmpty()) {
                        val picks = selected.toList()
                        selected.clear()
                        scope.launch {
                            vm.editPages(block = { doc ->
                                picks.forEach { PdfEngine.rotatePage(doc, it, -90) }
                            })
                        }
                    }
                    ActionButton(Icons.AutoMirrored.Filled.RotateRight, R.string.pages_rotate_right, selected.isNotEmpty()) {
                        val picks = selected.toList()
                        selected.clear()
                        scope.launch {
                            vm.editPages(block = { doc ->
                                picks.forEach { PdfEngine.rotatePage(doc, it, 90) }
                            })
                        }
                    }
                    ActionButton(Icons.Filled.ContentCopy, R.string.pages_duplicate, selected.isNotEmpty()) {
                        val picks = selected.toList()
                        selected.clear()
                        scope.launch { vm.editPages(block = { PdfEngine.duplicatePages(it, picks) }) }
                    }
                    ActionButton(Icons.Filled.Delete, R.string.pages_delete, selected.isNotEmpty()) {
                        confirmDelete = true
                    }
                    ActionButton(Icons.Filled.Add, R.string.pages_insert_blank, selected.isNotEmpty()) {
                        val at = selected.max()
                        selected.clear()
                        scope.launch { vm.editPages(block = { PdfEngine.insertBlank(it, at) }) }
                    }
                    ActionButton(Icons.Filled.FileOpen, R.string.pages_import, !importing) {
                        runCatching { importLauncher.launch(arrayOf("application/pdf")) }
                    }
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (wide) 5 else 3),
                contentPadding = PaddingValues(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(vm.pages.size) { i ->
                    val isSel = selected.contains(i)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.combinedClickable(
                            onClick = { if (selected.isNotEmpty()) toggle(selected, i) else selected.add(i) },
                            onLongClick = { toggle(selected, i) }
                        )
                    ) {
                        Box {
                            ThumbCard(vm = vm, index = i, selected = isSel, widthFraction = 1f)
                            if (isSel) {
                                Icon(
                                    Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.align(Alignment.TopEnd).size(18.dp)
                                )
                            }
                        }
                        Text(
                            text = (i + 1).toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSel) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showMove) {
        MoveDialog(
            onDismiss = { showMove = false },
            onConfirm = { to ->
                showMove = false
                val picks = selected.toList()
                selected.clear()
                scope.launch { vm.editPages(block = { PdfEngine.movePages(it, picks, to) }) }
            }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.pages_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    val picks = selected.toList()
                    selected.clear()
                    val target = (vm.state.currentPage).coerceAtMost((vm.pages.size - picks.size - 1).coerceAtLeast(0))
                    scope.launch {
                        vm.editPages(target, block = { PdfEngine.deletePages(it, picks) })
                    }
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    message?.let { text ->
        AlertDialog(
            onDismissRequest = { message = null },
            title = { Text(stringResource(R.string.error_open)) },
            text = { Text(text) },
            confirmButton = {
                TextButton(onClick = { message = null }) { Text(stringResource(R.string.action_ok)) }
            }
        )
    }
}

private fun toggle(list: SnapshotStateList<Int>, index: Int) {
    if (list.contains(index)) list.remove(index) else list.add(index)
}

@Composable
private fun ActionButton(icon: ImageVector, label: Int, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(
            imageVector = icon,
            contentDescription = stringResource(label),
            tint = if (enabled) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
        )
    }
}

@Composable
private fun MoveDialog(onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    var text by remember { mutableStateOf("1") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pages_move)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.filter { c -> c.isDigit() } },
                singleLine = true
            )
        },
        confirmButton = {
            TextButton(onClick = {
                val v = text.toIntOrNull() ?: 1
                onConfirm((v - 1).coerceAtLeast(0))
            }) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
