package com.androidexplorer.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import coil.compose.AsyncImage
import com.androidexplorer.fs.VFile
import com.androidexplorer.ui.ConfirmDialog
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.util.formatSize
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageViewerScreen(vm: MainViewModel, files: List<VFile>, start: Int) {
    val pager = rememberPagerState(initialPage = start) { files.size }
    var chrome by remember { mutableStateOf(true) }
    var confirm by remember { mutableStateOf<VFile?>(null) }
    BackHandler { vm.closeOverlay() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
            ZoomableImage(vm, files[page]) { chrome = !chrome }
        }
        if (chrome) {
            val cur = files.getOrNull(pager.currentPage)
            Column(Modifier.fillMaxWidth()) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black.copy(alpha = 0.5f),
                        titleContentColor = Color.White, navigationIconContentColor = Color.White, actionIconContentColor = Color.White),
                    navigationIcon = { IconButton(onClick = { vm.closeOverlay() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Nazaj") } },
                    title = {
                        Column {
                            Text(cur?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${pager.currentPage + 1} / ${files.size}" + (cur?.let { " · " + formatSize(it.size) } ?: ""),
                                style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
                        }
                    },
                    actions = {
                        cur?.let { f ->
                            IconButton(onClick = { vm.share(listOf(f)) }) { Icon(Icons.Filled.Share, "Deli") }
                            if (f.source == "local") IconButton(onClick = { confirm = f }) { Icon(Icons.Filled.Delete, "Izbriši") }
                            IconButton(onClick = { vm.openFile(f, true) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, "Odpri z") }
                            IconButton(onClick = { vm.showProperties(f) }) { Icon(Icons.Filled.Info, "Lastnosti") }
                        }
                    },
                )
            }
        }
    }
    confirm?.let { f ->
        ConfirmDialog("Izbrišem »${f.name}«?", if (vm.registry.local.goesToTrash(f)) "Premaknjeno bo v koš, od koder lahko obnovite." else "Brisanje je trajno in ga ni mogoče razveljaviti.",
            onDismiss = { confirm = null }) { confirm = null; vm.delete(listOf(f)); vm.closeOverlay() }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ZoomableImage(vm: MainViewModel, f: VFile, onTap: () -> Unit) {
    val model by produceState<Any?>(null, f.key) {
        value = if (f.source == "local") File(f.path) else runCatching { vm.cacheFile(f) }.getOrNull() ?: "error"
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val state = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 8f)
        offset = if (scale > 1f) offset + pan * scale else Offset.Zero
    }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(f.key) {
                detectTapGestures(onTap = { onTap() }, onDoubleTap = {
                    if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                })
            }
            .transformable(state, canPan = { scale > 1f }),
        contentAlignment = Alignment.Center,
    ) {
        when (val m = model) {
            null -> CircularProgressIndicator(color = Color.White)
            "error" -> Text("Slike ni mogoče naložiti", color = Color.White)
            else -> AsyncImage(
                model = m, contentDescription = f.name, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
                },
            )
        }
    }
}
