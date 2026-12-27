package com.androidexplorer.ui.screens

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.androidexplorer.ui.BackTopBar
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.ui.MessageState
import com.androidexplorer.util.FileOpener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** Odprt PDF. PdfRenderer dovoli samo eno odprto stran naenkrat, zato so klici sinhronizirani. */
private class PdfDocument(file: File) : AutoCloseable {
    private val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = try { PdfRenderer(fd) } catch (e: Throwable) { fd.close(); throw e }
    private var closed = false

    /** Razmerje širina/višina za vsako stran. */
    val ratios: List<Float> = List(renderer.pageCount) { i -> renderer.openPage(i).use { it.width.toFloat() / it.height.coerceAtLeast(1) } }

    @Synchronized
    fun render(index: Int, width: Int): Bitmap? {
        if (closed) return null
        return renderer.openPage(index).use { p ->
            val h = (width / ratios[index]).toInt().coerceIn(1, 6000)
            Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888).also {
                it.eraseColor(android.graphics.Color.WHITE)
                p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            }
        }
    }

    @Synchronized
    override fun close() {
        if (!closed) { closed = true; renderer.close(); fd.close() }
    }
}

@Composable
fun PdfScreen(vm: MainViewModel, file: File) {
    BackHandler { vm.closeOverlay() }
    val ctx = LocalContext.current
    var doc by remember { mutableStateOf<PdfDocument?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    val list = rememberLazyListState()
    val page by remember { derivedStateOf { list.firstVisibleItemIndex + 1 } }

    val opened by produceState<Result<PdfDocument>?>(null, file) {
        // Odpiranja ne prekinemo na pol, da datoteka zagotovo ne ostane odprta.
        value = withContext(Dispatchers.IO) { runCatching { PdfDocument(file) } }
    }
    DisposableEffect(opened) {
        opened?.onSuccess { doc = it }?.onFailure {
            error = if (it is SecurityException) "Dokument je zaščiten z geslom. Odprite ga z drugo aplikacijo." else "Datoteka je poškodovana ali ni PDF."
        }
        onDispose { doc = null; opened?.getOrNull()?.close() }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        topBar = {
            BackTopBar(file.name, doc?.let { "Stran $page od ${it.ratios.size}" }, onBack = vm::closeOverlay) {
                if (doc != null) {
                    IconButton(onClick = { zoom = (zoom - 0.5f).coerceAtLeast(1f) }, enabled = zoom > 1f) { Icon(Icons.Filled.ZoomOut, "Pomanjšaj") }
                    IconButton(onClick = { zoom = (zoom + 0.5f).coerceAtMost(4f) }, enabled = zoom < 4f) { Icon(Icons.Filled.ZoomIn, "Povečaj") }
                }
                IconButton(onClick = { FileOpener.share(ctx, listOf(file)) }) { Icon(Icons.Filled.Share, "Deli") }
                IconButton(onClick = { FileOpener.open(ctx, file, "application/pdf", true) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, "Odpri z drugo aplikacijo") }
            }
        },
    ) { pad ->
        val d = doc
        when {
            error != null -> Box(Modifier.padding(pad)) {
                MessageState(Icons.Filled.ErrorOutline, "PDF-ja ni mogoče odpreti", error, error = true) {
                    Button(onClick = { FileOpener.open(ctx, file, "application/pdf", true) }) { Text("Odpri z drugo aplikacijo") }
                }
            }
            d == null -> Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> BoxWithConstraints(
                Modifier.padding(top = pad.calculateTopPadding()).fillMaxSize().pointerInput(Unit) {
                    // Ščipanje z dvema prstoma; drsenje z enim prstom ostane seznamu.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        do {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            if (e.changes.count { it.pressed } > 1) {
                                zoom = (zoom * e.calculateZoom()).coerceIn(1f, 4f)
                                e.changes.forEach { it.consume() }
                            }
                        } while (e.changes.any { it.pressed })
                    }
                },
            ) {
                val pageWidth = maxWidth * zoom
                val px = with(LocalDensity.current) { (maxWidth * zoom).roundToPx() }.coerceIn(1, 2800)
                Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
                    LazyColumn(Modifier.width(pageWidth).fillMaxHeight(), state = list, verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(top = 8.dp, bottom = pad.calculateBottomPadding() + 8.dp)) {
                        items(d.ratios.size) { i -> PdfPage(d, i, px) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPage(doc: PdfDocument, index: Int, width: Int) {
    var shown by remember(doc, index) { mutableStateOf<Bitmap?>(null) }
    // Med ščipanjem ostane prejšnja slika, ostrejšo izrišemo, ko se povečava ustali.
    LaunchedEffect(doc, index, width) {
        if (shown != null) delay(180)
        val b = withContext(Dispatchers.Default) { runCatching { doc.render(index, width) }.getOrNull() }
        if (b != null) shown = b
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp).aspectRatio(doc.ratios[index]).background(Color.White)) {
        shown?.let { Image(it.asImageBitmap(), "Stran ${index + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
    }
}
