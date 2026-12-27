package com.androidexplorer.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.DisposableEffect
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
import com.androidexplorer.util.TextDocument
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(vm: MainViewModel, file: VFile) {
    var text by remember { mutableStateOf<String?>(null) }
    var original by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var wrap by remember { mutableStateOf(true) }
    var fontSize by remember { mutableStateOf(14) }
    var askDiscard by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val dirty = text != null && text != original
    var doc by remember { mutableStateOf<TextDocument?>(null) }
    // Vnos iz arhiva je samo začasna kopija, zato ga ni mogoče shraniti nazaj.
    val ctx = LocalContext.current
    val temporary = remember(file.key) { file.source == "local" && file.path.startsWith(ctx.cacheDir.path) }
    DisposableEffect(dirty) { vm.setUnsaved(dirty); onDispose { vm.setUnsaved(false) } }

    LaunchedEffect(file.key) {
        runCatching { vm.loadText(file) }
            .onSuccess { doc = it; text = it.text; original = it.text }
            .onFailure { error = it.message }
    }
    BackHandler { if (dirty) askDiscard = true else vm.closeOverlay() }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = { if (dirty) askDiscard = true else vm.closeOverlay() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Nazaj") } },
                title = { Text((if (dirty) "• " else "") + file.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    IconButton(onClick = { fontSize = (fontSize - 2).coerceAtLeast(8) }) { Icon(Icons.Filled.TextDecrease, "Manjša pisava") }
                    IconButton(onClick = { fontSize = (fontSize + 2).coerceAtMost(32) }) { Icon(Icons.Filled.TextIncrease, "Večja pisava") }
                    IconButton(onClick = { wrap = !wrap }) { Icon(Icons.AutoMirrored.Filled.WrapText, "Prelom vrstic") }
                    if (temporary) {} else if (!editing) IconButton(onClick = { editing = true }) { Icon(Icons.Filled.Edit, "Uredi") }
                    else IconButton(enabled = dirty && !saving, onClick = {
                        saving = true
                        val saved = text ?: ""
                        scope.launch {
                            if (vm.saveText(file, saved, doc!!)) original = saved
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
