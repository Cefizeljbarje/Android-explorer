package com.androidexplorer.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.TextSnippet
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.androidexplorer.doc.PdfDoc
import com.androidexplorer.doc.PdfHit
import com.androidexplorer.doc.PdfPageSize
import com.androidexplorer.doc.PdfPasswordException
import com.androidexplorer.doc.PdfTools
import com.androidexplorer.fs.VFile
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.ui.PasswordDialog
import com.androidexplorer.util.FileOpener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Zapiranje dokumenta mora preživeti izhod iz zaslona. */
private val closeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * Položaj in povečava. Strani so zložene navpično; pri povečavi 1 je stran široka kot zaslon.
 * Odmiki so v pikah povečane vsebine.
 */
internal class PdfViewState(val pages: List<PdfPageSize>, private val gap: Float) {
    var zoom by mutableFloatStateOf(1f); private set
    var x by mutableFloatStateOf(0f); private set
    var y by mutableFloatStateOf(0f); private set
    var size by mutableStateOf(IntSize.Zero); private set
    private var tops by mutableStateOf(FloatArray(0))
    private var total = 0f

    fun pageHeight(i: Int) = size.width * pages[i].height.toFloat() / pages[i].width
    fun pageTop(i: Int) = tops[i]

    fun resize(s: IntSize) {
        if (s == size || s.width == 0 || s.height == 0) return
        val anchor = if (tops.isEmpty()) 0 else firstVisible()
        val rel = if (tops.isEmpty()) 0f else (y / zoom - tops[anchor]) / pageHeight(anchor)
        size = s
        val t = FloatArray(pages.size)
        var acc = 0f
        for (i in pages.indices) { t[i] = acc; acc += pageHeight(i) + gap }
        tops = t
        total = acc - gap
        move(x, (t[anchor] + rel * pageHeight(anchor)) * zoom)
    }

    private fun move(nx: Float, ny: Float) {
        x = nx.coerceIn(0f, max(0f, size.width * (zoom - 1)))
        val content = total * zoom
        // Kratek dokument je na sredini zaslona.
        y = if (content <= size.height) -(size.height - content) / 2 else ny.coerceIn(0f, content - size.height)
    }

    fun panBy(d: Offset) = move(x - d.x, y - d.y)

    fun zoomBy(factor: Float, focus: Offset) {
        val z = (zoom * factor).coerceIn(1f, MAX_ZOOM)
        val f = z / zoom
        zoom = z
        move((x + focus.x) * f - focus.x, (y + focus.y) * f - focus.y)
    }

    fun goTo(page: Int) { if (tops.isNotEmpty()) move(x, tops[page.coerceIn(pages.indices)] * zoom) }

    /** Zadetek premakne približno na sredino zaslona. */
    fun reveal(page: Int, r: FloatArray) {
        if (tops.isEmpty()) return
        val s = size.width.toFloat() / pages[page].width * zoom
        move((r[0] + r[2]) / 2 * s - size.width / 2f, tops[page] * zoom + r[1] * s - size.height / 3f)
    }

    private fun pageAt(cy: Float): Int {
        val i = tops.binarySearch(cy)
        return (if (i >= 0) i else -i - 2).coerceIn(pages.indices)
    }
    private fun firstVisible() = pageAt(y / zoom)
    fun visible(): IntRange = if (tops.isEmpty()) IntRange.EMPTY else firstVisible()..pageAt((y + size.height) / zoom)
    /** Stran, ki zaseda sredino zaslona. */
    fun current(): Int = if (tops.isEmpty()) 0 else pageAt((y + size.height / 2f) / zoom)

    companion object { const val MAX_ZOOM = 12f }
}

/** Ostro izrisan izrez strani; [rect] je v koordinatah strani pri povečavi 1. */
private class Patch(val image: ImageBitmap, val rect: Rect)

private val invert = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
    -1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)))

@Composable
fun PdfScreen(vm: MainViewModel, file: VFile, local: File) {
    val ctx = LocalContext.current
    var doc by remember { mutableStateOf<PdfDoc?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var askPassword by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(local, password) {
        error = null
        try {
            doc = PdfDoc.open(ctx, local, password)
        } catch (e: CancellationException) {
            throw e
        } catch (e: PdfPasswordException) {
            wrong = e.wrong; askPassword = true
        } catch (e: Throwable) {
            error = e.message ?: e.javaClass.simpleName
        }
    }
    DisposableEffect(doc) { val d = doc; onDispose { d?.let { closeScope.launch { it.close() } } } }

    val d = doc
    if (d != null) PdfViewer(vm, file, local, d) else PdfFrame(vm, file) {
        when {
            error != null -> Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(error!!, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { vm.openFile(file, forceExternal = true) }) { Text("Odpri z drugo aplikacijo") }
            }
            !askPassword -> CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }
    if (askPassword) PasswordDialog(wrong, "Dokument je zaščiten", onDismiss = { vm.closeOverlay() }) { pw ->
        askPassword = false
        // Isto geslo mora sprožiti nov poskus.
        password = if (pw == password) String(pw.toCharArray()) else pw
        if (wrong && doc == null) error = null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PdfFrame(vm: MainViewModel, file: VFile, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    BackHandler { vm.closeOverlay() }
    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { vm.closeOverlay() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Nazaj") } },
            title = { Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        )
    }) { pad -> Box(Modifier.padding(pad).fillMaxSize(), content = content) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PdfViewer(vm: MainViewModel, file: VFile, local: File, doc: PdfDoc) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val prefs = remember { ctx.getSharedPreferences("pdf", Context.MODE_PRIVATE) }
    val view = remember(doc) { PdfViewState(doc.pages, with(density) { 8.dp.toPx() }) }
    var chrome by remember { mutableStateOf(true) }
    var night by remember { mutableStateOf(prefs.getBoolean("night", false)) }
    var menu by remember { mutableStateOf(false) }
    var goTo by remember { mutableStateOf(false) }
    var extract by remember { mutableStateOf(false) }
    var textPage by remember { mutableStateOf<Int?>(null) }
    // Iskanje
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val hits = remember { mutableStateListOf<PdfHit>() }
    var hit by remember { mutableIntStateOf(-1) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var searchNote by remember { mutableStateOf("") }

    fun closeSearch() { searchJob?.cancel(); searching = false; hits.clear(); hit = -1; progress = null; searchNote = "" }
    fun show(i: Int) { hit = i; hits.getOrNull(i)?.let { view.reveal(it.page, it.rects[0]) } }
    fun search() {
        searchJob?.cancel(); hits.clear(); hit = -1; searchNote = ""
        if (query.isBlank()) return
        val from = view.current()
        searchJob = scope.launch {
            progress = 0f
            try {
                doc.search(query) { page, found ->
                    hits += found
                    progress = (page + 1f) / doc.pages.size
                    // Prvi zadetek od trenutne strani naprej.
                    if (hit < 0 && found.isNotEmpty() && page >= from) show(hits.size - found.size)
                }
                if (hit < 0 && hits.isNotEmpty()) show(0)
                if (hits.isEmpty()) searchNote = "Ni zadetkov"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                searchNote = "Iskanje ni mogoče: ${e.message}"
            }
            progress = null
        }
    }

    // Zapomni si zadnjo stran dokumenta.
    val key = "p:" + file.key
    DisposableEffect(doc) { onDispose { prefs.edit().putInt(key, view.current()).apply() } }
    LaunchedEffect(doc, view.size != IntSize.Zero) { if (view.size != IntSize.Zero && view.y <= 0f) view.goTo(prefs.getInt(key, 0)) }

    BackHandler { if (searching) closeSearch() else vm.closeOverlay() }

    Scaffold(
        topBar = {
            if (chrome || searching) Column {
                if (searching) TopAppBar(
                    navigationIcon = { IconButton(onClick = ::closeSearch) { Icon(Icons.Filled.Close, "Zapri iskanje") } },
                    title = {
                        OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text("Išči v dokumentu") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search() }),
                            modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyLarge)
                    },
                    actions = {
                        if (hits.isEmpty()) IconButton(onClick = ::search) { Icon(Icons.Filled.Search, "Išči") }
                        else {
                            Text("${hit + 1}/${hits.size}", style = MaterialTheme.typography.labelMedium)
                            IconButton(onClick = { show((hit - 1).mod(hits.size)) }) { Icon(Icons.Filled.KeyboardArrowUp, "Prejšnji zadetek") }
                            IconButton(onClick = { show((hit + 1).mod(hits.size)) }) { Icon(Icons.Filled.KeyboardArrowDown, "Naslednji zadetek") }
                        }
                    },
                ) else TopAppBar(
                    navigationIcon = { IconButton(onClick = { vm.closeOverlay() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Nazaj") } },
                    title = {
                        Column {
                            Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                            Text("${view.current() + 1} / ${doc.pages.size}", style = MaterialTheme.typography.labelSmall)
                        }
                    },
                    actions = {
                        IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, "Išči v dokumentu") }
                        IconButton(onClick = { night = !night; prefs.edit().putBoolean("night", night).apply() }) {
                            Icon(if (night) Icons.Filled.LightMode else Icons.Filled.DarkMode, "Nočni način")
                        }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Več") }
                            DropdownMenu(menu, { menu = false }) {
                                MenuItem("Besedilo strani", Icons.AutoMirrored.Filled.TextSnippet) { menu = false; textPage = view.current() }
                                if (vm.isUserFile(file))
                                    MenuItem("Izvleci strani …", Icons.Filled.ContentCut) { menu = false; extract = true }
                                if (!doc.locked) MenuItem("Natisni", Icons.Filled.Print) { menu = false; printPdf(ctx, file.name, local, doc.pages.size) }
                                MenuItem("Deli", Icons.Filled.Share) { menu = false; vm.share(listOf(file)) }
                                MenuItem("Odpri z …", Icons.AutoMirrored.Filled.OpenInNew) { menu = false; vm.openFile(file, true) }
                                MenuItem("Lastnosti", Icons.Filled.Info) { menu = false; vm.showProperties(file) }
                            }
                        }
                    },
                )
                progress?.let { p -> LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth()) }
                if (searchNote.isNotEmpty()) Text(searchNote, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.error)
            }
        },
        bottomBar = {
            if (chrome && doc.pages.size > 1) Surface(tonalElevation = 3.dp) {
                Row(Modifier.navigationBarsPadding().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Slider(
                        value = view.current().toFloat(), onValueChange = { view.goTo(it.roundToInt()) },
                        valueRange = 0f..(doc.pages.size - 1).toFloat(),
                        modifier = Modifier.weight(1f).semantics { contentDescription = "Stran" },
                    )
                    TextButton(onClick = { goTo = true }) { Text("${view.current() + 1} / ${doc.pages.size}") }
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            PdfPages(doc, view, night, hits, hit, Modifier.fillMaxSize()) { chrome = !chrome }
            if (!chrome) Box(
                Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(12.dp)).clickable { goTo = true }.padding(horizontal = 10.dp, vertical = 4.dp),
            ) { Text("${view.current() + 1} / ${doc.pages.size}", color = Color.White, style = MaterialTheme.typography.labelMedium) }
        }
    }

    if (goTo) TextPrompt("Pojdi na stran", "1–${doc.pages.size}", "", "Pojdi", number = true,
        valid = { it.toIntOrNull() in 1..doc.pages.size }, onDismiss = { goTo = false }) { view.goTo(it.toInt() - 1); goTo = false }
    if (extract) TextPrompt("Izvleci strani v nov PDF", "npr. 1-3, 5, 8-", "${view.current() + 1}", "Ustvari",
        valid = { PdfTools.parsePages(it, doc.pages.size) != null }, onDismiss = { extract = false }) {
        vm.pdfExtract(file, PdfTools.parsePages(it, doc.pages.size)!!); extract = false
    }
    textPage?.let { p -> PageTextDialog(doc, p) { textPage = null } }
}

@Composable
private fun PdfPages(doc: PdfDoc, view: PdfViewState, night: Boolean, hits: List<PdfHit>, current: Int, modifier: Modifier, onTap: () -> Unit) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val base = remember(doc) { mutableStateMapOf<Int, ImageBitmap>() }
    val patches = remember(doc) { mutableStateMapOf<Int, Patch>() }
    val failed = remember(doc) { mutableStateMapOf<Int, Boolean>() }
    var fling by remember { mutableStateOf<Job?>(null) }

    // Osnovne slike vidnih in sosednjih strani.
    LaunchedEffect(doc) {
        snapshotFlow { view.visible() to view.size.width }.collectLatest { (vis, width) ->
            if (vis.isEmpty() || width == 0) return@collectLatest
            val keep = (vis.first - 2)..(vis.last + 2)
            base.keys.filter { it !in keep }.forEach { base.remove(it) }
            val w = min(width, 1600)
            val order = vis.toList() + listOf(vis.last + 1, vis.first - 1)
            for (i in order) {
                if (i !in doc.pages.indices || base[i]?.width == w || i in failed) continue
                // Zelo dolge strani omejimo, da slika ne porabi vsega pomnilnika.
                val ratio = doc.pages[i].height.toFloat() / doc.pages[i].width
                val bw = if (ratio * w * w > MAX_PIXELS) kotlin.math.sqrt(MAX_PIXELS / ratio).toInt().coerceAtLeast(1) else w
                if (base[i]?.width == bw) continue
                try {
                    doc.render(i, bw.toFloat(), w = bw, h = (bw * ratio).roundToInt())?.let { base[i] = it.asImageBitmap() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    failed[i] = true
                }
            }
        }
    }
    // Ko se pogled umiri, vidni del povečane strani izrišemo v polni ločljivosti.
    LaunchedEffect(doc) {
        snapshotFlow { listOf(view.zoom, view.x, view.y, view.size) }.collectLatest {
            val z = view.zoom
            if (z <= 1.02f || view.size.width == 0) { patches.clear(); return@collectLatest }
            delay(140)
            val vis = view.visible()
            patches.keys.filter { it !in vis }.forEach { patches.remove(it) }
            for (i in vis) {
                val top = view.pageTop(i) * z
                val l = view.x
                val t = max(0f, view.y - top)
                val r = min(view.size.width * z, view.x + view.size.width)
                val b = min(view.pageHeight(i) * z, view.y + view.size.height - top)
                if (r - l < 1 || b - t < 1) continue
                val bmp: Bitmap? = try {
                    doc.render(i, view.size.width * z, l, t, (r - l).roundToInt(), (b - t).roundToInt())
                } catch (e: CancellationException) { throw e } catch (e: Throwable) { null }
                if (bmp != null) patches[i] = Patch(bmp.asImageBitmap(), Rect(l / z, t / z, r / z, b / z))
            }
        }
    }

    val back = if (night) Color(0xFF101010) else MaterialTheme.colorScheme.surfaceVariant
    val page = if (night) Color.Black else Color.White
    Canvas(
        modifier.background(back).clipToBounds().onSizeChanged { view.resize(it) }
            .semantics { contentDescription = "Dokument PDF" }
            .pointerInput(view) {
                detectTapGestures(onTap = { onTap() }, onDoubleTap = { p ->
                    fling?.cancel()
                    view.zoomBy(if (view.zoom > 1.1f) 1f / view.zoom else 2.5f, p)
                })
            }
            .pointerInput(view) { pdfGestures(view, scope, density, { fling }, { fling = it }) },
    ) {
        for (i in view.visible()) {
            val z = view.zoom
            val w = view.size.width * z
            val h = view.pageHeight(i) * z
            val o = Offset(-view.x, view.pageTop(i) * z - view.y)
            drawRect(page, o, Size(w, h))
            val cf = if (night) invert else null
            base[i]?.let { drawScaled(it, o.x, o.y, w, h, cf) }
            patches[i]?.let { p -> drawScaled(p.image, o.x + p.rect.left * z, o.y + p.rect.top * z, p.rect.width * z, p.rect.height * z, cf) }
            val s = w / doc.pages[i].width
            hits.forEachIndexed { n, hit ->
                if (hit.page == i) hit.rects.forEach { r ->
                    drawRect(if (n == current) Color(0xFFFF9800) else Color(0xFFFFEB3B), o + Offset(r[0] * s, r[1] * s),
                        Size((r[2] - r[0]) * s, (r[3] - r[1]) * s), alpha = if (night) 0.5f else 1f, blendMode = if (night) BlendMode.SrcOver else BlendMode.Multiply)
                }
            }
            if (i in failed) drawLine(Color.Red, o, o + Offset(w, h), 4f)
        }
    }
}

private const val MAX_PIXELS = 8_000_000f

private fun DrawScope.drawScaled(img: ImageBitmap, x: Float, y: Float, w: Float, h: Float, cf: ColorFilter?) {
    val l = x.roundToInt(); val t = y.roundToInt()
    drawImage(img, dstOffset = IntOffset(l, t), dstSize = IntSize((x + w).roundToInt() - l, (y + h).roundToInt() - t), colorFilter = cf, filterQuality = FilterQuality.Medium)
}

/** Premik v poljubno smer, povečava z dvema prstoma in zalet. */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.pdfGestures(
    view: PdfViewState, scope: CoroutineScope, density: Density, fling: () -> Job?, setFling: (Job?) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val wasFlinging = fling()?.isActive == true
    fling()?.cancel()
    val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
    var dragging = wasFlinging
    var multi = false
    var total = Offset.Zero
    while (true) {
        val ev = awaitPointerEvent()
        val pressed = ev.changes.filter { it.pressed }
        if (pressed.isEmpty()) break
        if (pressed.size > 1) multi = true
        val pan = ev.calculatePan()
        val zoom = ev.calculateZoom()
        total += pan
        if (!dragging && (total.getDistance() > viewConfiguration.touchSlop || abs(zoom - 1) > 0.01f)) dragging = true
        if (dragging) {
            if (zoom != 1f) view.zoomBy(zoom, ev.calculateCentroid(useCurrent = true))
            view.panBy(pan)
            ev.changes.forEach { if (it.positionChanged()) it.consume() }
        }
        // Po povečavi z dvema prstoma zaleta ni.
        if (!multi) tracker.addPosition(pressed[0].uptimeMillis, pressed[0].position)
    }
    if (dragging && !multi) {
        val v = tracker.calculateVelocity()
        if (abs(v.x) + abs(v.y) > 200) setFling(scope.launch {
            val decay = splineBasedDecay<Float>(density)
            launch { var last = 0f; AnimationState(0f, v.x).animateDecay(decay) { view.panBy(Offset(value - last, 0f)); last = value } }
            launch { var last = 0f; AnimationState(0f, v.y).animateDecay(decay) { view.panBy(Offset(0f, value - last)); last = value } }
        })
    }
}

@Composable
private fun PageTextDialog(doc: PdfDoc, page: Int, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(page) { text = try { doc.pageText(page) } catch (e: CancellationException) { throw e } catch (e: Throwable) { "" } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Besedilo strani ${page + 1}") },
        text = {
            val t = text
            when {
                t == null -> CircularProgressIndicator()
                t.isEmpty() -> Text("Na strani ni besedila (verjetno je optično prebrana slika).")
                else -> SelectionContainer(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) { Text(t, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = { TextButton(enabled = !text.isNullOrEmpty(), onClick = { FileOpener.copyText(ctx, "besedilo", text!!); onDismiss() }) { Text("Kopiraj vse") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zapri") } },
    )
}

@Composable
private fun TextPrompt(title: String, hint: String, initial: String, confirm: String, number: Boolean = false, valid: (String) -> Boolean, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember { mutableStateOf(initial) }
    val ok = valid(value.trim())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(value, { value = it }, singleLine = true, label = { Text(hint) }, isError = value.isNotBlank() && !ok,
                keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (ok) onConfirm(value.trim()) }), modifier = Modifier.fillMaxWidth())
        },
        confirmButton = { TextButton(enabled = ok, onClick = { onConfirm(value.trim()) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Prekliči") } },
    )
}

private fun printPdf(context: Context, name: String, file: File, pages: Int) {
    val pm = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
    val adapter = object : PrintDocumentAdapter() {
        override fun onLayout(old: PrintAttributes?, new: PrintAttributes?, cancel: CancellationSignal?, cb: LayoutResultCallback, extras: Bundle?) {
            if (cancel?.isCanceled == true) { cb.onLayoutCancelled(); return }
            cb.onLayoutFinished(PrintDocumentInfo.Builder(name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(pages).build(), old != new)
        }
        override fun onWrite(ranges: Array<out PageRange>?, dest: ParcelFileDescriptor, cancel: CancellationSignal?, cb: WriteResultCallback) {
            try {
                file.inputStream().use { i -> ParcelFileDescriptor.AutoCloseOutputStream(dest).use { o -> i.copyTo(o) } }
                cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) { cb.onWriteFailed(e.message) }
        }
    }
    runCatching { pm.print(name, adapter, null) }
}
