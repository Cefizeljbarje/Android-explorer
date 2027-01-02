package com.androidexplorer.ui.screens

import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.androidexplorer.data.ThemeMode
import com.androidexplorer.doc.OfficeReader
import com.androidexplorer.fs.VFile
import com.androidexplorer.ui.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Hiter predogled dokumentov DOCX, XLSX, PPTX, ODT, ODS in ODP. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentScreen(vm: MainViewModel, file: VFile, local: File) {
    val settings by vm.settings.collectAsState()
    val dark = when (settings.theme) { ThemeMode.DARK -> true; ThemeMode.LIGHT -> false; ThemeMode.SYSTEM -> isSystemInDarkTheme() }
    var html by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    BackHandler { vm.closeOverlay() }
    LaunchedEffect(local, dark) {
        withContext(Dispatchers.IO) {
            try { html = OfficeReader.toHtml(local, dark) }
            catch (e: OutOfMemoryError) { error = "Dokument je prevelik za predogled" }
            catch (e: Exception) { error = e.message ?: e.javaClass.simpleName }
        }
    }
    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { vm.closeOverlay() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Nazaj") } },
            title = {
                Column {
                    Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Text("Predogled vsebine", style = MaterialTheme.typography.labelSmall)
                }
            },
            actions = {
                IconButton(onClick = { vm.share(listOf(file)) }) { Icon(Icons.Filled.Share, "Deli") }
                IconButton(onClick = { vm.openFile(file, true) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, "Odpri z …") }
            },
        )
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            val h = html
            when {
                error != null -> Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { vm.openFile(file, true) }) { Text("Odpri z drugo aplikacijo") }
                }
                h == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                else -> AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { c ->
                        // Vsebina je iz neznanega dokumenta: brez skriptov, omrežja in dostopa do datotek.
                        WebView(c).apply {
                            this.settings.apply {
                                javaScriptEnabled = false; allowFileAccess = false; allowContentAccess = false; blockNetworkLoads = true
                                builtInZoomControls = true; displayZoomControls = false; useWideViewPort = true
                            }
                            setBackgroundColor(if (dark) Color(0xFF121212).toArgb() else Color.White.toArgb())
                        }
                    },
                    update = { w -> if (w.tag !== h) { w.tag = h; w.loadDataWithBaseURL(null, h, "text/html", "utf-8", null) } },
                    onRelease = { it.destroy() },
                )
            }
        }
    }
}
