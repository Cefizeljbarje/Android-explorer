package com.androidexplorer.ui

import androidx.compose.foundation.layout.Arrangement
import com.androidexplorer.fs.RenameRule
import com.androidexplorer.fs.BatchRename
import com.androidexplorer.fs.ArchiveLevel
import com.androidexplorer.fs.ArchiveFormat
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.FilterChip
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.androidexplorer.data.AppSettings
import com.androidexplorer.data.SortBy
import com.androidexplorer.fs.TaskState
import com.androidexplorer.fs.VFile
import com.androidexplorer.util.FileOpener
import com.androidexplorer.util.formatDate
import com.androidexplorer.util.formatSize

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
        },
        confirmButton = { TextButton(enabled = name.isNotEmpty() && error == null, onClick = { onConfirm(name) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Prekliči") } },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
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
fun SortDialog(s: AppSettings, onDismiss: () -> Unit, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Razvrsti po") },
        text = {
            Column {
                SortBy.entries.forEach { sb ->
                    Row(
                        Modifier.fillMaxWidth().selectable(s.sortBy == sb) { onChange { it.copy(sortBy = sb) } }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = s.sortBy == sb, onClick = { onChange { it.copy(sortBy = sb) } })
                        Text(sb.label)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SwitchRow("Naraščajoče", s.ascending) { v -> onChange { it.copy(ascending = v) } }
                SwitchRow("Mape najprej", s.foldersFirst) { v -> onChange { it.copy(foldersFirst = v) } }
                SwitchRow("Prikaži skrite datoteke", s.showHidden) { v -> onChange { it.copy(showHidden = v) } }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Zapri") } },
    )
}

@Composable
fun SwitchRow(label: String, checked: Boolean, sub: String? = null, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun PropertiesDialog(p: PropInfo, sourceName: String, onChecksums: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val f = p.file
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lastnosti") },
        text = {
            SelectionContainer {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Prop("Ime", f.name)
                    Prop("Vir", sourceName)
                    Prop("Pot", if (f.source == "drive") "ID: ${f.path}" else f.path)
                    Prop("Vrsta", if (f.isDirectory) "Mapa" else (f.mime ?: "Datoteka"))
                    when {
                        p.size != null -> Prop("Velikost", "${formatSize(p.size)} (${"%,d".format(p.size)} B)" + (p.files?.let { "\n$it datotek" } ?: ""))
                        p.computing && f.isDirectory -> Prop("Velikost", "Računam …")
                    }
                    if (f.modified > 0) Prop("Spremenjeno", formatDate(f.modified))
                    f.permissions?.let { Prop("Dovoljenja", it) }
                    if (f.childCount >= 0) Prop("Elementov", f.childCount.toString())
                    p.md5?.let { Prop("MD5", it, mono = true) }
                    p.sha256?.let { Prop("SHA-256", it, mono = true) }
                    if (!f.isDirectory && p.md5 == null) {
                        if (p.computing) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                        else TextButton(onClick = onChecksums) { Text("Izračunaj kontrolne vsote") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Zapri") } },
        dismissButton = { TextButton(onClick = { FileOpener.copyText(ctx, "pot", f.path) }) { Text("Kopiraj pot") } },
    )
}

@Composable
private fun Prop(label: String, value: String, mono: Boolean = false) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(value, fontFamily = if (mono) FontFamily.Monospace else null, fontSize = if (mono) 12.sp else 14.sp)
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
fun PasswordDialog(name: String, wrong: Boolean, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Zaščiteno z geslom") },
        text = {
            Column {
                Text(name, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                PasswordField(value, { value = it }, "Geslo", if (wrong) "Geslo ni pravilno" else null, Modifier.focusRequester(focus)) { if (value.isNotEmpty()) onConfirm(value) }
            }
        },
        confirmButton = { TextButton(enabled = value.isNotEmpty(), onClick = { onConfirm(value) }) { Text("Odpri") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Prekliči") } },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String, error: String?, modifier: Modifier = Modifier, onDone: () -> Unit = {}) {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, singleLine = true, label = { Text(label) }, isError = error != null, supportingText = error?.let { { Text(it) } },
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onDone() }),
        trailingIcon = { IconButton(onClick = { show = !show }) { Icon(if (show) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, if (show) "Skrij geslo" else "Pokaži geslo") } },
        modifier = modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompressDialog(initial: String, onDismiss: () -> Unit, onConfirm: (String, ArchiveFormat, String?, ArchiveLevel) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    var format by remember { mutableStateOf(ArchiveFormat.ZIP) }
    var level by remember { mutableStateOf(ArchiveLevel.NORMAL) }
    var password by remember { mutableStateOf("") }
    val bad = invalidChars.containsMatchIn(name)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Stisni v arhiv") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Ime") }, suffix = { Text(format.ext) }, isError = bad,
                    supportingText = if (bad) ({ Text("Ime vsebuje nedovoljene znake") }) else null, modifier = Modifier.fillMaxWidth())
                Text("Oblika", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ArchiveFormat.entries.forEach { f -> FilterChip(format == f, { format = f }, { Text(f.label) }) }
                }
                Text("Stiskanje", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ArchiveLevel.entries.forEach { l -> FilterChip(level == l, { level = l }, { Text(l.label) }) }
                }
                if (format.password) PasswordField(password, { password = it }, "Geslo (neobvezno, AES-256)", null, Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && !bad, onClick = { onConfirm(name.trim(), format, password.takeIf { it.isNotEmpty() && format.password }, level) }) { Text("Stisni") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Prekliči") } },
    )
}

@Composable
fun BatchRenameDialog(files: List<VFile>, siblings: Set<String>, onDismiss: () -> Unit, onConfirm: (List<String>) -> Unit) {
    var rule by remember { mutableStateOf(RenameRule()) }
    val names = BatchRename.names(files, rule)
    val problem = BatchRename.problem(files, names, siblings)
    val changed = files.indices.any { files[it].name != names[it] }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Preimenuj ${files.size} elementov") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(rule.pattern, { rule = rule.copy(pattern = it) }, singleLine = true, label = { Text("Vzorec") },
                    supportingText = { Text("{ime} ime, {n} zaporedna številka, {datum} datum") }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(rule.find, { rule = rule.copy(find = it) }, singleLine = true, label = { Text("Najdi") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(rule.replace, { rule = rule.copy(replace = it) }, singleLine = true, label = { Text("Zamenjaj") }, modifier = Modifier.weight(1f))
                }
                Text("Predogled", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
                files.zip(names).take(5).forEach { (f, n) -> Text("${f.name} → $n", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp)) }
                if (files.size > 5) Text("in še ${files.size - 5} …", style = MaterialTheme.typography.bodySmall)
                if (problem != null) Text(problem, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(enabled = problem == null && changed, onClick = { onConfirm(names) }) { Text("Preimenuj") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Prekliči") } },
    )
}

@Composable
fun TaskCard(t: TaskState, onCancel: () -> Unit, onDismiss: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                val detail = buildString {
                    if (t.error != null) append("Napaka: ${t.error}")
                    else {
                        append(t.current)
                        if (t.filesTotal > 0) append("  ·  ${t.filesDone}/${t.filesTotal}")
                        if (t.bytesTotal > 0) append("  ·  ${formatSize(t.bytesDone)} / ${formatSize(t.bytesTotal)}")
                    }
                }
                Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                    color = if (t.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (t.finished) TextButton(onClick = onDismiss) { Text("Zapri") }
            else TextButton(onClick = onCancel) { Text("Prekliči") }
        }
        if (!t.finished) {
            val fr = t.fraction
            if (fr != null) LinearProgressIndicator(progress = { fr }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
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
