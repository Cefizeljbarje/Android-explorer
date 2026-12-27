package com.androidexplorer.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidexplorer.fs.Category
import com.androidexplorer.fs.CategorySource
import com.androidexplorer.fs.FileKind
import com.androidexplorer.fs.VFile
import com.androidexplorer.ui.BackTopBar
import com.androidexplorer.ui.GroupCard
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.ui.Overlay
import com.androidexplorer.ui.RowDivider
import com.androidexplorer.ui.SectionTitle
import com.androidexplorer.ui.SegmentedMeter
import com.androidexplorer.ui.tint
import com.androidexplorer.util.formatSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Odsek zasedenega prostora; [category] odpre ustrezno kategorijo. */
class UsagePart(val label: String, val color: Color, val size: Long, val category: Category?)

/** Razdeli zasedeni prostor po vrstah; kar ni v knjižnici medijev, je "Sistem in drugo". */
@Composable
fun usageSegments(usage: Map<String, Long>, used: Long): List<UsagePart> {
    val parts = listOf(
        Triple("Slike", FileKind.IMAGE, Category.IMAGES), Triple("Videi", FileKind.VIDEO, Category.VIDEOS), Triple("Glasba", FileKind.AUDIO, Category.AUDIO),
        Triple("Dokumenti", FileKind.DOC, Category.DOCUMENTS), Triple("Arhivi", FileKind.ARCHIVE, Category.ARCHIVES), Triple("APK", FileKind.APK, Category.APKS),
    ).map { (key, kind, cat) -> UsagePart(key, kind.tint(), usage[key] ?: 0L, cat) }
    val other = (used - parts.sumOf { it.size }).coerceAtLeast(0)
    return parts + UsagePart("Sistem in drugo", MaterialTheme.colorScheme.outline, other, null)
}

@Composable
fun StorageScreen(vm: MainViewModel) {
    BackHandler { vm.closeOverlay() }
    val volumes by vm.volumes.collectAsState()
    val usage by vm.usage.collectAsState()
    val settings by vm.settings.collectAsState()
    LaunchedEffect(Unit) { vm.refreshHome() }
    val large by produceState<List<VFile>?>(null) {
        value = withContext(Dispatchers.IO) { runCatching { vm.registry.categories.list(Category.LARGE.key).take(30) }.getOrDefault(emptyList()) }
    }
    fun open(block: () -> Unit) { vm.closeOverlay(); block() }

    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { BackTopBar("Analiza shrambe", onBack = vm::closeOverlay) }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp)) {
            volumes.firstOrNull()?.let { v ->
                val used = v.total - v.free
                item {
                    val parts = usageSegments(usage, used)
                    GroupCard {
                        Column(Modifier.padding(20.dp)) {
                            Text(v.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${if (v.total > 0) used * 100 / v.total else 0} % zasedeno", style = MaterialTheme.typography.headlineMedium)
                            Text("${formatSize(used)} od ${formatSize(v.total)}, prosto ${formatSize(v.free)}", style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(16.dp))
                            SegmentedMeter(parts.map { it.color to it.size.toFloat() / v.total.coerceAtLeast(1) }, height = 18.dp)
                        }
                        parts.sortedWith(compareBy<UsagePart> { it.category == null }.thenByDescending { it.size }).forEach { p ->
                            RowDivider(44.dp)
                            Row(
                                Modifier.fillMaxWidth().clickable(enabled = p.category != null) { open { vm.openSource(CategorySource.ID, p.category!!.key) } }
                                    .padding(horizontal = 20.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(12.dp).background(p.color, CircleShape))
                                Spacer(Modifier.width(12.dp))
                                Text(p.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                Text(formatSize(p.size), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (p.category != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                else Spacer(Modifier.width(24.dp))
                            }
                        }
                    }
                }
            }
            item {
                Button(onClick = { vm.closeOverlay(); vm.pushOverlay(Overlay.Cleaner) }, Modifier.fillMaxWidth().padding(top = 16.dp).height(52.dp)) { Text("Poišči dvojnike in prazne mape") }
            }
            itemsIndexed(volumes.drop(1)) { _, v ->
                GroupCard(Modifier.padding(top = 12.dp)) {
                    Column(Modifier.padding(20.dp)) {
                        Text(v.name, style = MaterialTheme.typography.titleSmall)
                        Text("Prosto ${formatSize(v.free)} od ${formatSize(v.total)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(10.dp))
                        SegmentedMeter(listOf(MaterialTheme.colorScheme.primary to (v.total - v.free).toFloat() / v.total.coerceAtLeast(1)))
                    }
                }
            }
            val files = large.orEmpty()
            if (files.isNotEmpty()) {
                item { SectionTitle("Največje datoteke", Modifier.padding(top = 16.dp)) }
                item {
                    GroupCard {
                        files.forEachIndexed { i, f ->
                            if (i > 0) RowDivider()
                            Row(Modifier.fillMaxWidth().clickable { open { vm.openLocationOf(f) } }.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                FileThumb(f, settings, 40, selected = false)
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(f.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(vm.locationLabel(f.source, f.parent ?: ""), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(formatSize(f.size), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }
    }
}
