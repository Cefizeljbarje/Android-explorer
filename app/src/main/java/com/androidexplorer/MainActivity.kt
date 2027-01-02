package com.androidexplorer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.androidexplorer.ui.BusyDialog
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.ui.Overlay
import com.androidexplorer.ui.PasswordDialog
import com.androidexplorer.ui.PropertiesDialog
import com.androidexplorer.ui.TaskCard
import com.androidexplorer.ui.UiEvent
import com.androidexplorer.ui.UpdateDialog
import com.androidexplorer.ui.screens.BrowserScreen
import com.androidexplorer.ui.screens.DocumentScreen
import com.androidexplorer.ui.screens.DualScreen
import com.androidexplorer.ui.screens.EditorScreen
import com.androidexplorer.ui.screens.HomeScreen
import com.androidexplorer.ui.screens.ImageViewerScreen
import com.androidexplorer.ui.screens.PdfScreen
import com.androidexplorer.ui.screens.PlayerScreen
import com.androidexplorer.ui.screens.SettingsScreen
import com.androidexplorer.ui.screens.StorageScreen
import com.androidexplorer.ui.screens.TrashScreen
import com.androidexplorer.ui.theme.ExplorerTheme
import com.androidexplorer.util.FileOpener

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private var permissionGranted by mutableStateOf(false)
    /** Aplikacijo je odprla druga aplikacija z datoteko; po zaprtju datoteke se vrnemo vanjo. */
    private var external by mutableStateOf(false)

    private val authLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == RESULT_OK) vm.onDriveAuthResult(res.data)
        else Toast.makeText(this, "Prijava v Google Drive preklicana", Toast.LENGTH_SHORT).show()
    }

    private val legacyPermLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionGranted = hasStoragePermission()
        if (permissionGranted) vm.refreshHome()
    }

    private val manageLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        permissionGranted = hasStoragePermission()
        if (permissionGranted) vm.refreshHome()
    }

    private fun hasStoragePermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
            runCatching { manageLauncher.launch(intent) }.onFailure {
                manageLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            legacyPermLauncher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        permissionGranted = hasStoragePermission()
        external = intent?.action == Intent.ACTION_VIEW && intent?.data != null
        if (savedInstanceState == null) handleView(intent)
        setContent {
            val settings by vm.settings.collectAsState()
            ExplorerTheme(settings.theme, settings.dynamicColor) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (!permissionGranted && !external) PermissionScreen(::requestStoragePermission)
                    else AppContent()
                }
            }
        }
    }

    private fun handleView(intent: Intent?) {
        val uri = intent?.data ?: return
        if (intent.action == Intent.ACTION_VIEW) vm.openExternal(uri, intent.type)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleView(intent)
    }

    override fun onResume() {
        super.onResume()
        val had = permissionGranted
        permissionGranted = hasStoragePermission()
        if (permissionGranted && !had) vm.refreshHome()
    }

    @Composable
    private fun AppContent() {
        val settings by vm.settings.collectAsState()
        val active by vm.activeIndex.collectAsState()
        val s0 by vm.panes[0].state.collectAsState()
        val s1 by vm.panes[1].state.collectAsState()
        val state = if (settings.dualPane && active == 1) s1 else s0
        val overlays by vm.overlays.collectAsState()
        val busy by vm.busy.collectAsState()
        val props by vm.props.collectAsState()
        val tasks by vm.tasks.tasks.collectAsState()
        val update by vm.update.collectAsState()
        val updateDialog by vm.updateDialog.collectAsState()
        var askPassword by remember { mutableStateOf<UiEvent.AskPassword?>(null) }
        val lifecycle = LocalLifecycleOwner.current

        LaunchedEffect(Unit) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.events.collect { e ->
                    when (e) {
                        is UiEvent.Toast -> Toast.makeText(this@MainActivity, e.message, Toast.LENGTH_SHORT).show()
                        is UiEvent.OpenFile -> FileOpener.open(this@MainActivity, e.file, e.mime, e.chooser)
                        is UiEvent.Share -> FileOpener.share(this@MainActivity, e.files)
                        is UiEvent.LaunchAuth -> authLauncher.launch(IntentSenderRequest.Builder(e.intent.intentSender).build())
                        is UiEvent.AskPassword -> askPassword = e
                        is UiEvent.StartIntent -> runCatching { startActivity(e.intent) }
                    }
                }
            }
        }

        if (external) {
            var shown by remember { mutableStateOf(false) }
            val showing = overlays.isNotEmpty() || state.location != null || busy != null || askPassword != null
            LaunchedEffect(showing) { if (showing) shown = true else if (shown) finish() }
        }

        BackHandler(enabled = state.location != null || overlays.isNotEmpty()) { vm.back() }

        val taskPanel: @Composable () -> Unit = {
            if (tasks.isNotEmpty()) {
                Surface(tonalElevation = 6.dp, shadowElevation = 6.dp) {
                    Column(Modifier.navigationBarsPadding()) {
                        tasks.takeLast(3).forEach { t -> TaskCard(t, onCancel = { vm.tasks.cancel(t.id) }, onDismiss = { vm.tasks.dismiss(t.id) }) }
                    }
                }
            }
        }

        when (val top = overlays.lastOrNull()) {
            is Overlay.Editor -> EditorScreen(vm, top.file)
            is Overlay.Images -> ImageViewerScreen(vm, top.files, top.start)
            is Overlay.Pdf -> PdfScreen(vm, top.file, top.local)
            is Overlay.Document -> DocumentScreen(vm, top.file, top.local)
            is Overlay.Player -> PlayerScreen(vm, top.files, top.local, top.start)
            Overlay.Trash -> TrashScreen(vm)
            Overlay.Storage -> StorageScreen(vm)
            Overlay.Settings -> SettingsScreen(vm)
            null -> when {
                settings.dualPane -> DualScreen(vm, taskPanel)
                state.location == null -> HomeScreen(vm, taskPanel)
                else -> BrowserScreen(vm, taskPanel)
            }
        }

        busy?.let { BusyDialog(it, vm::cancelBusy) }
        if (updateDialog) UpdateDialog(update, vm.updater.currentName, vm::downloadUpdate, vm::installUpdate, vm::dismissUpdate)
        props?.let { p -> PropertiesDialog(p, vm.sourceName(p.file.source), vm::computeChecksums, vm::closeProperties) }
        askPassword?.let { a ->
            PasswordDialog(a.file.name, a.wrong, onDismiss = { askPassword = null }) { pw ->
                askPassword = null
                if (a.extractTo != null) vm.extract(a.file, a.extractTo, pw) else vm.openArchive(a.file, pw)
            }
        }
    }
}

@Composable
private fun PermissionScreen(onRequest: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.FolderOpen, null, Modifier.size(96.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(24.dp))
        Text("Dostop do datotek", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(12.dp))
        Text(
            "Raziskovalec za upravljanje datotek potrebuje dovoljenje za dostop do vseh datotek v napravi.",
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRequest) { Text("Dovoli dostop") }
    }
}
