package com.androidexplorer.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.WrapText
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.TextDecrease
import androidx.compose.material.icons.filled.TextIncrease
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.androidexplorer.fs.VFile
import com.androidexplorer.ui.ConfirmDialog
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.util.DecodedText
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(vm: MainViewModel, file: VFile) {
    var text by remember { mutableStateOf<String?>(null) }
    var original by remember { mutableStateOf("") }
    var source by remember { mutableStateOf<DecodedText?>(null) }
    // Velikih datotek polje za vnos ne zmore tekoče; prikažemo jih po vrsticah, samo za branje.
    val lines = remember(source) { source?.text?.takeIf { it.length > 300_000 }?.lines() }
    val canEdit = lines == null && !vm.isReadOnly(file)
    var error by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var wrap by remember { mutableStateOf(true) }
    var fontSize by remember { mutableStateOf(14) }
    var askDiscard by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val dirty = text != null && text != original

    LaunchedEffect(file.key) {
        runCatching { vm.loadText(file) }
            .onSuccess { source = it; text = it.text; original = it.text }
            .onFailure { error = it.message }
    }
    BackHandler { if (dirty) askDiscard = true else vm.closeOverlay() }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = { if (dirty) askDiscard = true else vm.closeOverlay() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Nazaj") } },
                title = {
                    Column {
                        Text((if (dirty) "• " else "") + file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        source?.let { Text(it.label + if (canEdit) "" else " · samo za branje", style = MaterialTheme.typography.labelSmall) }
                    }
                },
                actions = {
                    IconButton(onClick = { fontSize = (fontSize - 2).coerceAtLeast(8) }) { Icon(Icons.Filled.TextDecrease, "Manjša pisava") }
                    IconButton(onClick = { fontSize = (fontSize + 2).coerceAtMost(32) }) { Icon(Icons.Filled.TextIncrease, "Večja pisava") }
                    IconButton(onClick = { wrap = !wrap }) { Icon(Icons.AutoMirrored.Filled.WrapText, "Prelom vrstic") }
                    if (!canEdit) Unit
                    else if (!editing) IconButton(onClick = { editing = true }) { Icon(Icons.Filled.Edit, "Uredi") }
                    else IconButton(enabled = dirty && !saving, onClick = {
                        saving = true
                        scope.launch {
                            val saved = text ?: ""
                            source?.let { src ->
                                vm.saveText(file, saved, src)?.let { cs ->
                                    original = saved
                                    if (cs != src.charset) source = DecodedText(src.text, cs, ByteArray(0))
                                }
                            }
                            saving = false
                        }
                    }) { Icon(Icons.Filled.Save, "Shrani") }
                },
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().imePadding()) {
            when {
                error != null -> Text("Napaka: $error", Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.error)
                text == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                lines != null -> SelectionContainer {
                    val h = rememberScrollState()
                    LazyColumn((if (wrap) Modifier else Modifier.horizontalScroll(h)).fillMaxSize().padding(horizontal = 12.dp)) {
                        items(lines.size) { Text(lines[it], fontFamily = FontFamily.Monospace, fontSize = fontSize.sp, softWrap = wrap) }
                    }
                }
                else -> {
                    val v = rememberScrollState()
                    val h = rememberScrollState()
                    var mod = Modifier.fillMaxSize().verticalScroll(v)
                    if (!wrap) mod = mod.horizontalScroll(h)
                    BasicTextField(
                        value = text!!, onValueChange = { if (editing) text = it }, readOnly = !editing,
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = fontSize.sp, color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = mod.padding(12.dp),
                    )
                }
            }
        }
    }
    if (askDiscard) {
        ConfirmDialog("Neshranjene spremembe", "Zavržem spremembe?", "Zavrzi", onDismiss = { askDiscard = false }) {
            askDiscard = false; vm.closeOverlay()
        }
    }
}
