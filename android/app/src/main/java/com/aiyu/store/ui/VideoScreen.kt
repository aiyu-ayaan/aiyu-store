package com.aiyu.store.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.aiyu.store.R
import com.aiyu.store.data.Store
import com.aiyu.store.data.fullUrl
import kotlinx.coroutines.delay

private fun clock(ms: Long) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)

/** The launch video of an app, straight from its repository on GitHub. */
@Composable
fun VideoScreen(store: Store, place: Place.Video, onClose: () -> Unit) {
    val video = remember { store.kept(place.id)?.video?.let(::fullUrl) }
    if (video == null) {
        LaunchedEffect(Unit) { onClose() } // the process was started again and has not loaded the page
        return
    }
    val context = LocalContext.current
    val links = LocalUriHandler.current
    var at by rememberSaveable { mutableLongStateOf(0) }
    var playing by remember { mutableStateOf(true) }
    var waiting by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var length by remember { mutableLongStateOf(0) }
    var dragged by remember { mutableFloatStateOf(-1f) }
    var controls by remember { mutableStateOf(true) }
    val player = remember {
        ExoPlayer.Builder(context)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build().apply {
                setMediaItem(MediaItem.fromUri(video), at)
                prepare()
            }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
                waiting = player.playbackState == Player.STATE_BUFFERING
                length = player.duration.coerceAtLeast(0)
                if (player.playbackState == Player.STATE_ENDED) controls = true
            }

            override fun onPlayerError(error: PlaybackException) {
                failed = true
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LifecycleStartEffect(player) {
        player.play()
        onStopOrDispose { player.pause() }
    }
    LaunchedEffect(playing) {
        while (true) {
            at = player.currentPosition
            if (!playing) break
            delay(200)
        }
    }
    LaunchedEffect(controls, playing, dragged) {
        if (controls && playing && dragged < 0) {
            delay(3000)
            controls = false
        }
    }
    val window = LocalView.current
    DisposableEffect(playing) {
        window.keepScreenOn = playing
        onDispose { window.keepScreenOn = false }
    }

    val showControls = stringResource(R.string.video_controls)
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .clickable(remember { MutableInteractionSource() }, null, onClickLabel = showControls) { controls = !controls },
        Alignment.Center,
    ) {
        ContentFrame(player, Modifier.sharedThing("video/${place.id}").fillMaxSize(), surfaceType = SURFACE_TYPE_TEXTURE_VIEW)
        when {
            failed -> Column(Modifier.padding(32.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                Text(stringResource(R.string.video_failed), color = Color.White)
                Button({ links.openUri(video.replace("/raw/", "/blob/")) }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.video_browser)) }
            }
            waiting -> LoadingIndicator(Modifier.size(80.dp))
        }
        AnimatedVisibility(controls && !failed, Modifier.align(Alignment.BottomCenter), fadeIn(), fadeOut()) {
            Row(
                Modifier.safeDrawingPadding().padding(16.dp).widthIn(max = 640.dp).fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.extraLarge).padding(12.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                FilledIconButton(
                    {
                        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                        if (playing) player.pause() else player.play()
                    },
                    modifier = Modifier.size(56.dp), shapes = IconButtonDefaults.shapes(),
                ) { Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, stringResource(if (playing) R.string.video_pause else R.string.video_play)) }
                val position = stringResource(R.string.video_position)
                val time = "${clock(at)} / ${clock(length)}"
                Slider(
                    if (dragged >= 0) dragged else if (length > 0) (at.toFloat() / length).coerceIn(0f, 1f) else 0f,
                    { dragged = it },
                    Modifier.weight(1f).semantics {
                        contentDescription = position
                        stateDescription = time
                    },
                    onValueChangeFinished = {
                        at = (dragged * length).toLong()
                        player.seekTo(at)
                        dragged = -1f
                    },
                )
                Text(time, style = MaterialTheme.typography.labelMedium)
            }
        }
        // Always there, also for those who do not see the picture.
        FilledTonalIconButton(onClose, modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(12.dp), shapes = IconButtonDefaults.shapes()) {
            Icon(Icons.Rounded.Close, stringResource(R.string.close))
        }
    }
}
