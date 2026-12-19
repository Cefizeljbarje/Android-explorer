package com.androidexplorer.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.androidexplorer.data.ServerConfig
import com.androidexplorer.data.ServerType
import com.androidexplorer.ui.CheckRow
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerDialog(
    initial: ServerConfig?,
    onTest: suspend (ServerConfig) -> String,
    onDelete: ((ServerConfig) -> Unit)?,
    onDismiss: () -> Unit,
    onSave: (ServerConfig) -> Unit,
) {
    var cfg by remember { mutableStateOf(initial ?: ServerConfig()) }
    var portText by remember { mutableStateOf(cfg.port.toString()) }
    var showPass by remember { mutableStateOf(false) }
    var typeOpen by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun built() = cfg.copy(port = portText.toIntOrNull() ?: cfg.type.defaultPort, host = cfg.host.trim())
    val valid = cfg.host.isNotBlank() && (portText.toIntOrNull() ?: 0) in 1..65535

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Nova povezava" else "Uredi povezavo") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ExposedDropdownMenuBox(expanded = typeOpen, onExpandedChange = { typeOpen = it }) {
                    OutlinedTextField(
                        value = cfg.type.label, onValueChange = {}, readOnly = true, label = { Text("Protokol") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(typeOpen) },
                        modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
                    )
                    ExposedDropdownMenu(expanded = typeOpen, onDismissRequest = { typeOpen = false }) {
                        ServerType.entries.forEach { t ->
                            DropdownMenuItem(text = { Text(t.label) }, onClick = {
                                if (portText == cfg.type.defaultPort.toString()) portText = t.defaultPort.toString()
                                cfg = cfg.copy(type = t); typeOpen = false
                            })
                        }
                    }
                }
                OutlinedTextField(cfg.name, { cfg = cfg.copy(name = it) }, label = { Text("Ime (neobvezno)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row {
                    OutlinedTextField(cfg.host, { cfg = cfg.copy(host = it) }, label = { Text("Gostitelj") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.weight(1f))
                    OutlinedTextField(portText, { portText = it.filter(Char::isDigit).take(5) }, label = { Text("Vrata") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(0.45f).padding(start = 8.dp))
                }
                if (cfg.type != ServerType.SFTP) CheckRow("Anonimna prijava", cfg.anonymous) { cfg = cfg.copy(anonymous = it) }
                if (!cfg.anonymous || cfg.type == ServerType.SFTP) {
                    OutlinedTextField(cfg.username, { cfg = cfg.copy(username = it) }, label = { Text("Uporabnik") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        cfg.password, { cfg = cfg.copy(password = it) },
                        label = { Text(if (cfg.type == ServerType.SFTP && cfg.privateKey.isNotBlank()) "Geslo ključa" else "Geslo") },
                        singleLine = true,
                        visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { showPass = !showPass }) {
                                Icon(if (showPass) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, null)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(cfg.initialPath, { cfg = cfg.copy(initialPath = it) }, label = { Text("Začetna mapa") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (cfg.type == ServerType.SFTP) {
                    OutlinedTextField(cfg.privateKey, { cfg = cfg.copy(privateKey = it) }, label = { Text("Zasebni ključ (PEM/OpenSSH, neobvezno)") },
                        minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth())
                    if (cfg.hostKeyFingerprint.isNotEmpty()) {
                        Text("Prstni odtis gostitelja:\n${cfg.hostKeyFingerprint}", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { cfg = cfg.copy(hostKeyFingerprint = "") }) { Text("Pozabi prstni odtis") }
                    }
                } else {
                    CheckRow("Pasivni način (priporočeno)", cfg.passive) { cfg = cfg.copy(passive = it) }
                    OutlinedTextField(cfg.encoding, { cfg = cfg.copy(encoding = it) }, label = { Text("Kodiranje imen") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                if (testing) LinearProgressIndicator(Modifier.fillMaxWidth())
                testResult?.let {
                    Text(it, color = if (it.startsWith("Napaka")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall)
                }
                Row {
                    TextButton(enabled = valid && !testing, onClick = {
                        testing = true; testResult = null
                        scope.launch { testResult = onTest(built()); testing = false }
                    }) { Text("Preizkusi") }
                    if (onDelete != null && initial != null) {
                        TextButton(onClick = { onDelete(initial) }) { Text("Izbriši", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onSave(built()) }) { Text("Shrani") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Prekliči") } },
    )
}
