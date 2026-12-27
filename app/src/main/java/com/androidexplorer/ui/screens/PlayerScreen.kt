package com.androidexplorer.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.androidexplorer.ui.BackTopBar
import com.androidexplorer.ui.MainViewModel
import com.androidexplorer.util.formatDuration
import kotlinx.coroutines.delay
import java.io.File

/** Opazljivo stanje predvajalnika za vmesnik. */
private class PlayerState(val player: ExoPlayer, files: List<File>) : Player.Listener {
    var index by mutableIntStateOf(player.currentMediaItemIndex)
    var playing by mutableStateOf(false)
    var duration by mutableLongStateOf(0L)
    var title by mutableStateOf<String?>(null)
    var artist by mutableStateOf<String?>(null)
    var artwork by mutableStateOf<ByteArray?>(null)
    var error by mutableStateOf<String?>(null)
    private val names = files.map { it.nameWithoutExtension }
    val displayTitle get() = title ?: names.getOrElse(index) { "" }

    override fun onEvents(player: Player, events: Player.Events) {
        index = player.currentMediaItemIndex
        playing = player.isPlaying
        duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        player.mediaMetadata.let { m -> title = m.title?.toString()?.takeIf(String::isNotBlank); artist = m.artist?.toString(); artwork = m.artworkData }
        if (player.playbackState == Player.STATE_READY) error = null
    }

    override fun onPlayerError(e: PlaybackException) { error = "Te datoteke naprava ne zna predvajati." }
}

@Composable
fun PlayerScreen(vm: MainViewModel, files: List<File>, start: Int, video: Boolean) {
    BackHandler { vm.closeOverlay() }
    val ctx = LocalContext.current
    val state = remember {
        val player = ExoPlayer.Builder(ctx).setHandleAudioBecomingNoisy(true).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(if (video) C.AUDIO_CONTENT_TYPE_MOVIE else C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            setMediaItems(files.map { MediaItem.fromUri(Uri.fromFile(it)) }, start, 0L)
        }
        PlayerState(player, files).also { player.addListener(it); player.prepare(); player.play() }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(state) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) state.player.pause() }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); state.player.release() }
    }
    if (video) VideoPlayer(vm, state) else AudioPlayer(vm, state, files.size)
}

@OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun VideoPlayer(vm: MainViewModel, s: PlayerState) {
    var controls by remember { mutableStateOf(true) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    player = s.player
                    keepScreenOn = true
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { controls = it == android.view.View.VISIBLE })
                }
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        )
        if (controls || s.error != null) TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black.copy(alpha = 0.45f), titleContentColor = Color.White, navigationIconContentColor = Color.White),
            navigationIcon = { IconButton(onClick = { vm.closeOverlay() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Nazaj") } },
            title = { Text(s.displayTitle, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        )
        s.error?.let { Text(it, Modifier.align(Alignment.Center).padding(32.dp), color = Color.White, textAlign = TextAlign.Center) }
    }
}

@Composable
private fun AudioPlayer(vm: MainViewModel, s: PlayerState, count: Int) {
    var position by remember { mutableLongStateOf(0L) }
    var drag by remember { mutableFloatStateOf(-1f) }
    LaunchedEffect(s.playing, s.index) {
        while (true) { position = s.player.currentPosition; if (!s.playing) break; delay(250) }
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background,
        topBar = { BackTopBar("Predvajalnik", if (count > 1) "${s.index + 1} od $count" else null, onBack = vm::closeOverlay) }) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            val cover = remember(s.artwork) { s.artwork?.let { runCatching { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull() } }
            Box(Modifier.widthIn(max = 300.dp).heightIn(max = 300.dp).aspectRatio(1f).clip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center) {
                if (cover != null) Image(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(Icons.Filled.MusicNote, null, Modifier.size(112.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(32.dp))
            Text(s.displayTitle, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(s.error ?: s.artist ?: "", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                color = if (s.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(20.dp))
            val total = s.duration.coerceAtLeast(1L)
            Slider(
                value = if (drag >= 0) drag else (position.toFloat() / total).coerceIn(0f, 1f),
                onValueChange = { drag = it },
                onValueChangeFinished = { position = (drag * total).toLong(); s.player.seekTo(position); drag = -1f },
                enabled = s.duration > 0,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val shown = if (drag >= 0) (drag * total).toLong() else position
                Text(formatDuration(shown), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(formatDuration(s.duration), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { s.player.seekToPrevious() }, Modifier.size(56.dp)) { Icon(Icons.Filled.SkipPrevious, "Prejšnja", Modifier.size(34.dp)) }
                FilledIconButton(onClick = { if (s.playing) s.player.pause() else { if (s.player.playbackState == Player.STATE_ENDED) s.player.seekTo(0, 0L); s.player.play() } },
                    Modifier.size(76.dp), shape = CircleShape) {
                    Icon(if (s.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (s.playing) "Premor" else "Predvajaj", Modifier.size(38.dp))
                }
                IconButton(onClick = { s.player.seekToNext() }, Modifier.size(56.dp), enabled = s.index < count - 1) { Icon(Icons.Filled.SkipNext, "Naslednja", Modifier.size(34.dp)) }
            }
        }
    }
}
