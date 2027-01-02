package com.androidexplorer.ui.screens

import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.androidexplorer.fs.FileKind
import com.androidexplorer.fs.MimeUtil
import com.androidexplorer.fs.VFile
import com.androidexplorer.ui.MainViewModel
import java.io.File

/** Predvajalnik videa in glasbe; predvaja vse istovrstne datoteke v mapi. */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(vm: MainViewModel, files: List<VFile>, local: List<File>, start: Int) {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var index by rememberSaveable { mutableIntStateOf(start) }
    var position by rememberSaveable { mutableStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }
    var chrome by remember { mutableStateOf(true) }
    val cur = files[index.coerceIn(files.indices)]
    val video = MimeUtil.kindOf(cur) == FileKind.VIDEO

    val player = remember {
        ExoPlayer.Builder(ctx).setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            setHandleAudioBecomingNoisy(true)
            setMediaItems(local.map(::mediaItem), index, position)
            addListener(object : Player.Listener {
                override fun onMediaItemTransition(item: MediaItem?, reason: Int) { index = currentMediaItemIndex; error = null }
                override fun onPlayerError(e: PlaybackException) { error = "Datoteke ni mogoče predvajati (${e.errorCodeName})" }
            })
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(lifecycle) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) player.pause() }
        lifecycle.addObserver(o)
        onDispose { lifecycle.removeObserver(o); position = player.currentPosition; player.release() }
    }
    BackHandler { vm.closeOverlay() }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
            factory = { c ->
                PlayerView(c).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    setShowSubtitleButton(true)
                    setShowShuffleButton(files.size > 1)
                    keepScreenOn = true
                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { chrome = it == android.view.View.VISIBLE })
                    this.player = player
                }
            },
            update = { v ->
                // Pri glasbi naj bodo gumbi ves čas vidni.
                v.controllerHideOnTouch = video
                v.controllerShowTimeoutMs = if (video) 3500 else 0
                v.keepScreenOn = video
                if (!video) v.showController()
            },
            onRelease = { it.player = null },
        )
        if (!video) Icon(Icons.Filled.MusicNote, null, Modifier.align(Alignment.TopCenter).padding(top = 180.dp).size(120.dp), tint = Color.White.copy(alpha = 0.35f))
        error?.let { Text(it, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center).padding(32.dp)) }
        if (chrome || !video || error != null) TopAppBar(
            modifier = Modifier.fillMaxWidth(),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black.copy(alpha = 0.5f),
                titleContentColor = Color.White, navigationIconContentColor = Color.White, actionIconContentColor = Color.White),
            navigationIcon = { IconButton(onClick = { vm.closeOverlay() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Nazaj") } },
            title = {
                Column {
                    Text(cur.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    if (files.size > 1) Text("${index + 1} / ${files.size}", style = MaterialTheme.typography.labelSmall)
                }
            },
            actions = {
                IconButton(onClick = { player.pause(); vm.share(listOf(cur)) }) { Icon(Icons.Filled.Share, "Deli") }
                IconButton(onClick = { player.pause(); vm.openFile(cur, true) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, "Odpri z …") }
            },
        )
    }
}

/** Doda podnapise, če je poleg videa istoimenska datoteka .srt ali .vtt. */
private fun mediaItem(f: File): MediaItem {
    val subs = listOf("srt" to MimeTypes.APPLICATION_SUBRIP, "vtt" to MimeTypes.TEXT_VTT).mapNotNull { (ext, mime) ->
        File(f.parentFile, f.nameWithoutExtension + "." + ext).takeIf { it.isFile }?.let {
            MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(it)).setMimeType(mime).setLabel(it.name).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
        }
    }
    return MediaItem.Builder().setUri(Uri.fromFile(f)).setSubtitleConfigurations(subs).build()
}
