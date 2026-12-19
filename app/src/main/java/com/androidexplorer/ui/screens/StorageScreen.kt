package com.androidexplorer.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidexplorer.fs.Category
import com.androidexplorer.fs.MimeUtil
import com.androidexplorer.fs.VFile
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.ui.icon
import com.androidexplorer.ui.tint
import com.androidexplorer.util.formatSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val palette = listOf(Color(0xFF43A047), Color(0xFFE53935), Color(0xFF8E24AA), Color(0xFF1E88E5), Color(0xFF7CB342), Color(0xFF6D4C41), Color(0xFF90A4AE))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageScreen(vm: MainViewModel) {
    BackHandler { vm.closeOverlay() }
    val volumes by vm.volumes.collectAsState()
    val data by produceState<Pair<Map<String, Long>, List<VFile>>?>(null) {
        value = withContext(Dispatchers.IO) {
            val sizes = runCatching { vm.registry.categories.sizeByMediaType() }.getOrDefault(emptyMap())
            val large = runCatching { vm.registry.categories.list(Category.LARGE.key).take(30) }.getOrDefault(emptyList())
            sizes to large
        }
    }
    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { vm.closeOverlay() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Nazaj") } },
            title = { Text("Analiza shrambe") },
        )
    }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            val primary = volumes.firstOrNull()
            item {
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        val d = data
                        val used = primary?.let { it.total - it.free } ?: 0L
                        val total = primary?.total ?: 1L
                        val segments = d?.first?.values?.toList().orEmpty()
                        val other = (used - segments.sum()).coerceAtLeast(0)
                        Donut(segments + other, total, Modifier.size(140.dp))
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(primary?.name ?: "Shramba", style = MaterialTheme.typography.titleMedium)
                            Text("${formatSize(used)} / ${formatSize(total)}", style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(8.dp))
                            if (d == null) CircularProgressIndicator(Modifier.size(24.dp))
                            else {
                                (d.first.toList() + ("Ostalo" to other))
                                    .forEachIndexed { i, (k, v) -> Legend(palette[i % palette.size], k, v) }
                            }
                        }
                    }
                }
            }
            items(volumes.drop(1)) { v ->
                Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(v.name, style = MaterialTheme.typography.titleMedium)
                        Text("Zasedeno ${formatSize(v.total - v.free)} od ${formatSize(v.total)}")
                    }
                }
            }
            item {
                Text("Največje datoteke", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
            }
            items(data?.second.orEmpty(), key = { it.key }) { f ->
                val k = MimeUtil.kindOf(f)
                Row(Modifier.fillMaxWidth().clickable { vm.closeOverlay(); vm.openLocationOf(f) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(k.icon(), null, tint = k.tint())
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(f.parent ?: "", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(formatSize(f.size), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun Legend(color: Color, label: String, size: Long) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 1.dp)) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text("$label: ${formatSize(size)}", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Donut(values: List<Long>, total: Long, modifier: Modifier) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier) {
        val stroke = 22.dp.toPx()
        val sz = Size(size.width - stroke, size.height - stroke)
        val tl = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2)
        drawArc(track, 0f, 360f, false, tl, sz, style = Stroke(stroke))
        var start = -90f
        values.forEachIndexed { i, v ->
            val sweep = if (total > 0) 360f * v / total else 0f
            drawArc(palette[i % palette.size], start, sweep, false, tl, sz, style = Stroke(stroke))
            start += sweep
        }
    }
}
