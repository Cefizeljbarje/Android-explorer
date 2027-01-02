package com.androidexplorer.ui

import androidx.compose.foundation.layout.FlowRow
import com.androidexplorer.fs.ArchiveLevel
import com.androidexplorer.fs.ArchiveFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FileCopy
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidexplorer.data.AppSettings
import com.androidexplorer.data.Density
import com.androidexplorer.data.SortBy
import com.androidexplorer.fs.BulkRename
import com.androidexplorer.fs.ConflictPolicy
import com.androidexplorer.fs.LetterCase
import com.androidexplorer.fs.RenameRule
import com.androidexplorer.fs.TaskState
import com.androidexplorer.fs.VFile
import com.androidexplorer.util.FileOpener
import com.androidexplorer.util.countLabel
import com.androidexplorer.util.formatDate
import com.androidexplorer.util.formatDuration
import com.androidexplorer.util.formatSize
import com.androidexplorer.util.plural

private val invalidChars = Regex("[/\\\\:*?\"<>|\\u0000]")

@Composable
fun NameDialog(title: String, initial: String = "", confirm: String = "V redu", selectBaseName: Boolean = false, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val end = if (selectBaseName && initial.contains('.')) initial.lastIndexOf('.') else initial.length
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, end))) }
    val focus = remember { FocusRequester() }
    val name = value.text.trim()
    val error = when {
        name.isEmpty() -> null
        invalidChars.containsMatchIn(name) -> "Ime vsebuje nedovoljene znake"
        name == "." || name == ".." -> "Neveljavno ime"
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value, onValueChange = { value = it }, singleLine = true,
                isError = error != null, supportingText = error?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton(enabled = name.isNotEmpty() && error == null, onClick = { onConfirm(name) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Prekliči") } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String = "Izbriši", onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Prekliči") } },
    )
}

@Composable
fun SwitchRow(label: String, checked: Boolean, sub: String? = null, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
fun BusyDialog(message: String, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator()
                Spacer(Modifier.width(16.dp))
                Text(message)
            }
        },
        confirmButton = { TextButton(onClick = onCancel) { Text("Prekliči") } },
    )
}

@Composable
fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label)
    }
}

@Composable
fun UpdateDialog(state: UpdateState, current: String, onDownload: () -> Unit, onInstall: () -> Unit, onDismiss: (skip: Boolean) -> Unit) {
    val info = when (state) {
        is UpdateState.Available -> state.info
        is UpdateState.Downloading -> state.info
        is UpdateState.Ready -> state.info
        else -> return
    }
    AlertDialog(
        onDismissRequest = { if (state !is UpdateState.Downloading) onDismiss(false) },
        title = { Text("Nova različica ${info.versionName}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Nameščena: $current" + (if (info.size > 0) "\nVelikost: ${formatSize(info.size)}" else ""),
                    style = MaterialTheme.typography.bodySmall)
                if (info.notes.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(info.notes.take(1500), style = MaterialTheme.typography.bodyMedium)
                }
                if (state is UpdateState.Downloading) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
                    Text("Prenašam … ${(state.progress * 100).toInt()} %", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            when (state) {
                is UpdateState.Available -> TextButton(onClick = onDownload) { Text("Posodobi") }
                is UpdateState.Ready -> TextButton(onClick = onInstall) { Text("Namesti") }
                else -> {}
            }
        },
        dismissButton = {
            Row {
                if (state is UpdateState.Available) TextButton(onClick = { onDismiss(true) }) { Text("Preskoči") }
                TextButton(onClick = { onDismiss(false) }) { Text(if (state is UpdateState.Downloading) "Prekliči" else "Kasneje") }
            }
        },
    )
}

/** Razvrščanje in prikaz. */
@Composable
fun SortSheet(s: AppSettings, onDismiss: () -> Unit, onChange: ((AppSettings) -> AppSettings) -> Unit) = ActionSheet("Razvrščanje in prikaz", onDismiss = onDismiss) {
    SortBy.entries.forEach { sb ->
        val on = s.sortBy == sb
        // Ponoven dotik izbranega polja obrne vrstni red.
        Row(
            Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton) { onChange { if (on) it.copy(ascending = !it.ascending) else it.copy(sortBy = sb) } }
                .background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).heightIn(min = 52.dp).padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(sb.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            if (on) Icon(if (s.ascending) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward,
                if (s.ascending) "naraščajoče" else "padajoče", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
    Column(Modifier.padding(horizontal = 6.dp)) {
        SwitchRow("Mape najprej", s.foldersFirst) { v -> onChange { it.copy(foldersFirst = v) } }
        SwitchRow("Skrite datoteke", s.showHidden) { v -> onChange { it.copy(showHidden = v) } }
        SwitchRow("Strnjen seznam", s.density == Density.COMPACT) { v -> onChange { it.copy(density = if (v) Density.COMPACT else Density.COMFORTABLE) } }
    }
}

@Composable
fun PropertiesSheet(p: PropInfo, location: String, onChecksums: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val f = p.file
    ActionSheet(f.name, if (f.isDirectory) "Mapa" else (f.mime ?: "Datoteka"), onDismiss = onDismiss) {
        SelectionContainer {
            Column(Modifier.padding(horizontal = 24.dp)) {
                when {
                    p.size != null -> Prop("Velikost", "${formatSize(p.size)} (${"%,d".format(p.size)} B)" + (p.files?.let { ", " + plural(it, "datoteka", "datoteki", "datoteke", "datotek") } ?: ""))
                    p.computing && f.isDirectory -> Prop("Velikost", "Računam …")
                }
                if (f.childCount >= 0) Prop("Vsebina", countLabel(f.childCount))
                p.dimensions?.let { Prop("Mere", it) }
                p.apk?.let { a ->
                    Prop("Aplikacija", a.label); Prop("Paket", a.packageName); Prop("Različica", a.version)
                    a.installedVersion?.let { Prop("Nameščena različica", it) }
                }
                if (f.modified > 0) Prop("Spremenjeno", formatDate(f.modified))
                Prop("Mesto", location)
                f.permissions?.let { Prop("Dovoljenja", it, mono = true) }
                p.md5?.let { Prop("MD5", it, mono = true) }
                p.sha256?.let { Prop("SHA-256", it, mono = true) }
            }
        }
        if (!f.isDirectory && p.md5 == null) {
            if (p.computing) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp))
            else SheetAction(Icons.Filled.Tag, "Izračunaj kontrolni vsoti", onClick = onChecksums)
        }
        if (f.source != "drive") SheetAction(Icons.Filled.ContentCopy, "Kopiraj pot") { FileOpener.copyText(ctx, "pot", f.path) }
    }
}

@Composable
private fun Prop(label: String, value: String, mono: Boolean = false) = Row(Modifier.padding(vertical = 6.dp)) {
    Text(label, Modifier.width(116.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontFamily = if (mono) FontFamily.Monospace else null)
}

@Composable
fun PasswordDialog(wrong: Boolean, title: String = "Arhiv je zaščiten", onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var pass by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(pass, { pass = it }, label = { Text("Geslo") }, singleLine = true, isError = wrong,
                supportingText = if (wrong) { { Text("Geslo ni pravilno") } } else null,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth().focusRequester(focus))
            // Znotraj vsebine okna: zunaj nje polje ob prikazu še ne obstaja.
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton(enabled = pass.isNotEmpty(), onClick = { onConfirm(pass) }) { Text("Odkleni") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Prekliči") } },
    )
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
fun CompressDialog(initial: String, onDismiss: () -> Unit, onConfirm: (name: String, password: String?, format: ArchiveFormat, level: ArchiveLevel) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    var format by remember { mutableStateOf(ArchiveFormat.ZIP) }
    var level by remember { mutableStateOf(ArchiveLevel.NORMAL) }
    var protect by remember { mutableStateOf(false) }
    var pass by remember { mutableStateOf("") }
    val bad = invalidChars.containsMatchIn(name)
    val secure = protect && format.password
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Stisni v arhiv") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, label = { Text("Ime arhiva") }, suffix = { Text(format.ext) }, singleLine = true, isError = bad,
                    supportingText = if (bad) { { Text("Ime vsebuje nedovoljene znake") } } else null, modifier = Modifier.fillMaxWidth())
                Text("Oblika", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ArchiveFormat.entries.forEach { f -> FilterChip(format == f, { format = f }, { Text(f.label) }) }
                }
                Text("Stiskanje", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ArchiveLevel.entries.forEach { l -> FilterChip(level == l, { level = l }, { Text(l.label) }) }
                }
                if (format.password) CheckRow("Zaščiti z geslom (AES-256)", protect) { protect = it }
                if (secure) OutlinedTextField(pass, { pass = it }, label = { Text("Geslo") }, singleLine = true,
                    supportingText = { Text("Brez gesla arhiva ne bo mogoče odpreti.") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && !bad && (!secure || pass.isNotEmpty()),
                onClick = { onConfirm(name.trim(), pass.takeIf { secure }, format, level) }) { Text("Stisni") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Prekliči") } },
    )
}

/** Vprašanje, kaj storiti z elementi, ki v ciljni mapi že obstajajo. */
@Composable
fun ConflictDialog(p: PendingTransfer, onResolve: (ConflictPolicy?) -> Unit) = ActionSheet(
    if (p.conflicts.size == 1) "»${p.conflicts[0]}« že obstaja" else "Že obstaja: ${countLabel(p.conflicts.size)}",
    if (p.conflicts.size == 1) "Kaj naj storim z njim v ciljni mapi?" else p.conflicts.take(4).joinToString() + if (p.conflicts.size > 4) " …" else "",
    onDismiss = { onResolve(null) },
) {
    SheetAction(Icons.Filled.FileCopy, "Obdrži oboje") { onResolve(ConflictPolicy.KEEP_BOTH) }
    SheetAction(Icons.Filled.SkipNext, "Preskoči obstoječe") { onResolve(ConflictPolicy.SKIP) }
    SheetAction(Icons.Filled.SwapHoriz, "Zamenjaj obstoječe", danger = true) { onResolve(ConflictPolicy.REPLACE) }
    Text("Mape z enakim imenom se pri preskoku in zamenjavi združijo.", Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Množično preimenovanje s sprotnim predogledom. */
@Composable
fun BulkRenameSheet(vm: MainViewModel, items: List<VFile>, onDismiss: () -> Unit) {
    var rule by remember { mutableStateOf(RenameRule()) }
    val siblings by produceState(emptySet<String>()) { value = vm.siblingNames(items.first()) }
    val preview = remember(rule, siblings) { BulkRename.preview(items, rule, siblings) }
    val problems = preview.count { it.error != null }
    val changed = preview.count { it.changed }
    ActionSheet("Preimenuj ${countLabel(items.size)}", onDismiss = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(rule.template, { rule = rule.copy(template = it) }, label = { Text("Predloga imena") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("{ime}" to "Ime", "{n}" to "Številka", "{datum}" to "Datum").forEach { (token, label) ->
                    AssistChip(onClick = { rule = rule.copy(template = rule.template + token) }, label = { Text("+ $label") })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(rule.find, { rule = rule.copy(find = it) }, label = { Text("Poišči") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(rule.replace, { rule = rule.copy(replace = it) }, label = { Text("Zamenjaj z") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LetterCase.entries.forEach { c -> FilterChip(selected = rule.case == c, onClick = { rule = rule.copy(case = c) }, label = { Text(c.label) }) }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
            preview.sortedBy { it.error == null }.take(6).forEach { r ->
                Column {
                    Text(r.newName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (r.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    Text(r.error ?: r.file.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (r.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (preview.size > 6) Text("in še ${countLabel(preview.size - 6)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(enabled = problems == 0 && changed > 0, modifier = Modifier.fillMaxWidth().height(52.dp),
                onClick = { vm.bulkRename(preview.map { it.file to it.newName }); onDismiss() }) { Text("Preimenuj") }
        }
    }
}

@Composable
fun TaskCard(t: TaskState, onCancel: () -> Unit, onDismiss: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 8.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val detail = when {
                    t.error != null -> t.error
                    t.finished || t.bytesTotal <= 0 -> t.current
                    else -> buildList {
                        add("${formatSize(t.bytesDone)} od ${formatSize(t.bytesTotal)}")
                        if (t.speed > 0) add("${formatSize(t.speed)}/s")
                        t.etaSeconds?.let { add("še ${formatDuration(it * 1000)}") }
                    }.joinToString("  ·  ")
                }
                Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (t.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (t.finished) IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Zapri") }
            else TextButton(onClick = onCancel) { Text("Prekliči") }
        }
        if (!t.finished) {
            val m = Modifier.fillMaxWidth().padding(end = 12.dp)
            t.fraction?.let { fr -> LinearProgressIndicator(progress = { fr }, modifier = m) } ?: LinearProgressIndicator(m)
        }
    }
}
