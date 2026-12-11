package com.pageforge.pdf.ui.reader

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pageforge.pdf.core.AnnoInfo
import com.pageforge.pdf.core.AnnotateEngine
import com.pageforge.pdf.core.CropInsets
import com.pageforge.pdf.core.Geometry
import com.pageforge.pdf.core.OutlineNode
import com.pageforge.pdf.core.PageInfo
import com.pageforge.pdf.core.PageText
import com.pageforge.pdf.core.PdfEngine
import com.pageforge.pdf.core.SearchHit
import com.pageforge.pdf.core.Selection
import com.pageforge.pdf.core.TextSelection
import com.pageforge.pdf.core.Tool
import com.pageforge.pdf.core.ViewMode
import com.pageforge.pdf.data.Prefs
import com.pageforge.pdf.data.UriFiles
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ReaderUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val pageCount: Int = 0,
    val currentPage: Int = 0,
    val title: String = ""
)

class ReaderViewModel(app: Application) : AndroidViewModel(app) {

    val prefs = Prefs(app)

    var doc: PDDocument? = null
        private set
    private var renderer: com.tom_roush.pdfbox.rendering.PDFRenderer? = null

    var state by mutableStateOf(ReaderUiState())
        private set

    val pages = mutableStateListOf<PageInfo>()
    val annotations = mutableStateListOf<AnnoInfo>()
    val outline = mutableStateListOf<OutlineNode>()

    var tool by mutableStateOf(Tool.NONE)
    var viewMode by mutableStateOf(
        runCatching { ViewMode.valueOf(prefs.viewMode) }.getOrDefault(ViewMode.SINGLE)
    )
    var nightMode by mutableStateOf(prefs.nightInvert)
    var crop by mutableStateOf(CropInsets.NONE)

    var markupColor by mutableStateOf(0xFFFFD54F.toInt())
    var inkColor by mutableStateOf(0xFF1F4B43.toInt())
    var inkWidth by mutableStateOf(1.6f)

    var lockedRotation by mutableStateOf(false)

    var selection by mutableStateOf<TextSelection?>(null)
        private set
    private var pageTexts = HashMap<Int, PageText>()
    private var anchorIndex = -1

    var searchQuery by mutableStateOf("")
    var searchHits by mutableStateOf<List<SearchHit>>(emptyList())
    var searchRunning by mutableStateOf(false)

    var pendingUri: Uri? = null
        private set
    var dirty by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)

    /**
     * PDDocument and PDFRenderer are not thread-safe: page rendering, text
     * extraction and mutation all have to go through this monitor. Cached
     * bitmaps are guarded by the same lock because entries are evicted from
     * whichever thread happens to render.
     */
    private val docLock = Any()

    private val bitmapBudget: Long =
        (Runtime.getRuntime().maxMemory() / 5).coerceIn(24L shl 20, 160L shl 20)

    // Bitmaps are never recycled by hand — Compose may still be drawing one
    // while an eviction happens, and drawing a recycled bitmap throws. The
    // cache is bounded by bytes because a page at high zoom is tens of MB.
    private var cacheBytes = 0L

    private val bitmapCache = object : LinkedHashMap<Long, Bitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Bitmap>?): Boolean {
            val over = size > 1 && cacheBytes > bitmapBudget
            if (over) cacheBytes -= eldest?.value?.allocationByteCount?.toLong() ?: 0L
            return over
        }
    }

    private fun remember(key: Long, bmp: Bitmap) {
        bitmapCache[key] = bmp
        cacheBytes += bmp.allocationByteCount.toLong()
    }

    private fun clearCache() {
        bitmapCache.clear()
        cacheBytes = 0L
    }

    private fun cacheKey(page: Int, widthPx: Int, night: Boolean, cropHash: Int): Long =
        (page.toLong() shl 40) or (widthPx.toLong() shl 16) or
            (cropHash.toLong() shl 1) or (if (night) 1L else 0L)

    private val undoStack = ArrayDeque<ByteArray>()
    private val redoStack = ArrayDeque<ByteArray>()
    private val snapshotBudget = 24L shl 20

    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    private fun snapshotLocked(): ByteArray? {
        val d = doc ?: return null
        return runCatching {
            val out = java.io.ByteArrayOutputStream()
            d.save(out)
            val bytes = out.toByteArray()
            if (bytes.size > snapshotBudget) null else bytes
        }.getOrNull()
    }

    /**
     * Captured before every mutation so undo can step back to the previous
     * document state. Documents larger than the budget simply do not get an
     * undo entry instead of blowing up memory.
     */
    private fun rememberUndoLocked(): Boolean {
        val bytes = snapshotLocked() ?: return false
        undoStack.addLast(bytes)
        while (undoStack.size > 6) undoStack.removeFirst()
        redoStack.clear()
        canUndo = undoStack.isNotEmpty()
        canRedo = false
        return true
    }

    private fun restoreLocked(bytes: ByteArray): Boolean {
        val cache = File(getApplication<Application>().cacheDir, "undo.pdf")
        val written = runCatching {
            cache.outputStream().use { it.write(bytes) }
            true
        }.getOrDefault(false)
        if (!written) return false
        val fresh = runCatching { PdfEngine.load(cache, null) }.getOrNull() ?: return false
        clearCache()
        runCatching { doc?.close() }
        doc = fresh
        renderer = PdfEngine.renderer(fresh)
        val infos = runCatching { PdfEngine.pageInfos(fresh) }.getOrDefault(emptyList())
        pages.clear()
        pages.addAll(infos)
        pageTexts.clear()
        selection = null
        annotations.clear()
        annotations.addAll(runCatching { AnnotateEngine.list(fresh) }.getOrDefault(emptyList()))
        state = state.copy(
            pageCount = infos.size,
            currentPage = state.currentPage.coerceIn(0, (infos.size - 1).coerceAtLeast(0))
        )
        return true
    }

    fun undo(): Boolean = synchronized(docLock) {
        val bytes = undoStack.removeLastOrNull() ?: return false
        val current = snapshotLocked()
        if (!restoreLocked(bytes)) {
            undoStack.addLast(bytes)
            return false
        }
        if (current != null) {
            redoStack.addLast(current)
            while (redoStack.size > 6) redoStack.removeFirst()
        }
        dirty = true
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
        true
    }

    fun redo(): Boolean = synchronized(docLock) {
        val bytes = redoStack.removeLastOrNull() ?: return false
        val current = snapshotLocked()
        if (!restoreLocked(bytes)) {
            redoStack.addLast(bytes)
            return false
        }
        if (current != null) {
            undoStack.addLast(current)
            while (undoStack.size > 6) undoStack.removeFirst()
        }
        dirty = true
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
        true
    }

    /** Runs [block] against the live document under the lock; null if it throws. */
    suspend fun <T> withDoc(block: (com.tom_roush.pdfbox.pdmodel.PDDocument) -> T): T? =
        withContext(Dispatchers.IO) {
            synchronized(docLock) {
                val d = doc ?: return@withContext null
                runCatching { block(d) }.getOrNull()
            }
        }

    /**
     * A detached copy of the document for destructive exports (watermark, page
     * numbers, flatten). The editing session stays untouched.
     */
    suspend fun copyForExport(): com.tom_roush.pdfbox.pdmodel.PDDocument? = withContext(Dispatchers.IO) {
        synchronized(docLock) {
            val d = doc ?: return@withContext null
            runCatching {
                val tmp = File(getApplication<Application>().cacheDir, "export_copy.pdf")
                d.save(tmp)
                PdfEngine.load(tmp, null)
            }.getOrNull()
        }
    }

    /**
     * Applies [block] to a detached copy and writes it to [uri], so protection
     * changes never leave the open session in a state the renderer refuses.
     */
    suspend fun saveCopyTo(
        uri: Uri,
        block: (com.tom_roush.pdfbox.pdmodel.PDDocument) -> Unit
    ): Boolean {
        val copy = copyForExport() ?: return false
        return withContext(Dispatchers.IO) {
            runCatching {
                try {
                    block(copy)
                    val ctx = getApplication<Application>()
                    ctx.contentResolver.openOutputStream(uri)?.use { out ->
                        copy.save(out)
                        out.flush()
                    } ?: error("no stream")
                    true
                } finally {
                    runCatching { copy.close() }
                }
            }.getOrDefault(false)
        }
    }

    fun markDirty() {
        dirty = true
    }

    /** Structural edit (move, delete, duplicate, import); refreshes on success. */
    suspend fun editPages(
        newCurrent: Int = state.currentPage,
        block: (com.tom_roush.pdfbox.pdmodel.PDDocument) -> Unit
    ): Boolean {
        val ok = withDoc { d ->
            rememberUndoLocked()
            block(d)
            true
        } == true
        if (ok) {
            dirty = true
            clearCache()
            refreshPages(newCurrent)
        }
        return ok
    }

    /** Runs [block] on the IO dispatcher while holding the document lock. */
    private suspend fun <T> onDoc(block: () -> T): T = withContext(Dispatchers.IO) {
        synchronized(docLock) { block() }
    }

    fun open(uri: Uri, password: String? = null) {
        state = state.copy(loading = true, error = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val context = getApplication<Application>()
                    val cached = File(context.cacheDir, "open.pdf")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        cached.outputStream().use { out -> input.copyTo(out) }
                    } ?: error("cannot read")
                    val d = PdfEngine.load(cached, password)
                    Triple(d, PdfEngine.pageInfos(d), UriFiles.displayName(context, uri))
                }
            }
            result.onSuccess { (d, infos, name) ->
                synchronized(docLock) {
                clearCache()
                runCatching { doc?.close() }
                doc = d
                renderer = PdfEngine.renderer(d)
                pages.clear()
                pages.addAll(infos)
                pendingUri = uri
                val last = prefs.lastPageFor(uri).coerceIn(0, (infos.size - 1).coerceAtLeast(0))
                annotations.clear()
                annotations.addAll(runCatching { AnnotateEngine.list(d) }.getOrDefault(emptyList()))
                outline.clear()
                outline.addAll(runCatching { PdfEngine.outline(d) }.getOrDefault(emptyList()))
                state = ReaderUiState(
                    loading = false,
                    error = null,
                    pageCount = infos.size,
                    currentPage = last,
                    title = name
                )
                dirty = false
                if (infos.isEmpty()) state = state.copy(error = "empty")
                }
            }.onFailure { e ->
                state = state.copy(
                    loading = false,
                    error = if (e is com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException) {
                        "password"
                    } else {
                        e.message ?: e.javaClass.simpleName
                    }
                )
            }
        }
    }

    fun renderPage(pageIndex: Int, widthPx: Int): Bitmap? {
        val key = cacheKey(pageIndex, widthPx, nightMode, crop.hashCode())
        synchronized(docLock) {
            bitmapCache[key]?.let { return it }
            val r = renderer ?: return null
            if (pageIndex !in pages.indices) return null
            val info = pages[pageIndex]
            val bmp = runCatching {
                val safeWidth = widthPx.coerceAtMost(2600)
                var b = PdfEngine.renderPage(r, pageIndex, safeWidth, info)
                val (dw, dh) = PdfEngine.displaySize(info)
                if (dw > 0f && dh > 0f) {
                    val scale = safeWidth / dw
                    val cl = (crop.left * scale).toInt().coerceIn(0, b.width - 1)
                    val ct = (crop.top * scale).toInt().coerceIn(0, b.height - 1)
                    val cr = (crop.right * scale).toInt().coerceIn(0, b.width - cl - 1)
                    val cb = (crop.bottom * scale).toInt().coerceIn(0, b.height - ct - 1)
                    val w = b.width - cl - cr
                    val h = b.height - ct - cb
                    if ((cl > 0 || ct > 0 || cr > 0 || cb > 0) && w > 0 && h > 0) {
                        b = Bitmap.createBitmap(b, cl, ct, w, h)
                    }
                }
                if (nightMode) invert(b) else b
            }.getOrNull() ?: return null
            remember(key, bmp)
            return bmp
        }
    }

    /** Small page preview for the thumbnail strips; shares the document lock. */
    fun renderThumb(index: Int, widthPx: Int = 300): Bitmap? = synchronized(docLock) {
        val r = renderer ?: return null
        if (index !in pages.indices) return null
        runCatching { PdfEngine.renderThumbnail(r, index, widthPx) }.getOrNull()
    }

    private fun invert(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        val paint = android.graphics.Paint()
        val matrix = android.graphics.ColorMatrix().apply { set(floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f
        )) }
        paint.colorFilter = android.graphics.ColorMatrixColorFilter(matrix)
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    fun pageText(pageIndex: Int): PageText? {
        pageTexts[pageIndex]?.let { return it }
        synchronized(docLock) {
            val d = doc ?: return null
            val t = runCatching { PdfEngine.extractPageText(d, pageIndex) }.getOrNull() ?: return null
            pageTexts[pageIndex] = t
            return t
        }
    }

    fun invalidateText(pageIndex: Int? = null) {
        if (pageIndex == null) pageTexts.clear() else pageTexts.remove(pageIndex)
    }

    fun setPage(index: Int) {
        val clamped = index.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        if (clamped != state.currentPage) {
            state = state.copy(currentPage = clamped)
            clearSelection()
        }
        pendingUri?.let { prefs.savePosition(it, clamped) }
    }

    fun pickTool(t: Tool) {
        tool = if (tool == t) Tool.NONE else t
        if (tool != Tool.SELECT_TEXT) clearSelection()
    }

    fun setMode(m: ViewMode) {
        viewMode = m
        prefs.viewMode = m.name
    }

    fun toggleNight(): Boolean {
        nightMode = !nightMode
        prefs.nightInvert = nightMode
        clearCache()
        return nightMode
    }

    fun applyCrop(c: CropInsets) {
        crop = c
        clearCache()
    }

    fun beginSelection(pageIndex: Int, index: Int, extendWord: Boolean = false) {
        val text = pageText(pageIndex) ?: return
        anchorIndex = if (extendWord) {
            val (s, e) = Selection.wordAt(text, index)
            selection = Selection.build(text, s, e)
            s
        } else {
            index
        }
        if (!extendWord) {
            selection = Selection.build(text, index, index)
        }
    }

    fun extendSelection(pageIndex: Int, index: Int) {
        if (anchorIndex < 0) return
        val text = pageText(pageIndex) ?: return
        selection = Selection.build(text, anchorIndex, index)
    }

    fun clearSelection() {
        selection = null
        anchorIndex = -1
    }

    fun applyMarkup(type: com.pageforge.pdf.core.AnnoType, color: Int): Boolean {
        val sel = selection ?: return false
        val d = doc ?: return false
        if (sel.isEmpty) return false
        val ok = synchronized(docLock) {
            runCatching {
                rememberUndoLocked()
                AnnotateEngine.addTextMarkup(d, sel.pageIndex, type, sel.quads, color)
            }.getOrDefault(false)
        }
        if (ok) {
            dirty = true
            refreshAnnotations()
            clearSelection()
        }
        return ok
    }

    fun addInk(
        strokes: List<com.pageforge.pdf.core.SignatureStroke>,
        pageIndex: Int = state.currentPage
    ): Boolean {
        val d = doc ?: return false
        val page = pageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        val ok = synchronized(docLock) {
            runCatching {
                rememberUndoLocked()
                AnnotateEngine.addInk(d, page, strokes, pages.getOrNull(page)?.rotation ?: 0)
            }.getOrDefault(false)
        }
        if (ok) {
            dirty = true
            refreshAnnotations()
        }
        return ok
    }

    fun addNote(
        xPt: Float,
        yPt: Float,
        text: String,
        color: Int,
        pageIndex: Int = state.currentPage
    ): Boolean {
        val d = doc ?: return false
        val page = pageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        val ok = synchronized(docLock) {
            runCatching {
                rememberUndoLocked()
                AnnotateEngine.addNote(d, page, xPt, yPt, text, color)
            }.getOrDefault(false)
        }
        if (ok) {
            dirty = true
            refreshAnnotations()
        }
        return ok
    }

    fun eraseAt(
        xp: Float,
        yp: Float,
        tolerancePt: Float,
        pageIndex: Int = state.currentPage
    ): AnnoInfo? {
        val page = pageIndex
        val hit = annotations.firstOrNull { a ->
            a.pageIndex == page && AnnotateEngine.inkHits(
                android.graphics.RectF(xp, yp, xp, yp), a.rect, tolerancePt
            )
        } ?: return null
        val d = doc ?: return null
        val removed = synchronized(docLock) {
            runCatching {
                rememberUndoLocked()
                AnnotateEngine.remove(d, listOf(hit)) > 0
            }.getOrDefault(false)
        }
        if (removed) {
            dirty = true
            refreshAnnotations()
            return hit
        }
        return null
    }

    fun deleteAnnotation(info: AnnoInfo): Boolean {
        val d = doc ?: return false
        val ok = synchronized(docLock) {
            runCatching {
                rememberUndoLocked()
                AnnotateEngine.remove(d, listOf(info)) > 0
            }.getOrDefault(false)
        }
        if (ok) {
            dirty = true
            refreshAnnotations()
        }
        return ok
    }

    fun refreshAnnotations() {
        synchronized(docLock) {
            val d = doc ?: return
            annotations.clear()
            annotations.addAll(runCatching { AnnotateEngine.list(d) }.getOrDefault(emptyList()))
        }
    }

    fun refreshPages(newCurrent: Int = state.currentPage) {
        synchronized(docLock) {
        val d = doc ?: return
        pages.clear()
        pages.addAll(PdfEngine.pageInfos(d))
        annotations.clear()
        annotations.addAll(runCatching { AnnotateEngine.list(d) }.getOrDefault(emptyList()))
        outline.clear()
        outline.addAll(runCatching { PdfEngine.outline(d) }.getOrDefault(emptyList()))
        pageTexts.clear()
        clearCache()
        state = state.copy(
            pageCount = pages.size,
            currentPage = newCurrent.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        )
        }
    }

    fun rotate(pageIndex: Int, delta: Int) {
        synchronized(docLock) {
            val d = doc ?: return
            runCatching { PdfEngine.rotatePage(d, pageIndex, delta) }
        }
        dirty = true
        clearCache()
        refreshPages()
        invalidateText()
    }

    fun runSearch(query: String) {
        searchQuery = query
        val d = doc ?: return
        if (query.isBlank()) {
            searchHits = emptyList()
            return
        }
        searchRunning = true
        viewModelScope.launch {
            val hits = onDoc {
                runCatching { PdfEngine.searchAll(d, query) }.getOrDefault(emptyList())
            }
            searchHits = hits
            searchRunning = false
        }
    }

    fun goToHit(hit: SearchHit) {
        setPage(hit.pageIndex)
    }

    fun saveTo(uri: Uri, onDone: (Boolean) -> Unit) {
        val d = doc ?: return onDone(false)
        busy = true
        viewModelScope.launch {
            val ok = onDoc {
                runCatching {
                    val ctx = getApplication<Application>()
                    ctx.contentResolver.openOutputStream(uri)?.use { out ->
                        d.save(out)
                        out.flush()
                    } ?: error("no stream")
                    true
                }.getOrDefault(false)
            }
            busy = false
            if (ok) dirty = false
            onDone(ok)
        }
    }

    fun saveToCache(): File? {
        synchronized(docLock) {
            val d = doc ?: return null
            return runCatching {
                val f = File(getApplication<Application>().cacheDir, "export.pdf")
                d.save(f)
                f
            }.getOrNull()
        }
    }

    fun closeQuietly() {
        synchronized(docLock) {
            clearCache()
            runCatching { doc?.close() }
            doc = null
            renderer = null
            pageTexts.clear()
        }
    }

    override fun onCleared() {
        closeQuietly()
        super.onCleared()
    }

    fun displayWidthOf(info: PageInfo): Float = Geometry.displaySize(info.widthPt, info.heightPt, info.rotation).first

    fun pageLabel(index: Int): String = pages.getOrNull(index)?.label ?: (index + 1).toString()
}
