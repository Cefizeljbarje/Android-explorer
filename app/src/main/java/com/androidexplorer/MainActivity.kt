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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import com.androidexplorer.ui.ConflictDialog
import com.androidexplorer.ui.IconTile
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.ui.Overlay
import com.androidexplorer.ui.PropertiesSheet
import com.androidexplorer.ui.TaskCard
import com.androidexplorer.ui.UiEvent
import com.androidexplorer.ui.UpdateDialog
import com.androidexplorer.ui.screens.ArchiveScreen
import com.androidexplorer.ui.screens.BrowserScreen
import com.androidexplorer.ui.screens.CleanerScreen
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
import com.androidexplorer.util.countLabel
import com.androidexplorer.work.Notifications
import kotlinx.coroutines.launch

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

    private val notificationLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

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
        external = intent?.action == Intent.ACTION_VIEW && intent?.data != null && (savedInstanceState == null || vm.overlays.value.isNotEmpty())
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            val settings by vm.settings.collectAsState()
            ExplorerTheme(settings.theme, settings.accent, settings.amoled) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (!permissionGranted && !external) PermissionScreen(::requestStoragePermission)
                    else AppContent()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action != Intent.ACTION_VIEW) external = false
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(Notifications.EXTRA_SHOW_UPDATE, false) == true) vm.openUpdateFromNotification()
        val uri = intent?.data
        if (intent?.action == Intent.ACTION_VIEW && uri != null) vm.openExternal(uri, intent.type)
    }

    /** Za obvestila o opravilih in posodobitvah vprašamo enkrat; odločitev uporabnika spoštujemo. */
    private fun askNotificationsOnce() {
        val prefs = getSharedPreferences("ui", MODE_PRIVATE)
        if (Build.VERSION.SDK_INT < 33 || prefs.getBoolean("askedNotifications", false)) return
        prefs.edit().putBoolean("askedNotifications", true).apply()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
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
        val pending by vm.pendingTransfer.collectAsState()
        val snackbar = remember { SnackbarHostState() }
        val lifecycle = LocalLifecycleOwner.current

        LaunchedEffect(Unit) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.events.collect { e ->
                    when (e) {
                        is UiEvent.Toast -> launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(e.message) }
                        is UiEvent.Trashed -> launch {
                            snackbar.currentSnackbarData?.dismiss()
                            val n = e.entries.size
                            val r = snackbar.showSnackbar("V košu: " + if (n == 1) e.entries[0].name else countLabel(n), "Razveljavi", duration = SnackbarDuration.Long)
                            if (r == SnackbarResult.ActionPerformed) vm.restore(e.entries)
                        }
                        is UiEvent.OpenFile -> FileOpener.open(this@MainActivity, e.file, e.mime, e.chooser)
                        is UiEvent.Share -> FileOpener.share(this@MainActivity, e.files)
                        is UiEvent.LaunchAuth -> authLauncher.launch(IntentSenderRequest.Builder(e.intent.intentSender).build())
                        is UiEvent.StartIntent -> runCatching { startActivity(e.intent) }
                    }
                }
            }
        }

        LaunchedEffect(Unit) { if (!external) askNotificationsOnce() }
        if (external) {
            var shown by remember { mutableStateOf(false) }
            val showing = overlays.isNotEmpty() || state.location != null || busy != null
            LaunchedEffect(showing) { if (showing) shown = true else if (shown) finish() }
        }
        BackHandler(enabled = state.location != null || overlays.isNotEmpty()) { vm.back() }

        val taskPanel: @Composable () -> Unit = {
            val visible = tasks.filter { !it.finished || it.error != null }
            if (visible.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 8.dp) {
                    Column(Modifier.navigationBarsPadding()) {
                        visible.takeLast(3).forEach { t -> TaskCard(t, onCancel = { vm.tasks.cancel(t.id) }, onDismiss = { vm.tasks.dismiss(t.id) }) }
                    }
                }
            }
        }

        Box(Modifier.fillMaxSize()) {
        when (val top = overlays.lastOrNull()) {
            is Overlay.Editor -> EditorScreen(vm, top.file)
            is Overlay.Images -> ImageViewerScreen(vm, top.files, top.start)
            is Overlay.Player -> key(top) { PlayerScreen(vm, top.files, top.start, top.video) }
            is Overlay.Pdf -> key(top) { PdfScreen(vm, top.file, top.local) }
            is Overlay.Document -> key(top) { DocumentScreen(vm, top.file, top.local) }
            is Overlay.Archive -> key(top) { ArchiveScreen(vm, top.file) }
            Overlay.Cleaner -> CleanerScreen(vm)
            Overlay.Trash -> TrashScreen(vm)
            Overlay.Storage -> StorageScreen(vm)
            Overlay.Settings -> SettingsScreen(vm)
            null -> when {
                settings.dualPane -> DualScreen(vm, taskPanel)
                state.location == null -> HomeScreen(vm, taskPanel)
                else -> BrowserScreen(vm, taskPanel)
            }
        }
        // Nad spodnjimi vrsticami z dejanji, da jih sporočilo ne zakrije.
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(bottom = 88.dp))
        }

        busy?.let { BusyDialog(it, vm::cancelBusy) }
        if (updateDialog) UpdateDialog(update, vm.updater.currentName, vm::downloadUpdate, vm::installUpdate, vm::dismissUpdate)
        props?.let { p -> PropertiesSheet(p, vm.locationLabel(p.file.source, p.file.parent ?: p.file.path), vm::computeChecksums, vm::closeProperties) }
        pending?.let { ConflictDialog(it, vm::resolveTransfer) }
    }
}

@Composable
private fun PermissionScreen(onRequest: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconTile(Icons.Filled.FolderOpen, MaterialTheme.colorScheme.primary, 96.dp)
        Spacer(Modifier.height(28.dp))
        Text("Dostop do datotek", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(12.dp))
        Text("Za urejanje datotek Raziskovalec potrebuje dovoljenje za dostop do vseh datotek. V naslednjem oknu ga vklopite in se vrnite.",
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(32.dp))
        Button(onClick = onRequest, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Dovoli dostop") }
    }
}
