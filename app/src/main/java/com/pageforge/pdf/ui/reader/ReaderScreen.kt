package com.pageforge.pdf.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Comment
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.ViewColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pageforge.pdf.R
import com.pageforge.pdf.core.AnnoType
import com.pageforge.pdf.core.CropInsets
import com.pageforge.pdf.core.Geometry
import com.pageforge.pdf.core.Selection
import com.pageforge.pdf.core.Tool
import com.pageforge.pdf.core.ViewMode

private val PaletteColors = listOf(
    0xFFFFD54F.toInt(),
    0xFF81C784.toInt(),
    0xFF64B5F6.toInt(),
    0xFFF48FB1.toInt(),
    0xFFFF8A65.toInt(),
    0xFFBA68C8.toInt()
)

private enum class Panel { NONE, THUMBS, OUTLINE, SEARCH, ANNOS, CROP }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    vm: ReaderViewModel,
    wide: Boolean,
    onBack: () -> Unit,
    onOpenPages: () -> Unit,
    onOpenExport: () -> Unit,
    onOpenSecurity: () -> Unit,
    onOpenForms: () -> Unit,
    onOpenSign: () -> Unit,
    onSave: () -> Unit
) {
    val state = vm.state
    var panel by remember { mutableStateOf(Panel.NONE) }
    var showPalette by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf(1f) }
    var noteTarget by remember { mutableStateOf<Pair<Int, Offset>?>(null) }
    val view = LocalView.current
    val context = LocalContext.current
    val keepAwake = vm.prefs.keepScreenOn
    DisposableEffect(keepAwake) {
        view.keepScreenOn = keepAwake
        onDispose { view.keepScreenOn = false }
    }

    if (state.loading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val failure = state.error
    if (failure != null && failure != "password") {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(32.dp)
            ) {
                Text(
                    text = stringResource(
                        if (failure == "empty") R.string.library_empty_title else R.string.error_open
                    ),
                    style = MaterialTheme.typography.titleMedium
                )
                TextButton(onClick = onBack, modifier = Modifier.padding(top = 12.dp)) {
                    Text(stringResource(R.string.reader_back))
                }
            }
        }
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = state.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = stringResource(R.string.reader_page_of, state.currentPage + 1, state.pageCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                actions = {
                    IconButton(onClick = { panel = toggle(panel, Panel.SEARCH) }) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.reader_search))
                    }
                    IconButton(onClick = { panel = toggle(panel, Panel.THUMBS) }) {
                        Icon(Icons.Filled.TableChart, contentDescription = stringResource(R.string.reader_thumbnails))
                    }
                    IconButton(onClick = { panel = toggle(panel, Panel.OUTLINE) }) {
                        Icon(Icons.AutoMirrored.Filled.List, contentDescription = stringResource(R.string.reader_outline))
                    }
                    IconButton(onClick = { panel = toggle(panel, Panel.ANNOS) }) {
                        Icon(
                            Icons.Filled.Comment,
                            contentDescription = stringResource(R.string.anno_list)
                        )
                    }
                    Box {
                        IconButton(onClick = { showMore = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.action_more))
                        }
                        DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                            MenuItem(stringResource(R.string.pages_title)) { showMore = false; onOpenPages() }
                            MenuItem(stringResource(R.string.export_title)) { showMore = false; onOpenExport() }
                            MenuItem(stringResource(R.string.security_title)) { showMore = false; onOpenSecurity() }
                            MenuItem(stringResource(R.string.form_title)) { showMore = false; onOpenForms() }
                            MenuItem(stringResource(R.string.sign_title)) { showMore = false; onOpenSign() }
                            HorizontalDivider()
                            MenuItem(stringResource(R.string.export_save)) { showMore = false; onSave() }
                            MenuItem(stringResource(R.string.reader_crop)) { showMore = false; panel = Panel.CROP }
                            MenuItem(stringResource(R.string.pages_rotate_right)) {
                                showMore = false
                                vm.rotate(vm.state.currentPage, 90)
                            }
                            MenuItem(stringResource(R.string.pages_rotate_left)) {
                                showMore = false
                                vm.rotate(vm.state.currentPage, -90)
                            }
                            HorizontalDivider()
                            MenuItem(
                                if (vm.lockedRotation) stringResource(R.string.reader_unlock_rotation)
                                else stringResource(R.string.reader_rotate)
                            ) {
                                showMore = false
                                val target = if (vm.lockedRotation) {
                                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                } else {
                                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LOCKED
                                }
                                (context as? android.app.Activity)?.requestedOrientation = target
                                vm.lockedRotation = !vm.lockedRotation
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            ReaderBottomBar(
                vm = vm,
                showPalette = showPalette,
                onTogglePalette = { showPalette = !showPalette },
                zoom = zoom,
                onZoom = { zoom = it }
            )
        }
    ) { padding ->
        Row(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (wide && (panel == Panel.THUMBS || panel == Panel.OUTLINE || panel == Panel.ANNOS)) {
                Surface(
                    modifier = Modifier.width(280.dp).fillMaxHeight(),
                    tonalElevation = 1.dp
                ) {
                    PanelContent(vm, panel, Modifier.fillMaxSize())
                }
                VerticalDivider()
            }
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                PageHost(vm, zoom, wide, onNote = { page, offset -> noteTarget = page to offset }, modifier = Modifier.fillMaxSize())

                if (!wide && (panel == Panel.THUMBS || panel == Panel.OUTLINE || panel == Panel.ANNOS)) {
                    Surface(
                        modifier = Modifier.fillMaxHeight().width(272.dp),
                        tonalElevation = 3.dp,
                        shadowElevation = 8.dp
                    ) {
                        PanelContent(vm, panel, Modifier.fillMaxSize())
                    }
                }
                if (panel == Panel.SEARCH) {
                    Surface(modifier = Modifier.fillMaxSize(), tonalElevation = 2.dp) {
                        SearchPanel(vm, Modifier.fillMaxSize())
                    }
                }
                if (panel == Panel.CROP) {
                    CropPanel(
                        vm = vm,
                        onClose = { panel = Panel.NONE },
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    )
                }
            }
        }
    }

    noteTarget?.let { (page, offset) ->
        NoteDialog(
            onDismiss = { noteTarget = null },
            onConfirm = { text ->
                noteTarget = null
                vm.addNote(offset.x, offset.y, text, vm.markupColor, page)
            }
        )
    }
}

private fun toggle(current: Panel, target: Panel): Panel =
    if (current == target) Panel.NONE else target

@Composable
private fun MenuItem(label: String, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(label) }, onClick = onClick)
}

@Composable
private fun PageHost(
    vm: ReaderViewModel,
    zoom: Float,
    wide: Boolean,
    onNote: (Int, Offset) -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    Box(modifier = modifier.background(bg), contentAlignment = Alignment.Center) {
        when {
            vm.viewMode == ViewMode.CONTINUOUS -> ContinuousPages(vm, zoom, onNote)
            vm.viewMode == ViewMode.SPREAD && wide -> SpreadPages(vm, zoom, onNote)
            else -> SinglePage(vm, zoom, onNote)
        }
    }
}

@Composable
private fun SpreadPages(vm: ReaderViewModel, zoom: Float, onNote: (Int, Offset) -> Unit) {
    val count = vm.pages.size
    if (count == 0) return
    val pager = rememberPagerState(initialPage = vm.state.currentPage / 2, pageCount = { (count + 1) / 2 })
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.collect { p ->
            val target = (p * 2).coerceAtMost(count - 1)
            if (target != vm.state.currentPage) vm.setPage(target)
        }
    }
    LaunchedEffect(vm.state.currentPage) {
        val target = vm.state.currentPage / 2
        if (pager.currentPage != target) pager.scrollToPage(target)
    }
    HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { spread ->
        val left = spread * 2
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PageSurface(
                vm = vm,
                pageIndex = left,
                zoom = zoom * 0.94f,
                onTap = { offset -> handleTap(vm, left, offset, onNote) },
                onDragStart = { offset -> handleDragStart(vm, left, offset) },
                onDragSelect = { offset -> handleDragSelect(vm, left, offset) },
                onDragEnd = { },
                modifier = Modifier.weight(1f)
            )
            val right = left + 1
            if (right < count) {
                PageSurface(
                    vm = vm,
                    pageIndex = right,
                    zoom = zoom * 0.94f,
                    onTap = { offset -> handleTap(vm, right, offset, onNote) },
                    onDragStart = { offset -> handleDragStart(vm, right, offset) },
                    onDragSelect = { offset -> handleDragSelect(vm, right, offset) },
                    onDragEnd = { },
                    modifier = Modifier.weight(1f)
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SinglePage(vm: ReaderViewModel, zoom: Float, onNote: (Int, Offset) -> Unit) {
    val count = vm.pages.size
    if (count == 0) return
    val pager = rememberPagerState(initialPage = vm.state.currentPage, pageCount = { count })
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.collect { p ->
            if (p != vm.state.currentPage) vm.setPage(p)
        }
    }
    LaunchedEffect(vm.state.currentPage) {
        if (pager.currentPage != vm.state.currentPage) pager.scrollToPage(vm.state.currentPage)
    }
    HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
        Box(
            modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            PageSurface(
                vm = vm,
                pageIndex = page,
                zoom = zoom,
                onTap = { offset -> handleTap(vm, page, offset, onNote) },
                onDragStart = { offset -> handleDragStart(vm, page, offset) },
                onDragSelect = { offset -> handleDragSelect(vm, page, offset) },
                onDragEnd = { }
            )
        }
    }
}

@Composable
private fun ContinuousPages(vm: ReaderViewModel, zoom: Float, onNote: (Int, Offset) -> Unit) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = vm.state.currentPage)
    LaunchedEffect(vm.state.currentPage) {
        if (listState.firstVisibleItemIndex != vm.state.currentPage) {
            listState.scrollToItem(vm.state.currentPage)
        }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 10.dp)
    ) {
        items(vm.pages.size) { page ->
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                PageSurface(
                    vm = vm,
                    pageIndex = page,
                    zoom = zoom,
                    onTap = { offset -> handleTap(vm, page, offset, onNote) },
                    onDragStart = { offset -> handleDragStart(vm, page, offset) },
                    onDragSelect = { offset -> handleDragSelect(vm, page, offset) },
                    onDragEnd = { }
                )
            }
        }
    }
}

private fun handleTap(
    vm: ReaderViewModel,
    page: Int,
    offset: Offset,
    onNote: (Int, Offset) -> Unit = { _, _ -> }
) {
    val info = vm.pages.getOrNull(page) ?: return
    when (vm.tool) {
        Tool.NOTE -> onNote(page, offset)
        Tool.SELECT_TEXT -> {
            val text = vm.pageText(page) ?: return
            val idx = Selection.nearest(text, offset.x, offset.y, info.widthPt, info.heightPt, info.rotation)
            if (idx >= 0) vm.beginSelection(page, idx, extendWord = true)
        }
        Tool.ERASER -> {
            val (ux, uy) = Geometry.displayToPdf(offset.x, offset.y, info.widthPt, info.heightPt, info.rotation)
            vm.eraseAt(ux, uy, 10f, page)
        }
        else -> Unit
    }
}

private fun handleDragStart(vm: ReaderViewModel, page: Int, offset: Offset) {
    if (vm.tool != Tool.SELECT_TEXT) return
    val info = vm.pages.getOrNull(page) ?: return
    val text = vm.pageText(page) ?: return
    val idx = Selection.nearest(text, offset.x, offset.y, info.widthPt, info.heightPt, info.rotation)
    if (idx >= 0) vm.beginSelection(page, idx, extendWord = true)
}

private fun handleDragSelect(vm: ReaderViewModel, page: Int, offset: Offset) {
    if (vm.tool != Tool.SELECT_TEXT) return
    val info = vm.pages.getOrNull(page) ?: return
    val text = vm.pageText(page) ?: return
    val idx = Selection.nearest(text, offset.x, offset.y, info.widthPt, info.heightPt, info.rotation)
    if (idx >= 0) vm.extendSelection(page, idx)
}

@Composable
private fun NoteDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.anno_edit_text)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3
            )
        },
        confirmButton = {
            TextButton(onClick = { if (text.isNotBlank()) onConfirm(text.trim()) }) {
                Text(stringResource(R.string.action_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun ReaderBottomBar(
    vm: ReaderViewModel,
    showPalette: Boolean,
    onTogglePalette: () -> Unit,
    zoom: Float,
    onZoom: (Float) -> Unit
) {
    Surface(tonalElevation = 2.dp) {
        Column {
            val sel = vm.selection
            if (sel != null && !sel.isEmpty) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(onClick = { vm.applyMarkup(AnnoType.HIGHLIGHT, vm.markupColor) }) {
                        Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.anno_highlight))
                    }
                    IconButton(onClick = { vm.applyMarkup(AnnoType.UNDERLINE, vm.markupColor) }) {
                        Icon(Icons.Filled.TextFields, contentDescription = stringResource(R.string.anno_underline))
                    }
                    IconButton(onClick = { vm.applyMarkup(AnnoType.STRIKEOUT, vm.markupColor) }) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.anno_strikeout))
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    IconButton(onClick = { vm.clearSelection() }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_cancel))
                    }
                }
                HorizontalDivider()
            }

            if (showPalette) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.anno_color),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.width(48.dp)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PaletteColors.forEach { c ->
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .background(Color(c), RoundedCornerShape(percent = 50))
                                        .clickable {
                                            vm.markupColor = c
                                            vm.inkColor = c
                                        }
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.anno_width),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.width(48.dp)
                        )
                        Slider(
                            value = vm.inkWidth,
                            onValueChange = { vm.inkWidth = it },
                            valueRange = 0.6f..6f,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                HorizontalDivider()
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                ToolButton(vm, Tool.SELECT_TEXT, Icons.Filled.SelectAll, R.string.action_ok)
                ToolButton(vm, Tool.HIGHLIGHT, Icons.Filled.TextFields, R.string.anno_highlight)
                ToolButton(vm, Tool.INK, Icons.Filled.Brush, R.string.anno_ink)
                ToolButton(vm, Tool.ERASER, Icons.Filled.Delete, R.string.anno_eraser)
                ToolButton(vm, Tool.NOTE, Icons.Filled.Info, R.string.anno_text_note)
                IconButton(onClick = { vm.undo() }, enabled = vm.canUndo) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = stringResource(R.string.action_undo))
                }
                IconButton(onClick = { vm.redo() }, enabled = vm.canRedo) {
                    Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = stringResource(R.string.action_redo))
                }
                IconButton(onClick = onTogglePalette) {
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = stringResource(R.string.anno_color))
                }
                IconButton(onClick = { vm.toggleNight() }) {
                    Icon(
                        imageVector = if (vm.nightMode) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                        contentDescription = stringResource(R.string.reader_night)
                    )
                }
                IconButton(onClick = { vm.cycleMode() }) {
                    Icon(Icons.Filled.ViewColumn, contentDescription = stringResource(R.string.reader_single_page))
                }
                IconButton(onClick = { onZoom(if (zoom >= 2f) 1f else zoom + 0.5f) }) {
                    Icon(Icons.Filled.Crop, contentDescription = stringResource(R.string.reader_crop))
                }
            }
        }
    }
}

@Composable
private fun ToolButton(vm: ReaderViewModel, tool: Tool, icon: ImageVector, label: Int) {
    val active = vm.tool == tool
    IconButton(onClick = { vm.pickTool(tool) }) {
        Icon(
            imageVector = icon,
            contentDescription = stringResource(label),
            tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun ReaderViewModel.cycleMode() {
    setMode(
        when (viewMode) {
            ViewMode.SINGLE -> ViewMode.CONTINUOUS
            ViewMode.CONTINUOUS -> ViewMode.SPREAD
            ViewMode.SPREAD -> ViewMode.SINGLE
        }
    )
}

@Composable
private fun AnnotationPanel(vm: ReaderViewModel, modifier: Modifier = Modifier) {
    val items = vm.annotations
    if (items.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.anno_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(20.dp)
            )
        }
        return
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        item {
            Text(
                text = stringResource(R.string.reader_annotations),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
        items(items.size) { i ->
            val anno = items[i]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { vm.setPage(anno.pageIndex) }
                    .padding(horizontal = 8.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(Color(anno.color), RoundedCornerShape(percent = 50))
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(typeLabel(anno.type)),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = stringResource(R.string.anno_go_to, anno.pageIndex + 1),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { vm.deleteAnnotation(anno) }) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.anno_delete)
                    )
                }
            }
            HorizontalDivider()
        }
    }
}

private fun typeLabel(type: AnnoType): Int = when (type) {
    AnnoType.HIGHLIGHT -> R.string.anno_highlight
    AnnoType.UNDERLINE -> R.string.anno_underline
    AnnoType.STRIKEOUT -> R.string.anno_strikeout
    AnnoType.INK -> R.string.anno_ink
    AnnoType.NOTE -> R.string.anno_text_note
}

@Composable
private fun PanelContent(vm: ReaderViewModel, panel: Panel, modifier: Modifier = Modifier) {
    when (panel) {
        Panel.THUMBS -> ThumbnailPanel(vm, modifier)
        Panel.OUTLINE -> OutlinePanel(vm, modifier)
        Panel.ANNOS -> AnnotationPanel(vm, modifier)
        else -> Box(modifier)
    }
}

@Composable
private fun ThumbnailPanel(vm: ReaderViewModel, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(vm.pages.size) { i ->
            val selected = i == vm.state.currentPage
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth().clickable { vm.setPage(i) }.padding(2.dp)
            ) {
                ThumbCard(vm = vm, index = i, selected = selected)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = vm.pageLabel(i),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun OutlinePanel(vm: ReaderViewModel, modifier: Modifier = Modifier) {
    val flat = remember(vm.outline.size, vm.outline.toList()) {
        vm.outline.flatMap { it.flatten() }
    }
    if (flat.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.reader_search_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }
    LazyColumn(modifier = modifier, contentPadding = PaddingValues(8.dp)) {
        items(flat.size) { i ->
            val pair = flat[i]
            val node = pair.first
            val depth = pair.second
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = node.pageIndex >= 0) { vm.setPage(node.pageIndex) }
                    .padding(start = (10 + depth * 12).dp, top = 9.dp, bottom = 9.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = node.title.ifBlank { "—" },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (node.pageIndex >= 0) {
                    Text(
                        text = (node.pageIndex + 1).toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchPanel(vm: ReaderViewModel, modifier: Modifier = Modifier) {
    var q by remember { mutableStateOf(vm.searchQuery) }
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextField(
                value = q,
                onValueChange = {
                    q = it
                    vm.runSearch(it)
                },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.reader_search_hint)) },
                modifier = Modifier.weight(1f)
            )
            if (vm.searchRunning) {
                CircularProgressIndicator(
                    modifier = Modifier.padding(start = 10.dp).size(22.dp),
                    strokeWidth = 2.dp
                )
            }
        }
        Text(
            text = stringResource(R.string.reader_search_count, vm.searchHits.size),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, bottom = 6.dp)
        )
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(vm.searchHits.size) { i ->
                val hit = vm.searchHits[i]
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { vm.goToHit(hit) }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = hit.snippet.ifBlank { "—" },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = (hit.pageIndex + 1).toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun CropPanel(vm: ReaderViewModel, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val step = 14f
    Surface(modifier = modifier, tonalElevation = 6.dp) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.reader_crop), style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { vm.applyCrop(vm.crop.copy(left = (vm.crop.left + step).coerceAtMost(160f))) }) {
                    Text("L+")
                }
                TextButton(onClick = { vm.applyCrop(vm.crop.copy(right = (vm.crop.right + step).coerceAtMost(160f))) }) {
                    Text("R+")
                }
                TextButton(onClick = { vm.applyCrop(vm.crop.copy(top = (vm.crop.top + step).coerceAtMost(160f))) }) {
                    Text("T+")
                }
                TextButton(onClick = { vm.applyCrop(vm.crop.copy(bottom = (vm.crop.bottom + step).coerceAtMost(160f))) }) {
                    Text("B+")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { vm.applyCrop(CropInsets.NONE) }) {
                    Text(stringResource(R.string.action_reset))
                }
                TextButton(onClick = onClose) {
                    Text(stringResource(R.string.action_done))
                }
            }
        }
    }
}
