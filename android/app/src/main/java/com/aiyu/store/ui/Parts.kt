package com.aiyu.store.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Size
import com.aiyu.store.R
import com.aiyu.store.data.App
import com.aiyu.store.data.Channel
import com.aiyu.store.data.Notices
import com.aiyu.store.data.Phase
import com.aiyu.store.data.Status
import com.aiyu.store.data.Store
import com.aiyu.store.data.View
import com.aiyu.store.data.Work
import com.aiyu.store.data.mediaUrl

/** Starts an installation, after what Android wants to know first. */
val LocalInstall = staticCompositionLocalOf<(View) -> Unit> { {} }

/** Installing needs a switch in Android's settings, once. The store explains it and goes on afterwards. */
@Composable
fun InstallGate(store: Store, content: @Composable () -> Unit) {
    val context = LocalContext.current
    var waiting by remember { mutableStateOf<List<View>>(emptyList()) }
    val notices = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun start(view: View) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !Notices.allowed(context)) notices.launch(Manifest.permission.POST_NOTIFICATIONS)
        store.install(view)
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val views = waiting
        waiting = emptyList()
        if (context.packageManager.canRequestPackageInstalls()) views.forEach(::start)
    }
    CompositionLocalProvider(
        LocalInstall provides { view -> if (context.packageManager.canRequestPackageInstalls()) start(view) else waiting = waiting + view },
        content = content,
    )
    if (waiting.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { waiting = emptyList() },
            icon = { Icon(Icons.Rounded.Security, null) },
            title = { Text(stringResource(R.string.allow_title)) },
            text = { Text(stringResource(R.string.allow_text)) },
            confirmButton = {
                Button(onClick = { settings.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())) }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.allow_open))
                }
            },
            dismissButton = { TextButton(onClick = { waiting = emptyList() }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** An app as the store knows it now. */
@Composable
fun rememberView(store: Store, app: App): View {
    val installed by store.installed.collectAsStateWithLifecycle()
    val channels by store.channels.collectAsStateWithLifecycle()
    return remember(app, installed[app.id], channels[app.id]) { Store.view(app, installed[app.id], channels[app.id]) }
}

@Composable
fun channelName(channel: Channel) = stringResource(
    when (channel) {
        Channel.Stable -> R.string.channel_stable
        Channel.Beta -> R.string.channel_beta
        Channel.Alpha -> R.string.channel_alpha
    },
)

/** The icon of an app. While it is on its way, it draws back and the progress runs around it as a wave. */
@Composable
fun AppIcon(app: App, size: Dp, modifier: Modifier = Modifier, work: Work? = null, finished: Boolean = false) {
    val motion = MaterialTheme.motionScheme
    val scale by animateFloatAsState(if (work == null) 1f else 0.6f, motion.slowSpatialSpec(), label = "icon")
    val pop = remember { Animatable(1f) }
    LaunchedEffect(finished) {
        if (!finished) return@LaunchedEffect
        pop.snapTo(0.7f)
        pop.animateTo(1f, spring(Spring.DampingRatioHighBouncy, Spring.StiffnessLow))
    }
    Box(modifier.size(size), Alignment.Center) {
        AnimatedVisibility(work != null, enter = fadeIn() + scaleIn(motion.defaultSpatialSpec(), 0.6f), exit = fadeOut() + scaleOut()) {
            val done by animateFloatAsState(work?.done ?: 1f, motion.slowEffectsSpec(), label = "done")
            if (work?.phase == Phase.Download) CircularWavyProgressIndicator({ done }, Modifier.fillMaxSize())
            else CircularWavyProgressIndicator(Modifier.fillMaxSize())
        }
        val shape = RoundedCornerShape(23)
        Box(
            Modifier.fillMaxSize().graphicsLayer { scaleX = scale * pop.value; scaleY = scaleX }.clip(shape).background(if (app.icon == null) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),
            Alignment.Center,
        ) {
            if (app.icon != null) {
                // One size for every place, so that the picture is in memory when the icon arrives on the next screen.
                val context = LocalContext.current
                val url = mediaUrl(app.icon)
                AsyncImage(remember(url) { ImageRequest.Builder(context).data(url).size(Size.ORIGINAL).memoryCacheKey(url).placeholderMemoryCacheKey(url).build() }, null, Modifier.fillMaxSize())
            }
            else Text(app.name.take(1), color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.titleLarge)
        }
    }
}

/** What the app is doing, in words. */
@Composable
fun workText(view: View, work: Work): String = when (work.phase) {
    Phase.Waiting -> stringResource(R.string.phase_waiting)
    Phase.Download -> stringResource(R.string.phase_download, (work.done * 100).toInt(), size(view.artifact?.size ?: 0))
    Phase.Check -> stringResource(R.string.phase_check)
    Phase.Install -> stringResource(R.string.phase_install)
    Phase.Confirm -> stringResource(R.string.phase_confirm)
}

@Composable
fun size(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

@Composable
private fun rememberOpen(store: Store, id: String): () -> Unit {
    val context = LocalContext.current
    return {
        try {
            store.launchIntent(id)?.let(context::startActivity)
        } catch (_: ActivityNotFoundException) { // uninstalled a moment ago
        }
    }
}

/** The one action of a row: install, update or open, and cancel while it runs. */
@Composable
fun RowAction(store: Store, view: View, work: Work?) {
    val install = LocalInstall.current
    val open = rememberOpen(store, view.app.id)
    val touch = LocalHapticFeedback.current
    val context = LocalContext.current
    AnimatedContent(
        when {
            work?.phase == Phase.Confirm -> "confirm"
            work != null -> "work"
            else -> view.status.name
        },
        transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.8f)) togetherWith (fadeOut() + scaleOut(targetScale = 0.8f)) using SizeTransform(clip = false) },
        contentAlignment = Alignment.CenterEnd, label = "action",
    ) { shown ->
        fun start() {
            touch.performHapticFeedback(HapticFeedbackType.ContextClick)
            install(view)
        }
        when (shown) {
            "confirm" -> Button({ work?.ask?.let(context::startActivity) }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.resume)) }
            "work" -> FilledTonalIconButton({ store.cancel(view.app.id) }, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel)) }
            Status.Install.name -> FilledTonalButton(::start, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.install)) }
            Status.Update.name -> Button(::start, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.update)) }
            Status.Web.name -> {
                val links = LocalUriHandler.current
                TextButton({ view.app.web?.let(links::openUri) }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.open))
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.in_browser), Modifier.padding(start = 6.dp).size(16.dp))
                }
            }
            Status.Open.name -> TextButton(open, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.open)) }
        }
    }
}

/** The large action of an app's page. It turns into the progress and back. */
@Composable
fun PageAction(store: Store, view: View, work: Work?, modifier: Modifier = Modifier) {
    val install = LocalInstall.current
    val open = rememberOpen(store, view.app.id)
    val touch = LocalHapticFeedback.current
    val context = LocalContext.current
    val links = LocalUriHandler.current
    val height = ButtonDefaults.MediumContainerHeight
    AnimatedContent(work != null, modifier.fillMaxWidth(), transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.92f)) togetherWith (fadeOut() + scaleOut(targetScale = 0.92f)) }, label = "action") { working ->
        if (working) {
            val now = work ?: Work(Phase.Install, 1f)
            Row(Modifier.heightIn(min = height), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(10.dp)) {
                    val done by animateFloatAsState(now.done, MaterialTheme.motionScheme.slowEffectsSpec(), label = "done")
                    if (now.phase == Phase.Download) LinearWavyProgressIndicator({ done }, Modifier.fillMaxWidth())
                    else LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        workText(view, now), style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant,
                        // The percentage would be read without an end; the phases are enough.
                        modifier = if (now.phase == Phase.Download) Modifier else Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                if (now.ask != null) Button({ context.startActivity(now.ask) }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.resume)) }
                else FilledTonalIconButton({ store.cancel(view.app.id) }, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel)) }
            }
        } else {
            val label = stringResource(
                when (view.status) {
                    Status.Install -> R.string.install
                    Status.Update -> R.string.update
                    Status.Open -> R.string.open
                    Status.Web -> R.string.open_web
                    Status.Unavailable -> R.string.unavailable
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (view.status == Status.Update) {
                    FilledTonalButton(open, modifier = Modifier.weight(1f).heightIn(min = height), shapes = ButtonDefaults.shapesFor(height)) { Text(stringResource(R.string.open), style = ButtonDefaults.textStyleFor(height)) }
                }
                Button(
                    {
                        touch.performHapticFeedback(HapticFeedbackType.ContextClick)
                        when (view.status) {
                            Status.Open -> open()
                            Status.Web -> view.app.web?.let(links::openUri)
                            else -> install(view)
                        }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = height), enabled = view.status != Status.Unavailable, shapes = ButtonDefaults.shapesFor(height),
                ) { Text(label, style = ButtonDefaults.textStyleFor(height)) }
            }
        }
    }
}

/** The corners of a row in a group: large where the group ends, small between rows. */
fun groupShape(index: Int, count: Int, single: Boolean): Shape {
    val large = 24.dp
    val small = 6.dp
    if (!single) return RoundedCornerShape(large)
    val top = if (index == 0) large else small
    val bottom = if (index == count - 1) large else small
    return RoundedCornerShape(top, top, bottom, bottom)
}

/** One app in a list. [from] names the list, see [Place.App]. */
@Composable
fun AppRow(store: Store, app: App, from: String, shape: Shape, onOpen: (String, String) -> Unit, modifier: Modifier = Modifier) {
    val view = rememberView(store, app)
    val jobs by store.jobs.collectAsStateWithLifecycle()
    val problems by store.problems.collectAsStateWithLifecycle()
    val finished by store.finished.collectAsStateWithLifecycle()
    val work = jobs[app.id]
    val problem = problems[app.id]
    Surface(
        onClick = { onOpen(app.id, from) }, shape = shape, color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.sharedSurface("card/$from/${app.id}", shape),
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            AppIcon(app, 60.dp, Modifier.sharedThing("icon/$from/${app.id}"), work, finished == app.id)
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                // In a narrow row the tag goes below the name, instead of cutting it off.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    Text(app.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (view.build != null && view.build.channel != Channel.Stable) ChannelTag(view.build.channel)
                }
                val text = when {
                    work != null -> workText(view, work)
                    problem != null -> problem
                    view.status == Status.Update -> stringResource(R.string.version_step, view.installed!!.version, view.build!!.version)
                    else -> app.tagline
                }
                Text(
                    text, style = MaterialTheme.typography.bodyMedium, maxLines = if (problem != null && work == null) 5 else 2, overflow = TextOverflow.Ellipsis,
                    color = if (problem != null && work == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!app.forAndroid) Text(app.runsOn, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            RowAction(store, view, work)
        }
    }
}

@Composable
fun ChannelTag(channel: Channel) {
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.tertiaryContainer) {
        Text(channelName(channel), Modifier.padding(horizontal = 6.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall)
    }
}
