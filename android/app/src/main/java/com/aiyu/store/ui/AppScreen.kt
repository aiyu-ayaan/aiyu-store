package com.aiyu.store.ui

import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.aiyu.store.R
import com.aiyu.store.data.ANDROID
import com.aiyu.store.data.AppPage
import com.aiyu.store.data.Channel
import com.aiyu.store.data.Screenshot
import com.aiyu.store.data.Status
import com.aiyu.store.data.Store
import com.aiyu.store.data.mediaUrl
import kotlinx.coroutines.CancellationException
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The screenshots of this platform, or of any when there are none. */
private fun shots(page: AppPage): List<Screenshot> = page.screenshots.filter { it.platform == ANDROID }.ifEmpty { page.screenshots }

private fun day(time: String): String = runCatching { OffsetDateTime.parse(time).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) }.getOrDefault("")

@Composable
fun AppScreen(store: Store, place: Place.App, onBack: () -> Unit, onShot: (Int) -> Unit) {
    val apps by store.catalog.collectAsStateWithLifecycle()
    val app = apps.find { it.id == place.id }
    if (app == null) {
        // Taken out of the store while the page was open.
        LaunchedEffect(apps) { if (apps.isNotEmpty()) onBack() }
        return
    }
    val view = rememberView(store, app)
    val jobs by store.jobs.collectAsStateWithLifecycle()
    val problems by store.problems.collectAsStateWithLifecycle()
    val finished by store.finished.collectAsStateWithLifecycle()
    var page by remember { mutableStateOf(store.kept(app.id)) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(app.id, attempt) {
        failed = false
        try {
            page = store.page(app.id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = page == null
        }
    }
    AppTheme(app.color) {
        Surface(Modifier.fillMaxSize().sharedSurface("card/${place.from}/${app.id}", ScreenShape), color = MaterialTheme.colorScheme.surface) {
            val scroll = rememberScrollState()
            Column(Modifier.verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
                // The field of colour behind the icon, up to the edge of the screen.
                Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer), Alignment.Center) {
                    Box(Modifier.statusBarsPadding().padding(top = 12.dp, bottom = 28.dp).size(208.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = .2f), MaterialShapes.Cookie9Sided.toShape()), Alignment.Center) {
                        AppIcon(app, 116.dp, Modifier.sharedThing("icon/${place.from}/${app.id}"), jobs[app.id], finished == app.id)
                    }
                }
                Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(20.dp, 24.dp, 20.dp, 0.dp), Arrangement.spacedBy(20.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(app.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall)
                        Text(app.tagline, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (view.build != null) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(3.dp)) {
                        val facts = listOf(R.string.fact_version to view.build.version, R.string.fact_size to size(view.artifact?.size ?: 0), R.string.fact_updated to day(view.build.publishedAt))
                        facts.forEachIndexed { i, (label, value) -> Fact(stringResource(label), value, i, facts.size, Modifier.weight(1f)) }
                    }
                    PageAction(store, view, jobs[app.id])
                    Text(stringResource(R.string.runs_on, app.runsOn), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    problems[app.id]?.let {
                        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.errorContainer) { Text(it, Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodyMedium) }
                    }
                }
                val now = page
                when {
                    now != null -> Details(store, view, now, onShot)
                    failed -> Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.page_failed))
                        TextButton({ attempt++ }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.retry)) }
                    }
                    else -> LoadingIndicator(Modifier.padding(40.dp).size(56.dp))
                }
                Box(Modifier.navigationBarsPadding().height(32.dp))
            }
            // The clock stays readable once the field of colour has gone.
            val gone by remember { derivedStateOf { scroll.value > 700 } }
            val veil by animateFloatAsState(if (gone) .92f else 0f, label = "veil")
            Box(Modifier.fillMaxSize(), Alignment.TopStart) {
                Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).graphicsLayer { alpha = veil }.background(MaterialTheme.colorScheme.surface))
                FilledTonalIconButton(onBack, modifier = Modifier.statusBarsPadding().padding(12.dp), shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back))
                }
            }
        }
    }
}

@Composable
private fun Fact(label: String, value: String, index: Int, count: Int, modifier: Modifier) {
    val large = 20.dp
    val small = 6.dp
    val start = if (index == 0) large else small
    val end = if (index == count - 1) large else small
    Surface(modifier, androidx.compose.foundation.shape.RoundedCornerShape(start, end, end, start), MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(14.dp, 12.dp), Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(value, style = MaterialTheme.typography.titleSmall, maxLines = 2)
        }
    }
}

@Composable
private fun ColumnScope.Details(store: Store, view: com.aiyu.store.data.View, page: AppPage, onShot: (Int) -> Unit) {
    val app = view.app
    val context = LocalContext.current
    val links = LocalUriHandler.current
    val pictures = shots(page)
    if (pictures.isNotEmpty()) {
        LazyRow(Modifier.fillMaxWidth().padding(top = 24.dp), rememberLazyListState(), PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(pictures, { _, shot -> shot.url }) { i, shot ->
                AsyncImage(
                    mediaUrl(shot.url), stringResource(R.string.screenshot, i + 1, pictures.size),
                    Modifier.sharedThing("shot/${shot.url}").height(if (shot.height > shot.width) 320.dp else 190.dp).aspectRatio(shot.width.toFloat() / shot.height)
                        .clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer).clickable(role = Role.Image) { onShot(i) },
                    contentScale = ContentScale.Crop,
                )
            }
        }
    }
    Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(20.dp, 28.dp, 20.dp, 0.dp), Arrangement.spacedBy(28.dp)) {
        page.releases.find { it.version == view.build?.version }?.takeIf { it.notesHtml.isNotBlank() }?.let { release ->
            Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.secondaryContainer) {
                Long(stringResource(R.string.whats_new, release.version), release.notesHtml, 8, Modifier.padding(20.dp))
            }
        }
        if (page.descriptionHtml.isNotBlank()) Long(stringResource(R.string.about), page.descriptionHtml, 12)

        val channels = Channel.entries.filter { channel -> app.builds.any { it.platform == ANDROID && it.channel == channel } }
        if (channels.size > 1) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.channel), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.channel_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
            val followed by store.channels.collectAsStateWithLifecycle()
            val chosen = followed[app.id] ?: Channel.Stable
            Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                channels.forEachIndexed { i, channel ->
                    ToggleButton(
                        channel == chosen, { store.follow(app.id, channel) }, Modifier.weight(1f),
                        shapes = when (i) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            channels.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                    ) { Text(channelName(channel)) }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (view.installed != null) Text(stringResource(R.string.installed_version, view.installed.version), color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (app.web != null && view.status != Status.Web) OutlinedButton({ links.openUri(app.web) }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.open_web)) }
                OutlinedButton({ links.openUri("https://github.com/${page.repository}") }, shapes = ButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.Code, null, Modifier.padding(end = 8.dp).size(18.dp))
                    Text(stringResource(R.string.source))
                }
                if (view.installed != null) OutlinedButton({ context.startActivity(Intent(Intent.ACTION_DELETE, "package:${app.id}".toUri())) }, shapes = ButtonDefaults.shapes(), colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Icon(Icons.Rounded.Delete, null, Modifier.padding(end = 8.dp).size(18.dp))
                    Text(stringResource(R.string.uninstall))
                }
            }
        }
    }
}

/** A text from the server. It fades out after about [lines] until one wants more. */
@Composable
private fun Long(title: String, html: String, lines: Int, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val text = remember(html, color) {
        val whole = AnnotatedString.fromHtml(html, TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline)))
        whole.subSequence(0, whole.text.trimEnd().length)
    }
    var open by rememberSaveable { mutableStateOf(false) }
    var cut by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()), Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        val fade = Modifier.heightIn(max = 24.dp * lines).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
            drawContent()
            if (cut) drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - 72.dp.toPx(), size.height), blendMode = BlendMode.DstIn)
        }
        Text(text, if (open) Modifier else fade, style = MaterialTheme.typography.bodyLarge, onTextLayout = { if (!open) cut = it.hasVisualOverflow })
        if (cut) TextButton({ open = !open }, shapes = ButtonDefaults.shapes()) { Text(stringResource(if (open) R.string.less else R.string.more)) }
    }
}

/** The screenshots in full, one beside the other. */
@Composable
fun ShotsScreen(store: Store, place: Place.Shots, onClose: () -> Unit) {
    val pictures = remember { store.kept(place.id)?.let(::shots).orEmpty() }
    if (pictures.isEmpty()) {
        LaunchedEffect(Unit) { onClose() } // the process was started again and has not loaded them
        return
    }
    val pager = rememberPagerState(place.index) { pictures.size }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim)) {
        HorizontalPager(pager, Modifier.fillMaxSize().safeDrawingPadding(), pageSpacing = 16.dp) { i ->
            val shot = pictures[i]
            Box(Modifier.fillMaxSize().padding(16.dp), Alignment.Center) {
                AsyncImage(
                    mediaUrl(shot.url), stringResource(R.string.screenshot, i + 1, pictures.size),
                    (if (i == pager.currentPage) Modifier.sharedThing("shot/${shot.url}") else Modifier).aspectRatio(shot.width.toFloat() / shot.height, matchHeightConstraintsFirst = shot.height > shot.width)
                        .clip(MaterialTheme.shapes.large),
                )
            }
        }
        FilledTonalIconButton(onClose, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp), shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Close, stringResource(R.string.close)) }
    }
}
