package com.aiyu.store.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aiyu.store.R
import com.aiyu.store.data.App
import com.aiyu.store.data.Load
import com.aiyu.store.data.Status
import com.aiyu.store.data.Store
import com.aiyu.store.data.categoryName
import kotlinx.coroutines.launch

const val HOME = "home"
private const val FEATURE = "feature"
private const val FOUND = "found"
private const val MINE = "mine"

private const val APPS = 0
private const val SEARCH = 1
const val LIBRARY = 2

/** The newest first, everywhere. */
fun inOrder(apps: List<App>) = apps.sortedByDescending { it.updatedAt }

@Composable
fun MainScreen(store: Store, tab: MutableIntState, onOpen: (String, String) -> Unit) {
    val apps by store.catalog.collectAsStateWithLifecycle()
    val installed by store.installed.collectAsStateWithLifecycle()
    val channels by store.channels.collectAsStateWithLifecycle()
    val ordered = remember(apps) { inOrder(apps) }
    val updates = remember(ordered, installed, channels) { ordered.filter { Store.view(it, installed[it.id], channels[it.id]).status == Status.Update } }
    val saved = rememberSaveableStateHolder()

    val tabs = remember(updates.size) {
        listOf(
            NavTab(R.string.tab_apps, Icons.Outlined.Apps, Icons.Rounded.Apps),
            NavTab(R.string.tab_search, Icons.Outlined.Search, Icons.Rounded.Search),
            NavTab(R.string.tab_library, Icons.Outlined.Widgets, Icons.Rounded.Widgets, updates.size),
        )
    }
    val threshold = with(LocalDensity.current) { 8.dp.toPx() }
    val scrolled = remember(threshold) { ScrolledAway(threshold) }
    LaunchedEffect(tab.intValue) { scrolled.away = false }

    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        val wide = maxWidth >= 600.dp
        val columns = if (maxWidth >= 840.dp) 2 else 1
        // The bar floats over the lists, so they end above it.
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp + if (wide) 0.dp else FloatingNavBarSpec.ExpandedTotalHeight
        Row(Modifier.fillMaxSize()) {
            if (wide) FloatingNavRail(tabs, tab.intValue, { tab.intValue = it })
            Box(Modifier.weight(1f).nestedScroll(scrolled)) {
                val slide = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
                AnimatedContent(
                    tab.intValue, Modifier.fillMaxSize(),
                    transitionSpec = {
                        val way = if (targetState > initialState) 1 else -1
                        (slideInHorizontally(slide) { it / 5 * way } + fadeIn()) togetherWith (slideOutHorizontally(slide) { -it / 5 * way } + fadeOut())
                    },
                    label = "tab",
                ) { shown ->
                    saved.SaveableStateProvider(shown) {
                        when (shown) {
                            APPS -> Home(store, ordered.filter { it.forAndroid }, ordered.filter { !it.forAndroid }, columns, bottom, this, { tab.intValue = SEARCH }, onOpen)
                            SEARCH -> Search(store, ordered, columns, bottom, this, onOpen)
                            else -> Library(store, ordered.filter { it.id in installed }, updates, columns, bottom, { tab.intValue = APPS }, onOpen)
                        }
                    }
                }
                if (!wide) FloatingNavBar(tabs, tab.intValue, scrolled.away, { tab.intValue = it }, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

/** The list every tab is made of: pull to refresh, and nothing under the status bar. */
@Composable
private fun Page(store: Store, columns: Int, bottom: Dp, content: LazyGridScope.() -> Unit) {
    val scope = rememberCoroutineScope()
    var pulling by remember { mutableStateOf(false) }
    val pull = rememberPullToRefreshState()
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    PullToRefreshBox(
        pulling,
        {
            scope.launch {
                pulling = true
                store.refresh()
                pulling = false
            }
        },
        Modifier.fillMaxSize(), pull,
        indicator = { PullToRefreshDefaults.LoadingIndicator(pull, pulling, Modifier.align(Alignment.TopCenter).padding(top = top)) },
    ) {
        LazyVerticalGrid(
            GridCells.Fixed(columns), Modifier.fillMaxHeight().widthIn(max = 1040.dp).align(Alignment.TopCenter), rememberLazyGridState(),
            contentPadding = PaddingValues(16.dp, top + 16.dp, 16.dp, bottom),
            verticalArrangement = Arrangement.spacedBy(if (columns == 1) 3.dp else 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(MaterialTheme.colorScheme.surface.copy(alpha = .92f)))
    }
}

private fun LazyGridScope.full(key: String, content: @Composable () -> Unit) = item(key, { GridItemSpan(maxLineSpan) }) { content() }

private fun LazyGridScope.rows(store: Store, apps: List<App>, from: String, columns: Int, onOpen: (String, String) -> Unit) =
    itemsIndexed(apps, { _, app -> "$from/${app.id}" }) { i, app ->
        AppRow(store, app, from, groupShape(i, apps.size, columns == 1), onOpen, Modifier.animateItem())
    }

@Composable
private fun Title(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(4.dp, 28.dp, 4.dp, 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)

@Composable
private fun Home(store: Store, apps: List<App>, others: List<App>, columns: Int, bottom: Dp, scene: AnimatedVisibilityScope, onSearch: () -> Unit, onOpen: (String, String) -> Unit) {
    val load by store.load.collectAsStateWithLifecycle()
    val categories = remember(apps) { apps.map { it.category }.distinct().sorted() }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = remember(apps, category) { apps.filter { category == null || it.category == category } }
    val scope = rememberCoroutineScope()
    Page(store, columns, bottom) {
        full("title") { Text(stringResource(R.string.app_name), Modifier.padding(4.dp, 12.dp, 4.dp, 16.dp).semantics { heading() }, style = MaterialTheme.typography.displaySmall) }
        full("search") {
            Surface(onSearch, Modifier.fillMaxWidth().height(56.dp).sharedSurface("search", CircleShape, scene), shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.search_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        if (load == Load.Offline) full("offline") { Offline() }
        if (apps.isEmpty()) {
            full("empty") {
                Box(Modifier.fillMaxWidth().height(360.dp), Alignment.Center) {
                    if (load == Load.Failed) Hint(Icons.Rounded.CloudOff, stringResource(R.string.load_failed), stringResource(R.string.retry)) { scope.launch { store.refresh() } }
                    else LoadingIndicator(Modifier.size(72.dp))
                }
            }
            return@Page
        }
        full("new") { Title(stringResource(R.string.new_and_updated)) }
        full("features") { Features(apps.take(8), onOpen) }
        full("all") { Title(stringResource(R.string.all_apps)) }
        if (categories.size > 1) full("categories") {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 10.dp), Arrangement.spacedBy(6.dp)) {
                (listOf(null) + categories).forEach { one ->
                    ToggleButton(category == one, { category = one }) { Text(one?.let(::categoryName) ?: stringResource(R.string.category_all)) }
                }
            }
        }
        rows(store, shown, HOME, columns, onOpen)
        if (others.isNotEmpty()) {
            full("others") {
                Column(Modifier.padding(bottom = 12.dp)) {
                    Title(stringResource(R.string.others))
                    Text(stringResource(R.string.others_text), Modifier.padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            rows(store, others, HOME, columns, onOpen)
        }
    }
}

/** What changed last, large and in the colours of each app. */
@Composable
private fun Features(apps: List<App>, onOpen: (String, String) -> Unit) {
    HorizontalMultiBrowseCarousel(rememberCarouselState { apps.size }, 220.dp, Modifier.fillMaxWidth().height(220.dp), itemSpacing = 8.dp) { i ->
        val app = apps.getOrNull(i) ?: return@HorizontalMultiBrowseCarousel
        AppTheme(app.color) {
            val item = carouselItemDrawInfo
            // The content is laid out for the full width and only masked, so it has to follow what is visible of the card.
            fun open(): Float = if (item.maxSize <= 0f) 1f else ((item.size / item.maxSize - .7f) / .3f).coerceIn(0f, 1f)
            Box(
                Modifier.fillMaxSize().maskClip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.primaryContainer)
                    .semantics(mergeDescendants = true) { contentDescription = "${app.name}, ${app.tagline}" }.clickable(role = Role.Button) { onOpen(app.id, FEATURE) },
            ) {
                Box(
                    Modifier.align(Alignment.Center).graphicsLayer {
                        val fit = if (item.size <= 0f) 1f else (item.size / (size.width + 20.dp.toPx())).coerceIn(.3f, 1f)
                        scaleX = fit
                        scaleY = fit
                        translationY = -32.dp.toPx() * open()
                    }.size(116.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = .22f), featureShapes[i % featureShapes.size].toShape()),
                    Alignment.Center,
                ) { AppIcon(app, 68.dp, Modifier.sharedThing("icon/$FEATURE/${app.id}")) }
                Column(Modifier.align(Alignment.BottomStart).graphicsLayer { translationX = item.maskRect.left; alpha = open() }.padding(18.dp, 14.dp).clearAndSetSemantics {}) {
                    Text(app.name, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(app.tagline, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private val featureShapes = listOf(MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.SoftBurst, MaterialShapes.Cookie6Sided, MaterialShapes.Sunny, MaterialShapes.Clover8Leaf)

@Composable
private fun Offline() {
    Surface(Modifier.padding(top = 12.dp).fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.tertiaryContainer) {
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Icon(Icons.Rounded.CloudOff, null)
            Text(stringResource(R.string.offline), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Says why there is nothing, and what to do. */
@Composable
fun Hint(icon: ImageVector, text: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(24.dp), Arrangement.spacedBy(20.dp), Alignment.CenterHorizontally) {
        Box(Modifier.size(112.dp).background(MaterialTheme.colorScheme.secondaryContainer, MaterialShapes.Cookie9Sided.toShape()), Alignment.Center) {
            Icon(icon, null, Modifier.size(44.dp), MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        if (action != null) Button(onAction, shapes = ButtonDefaults.shapes()) { Text(action) }
    }
}

@Composable
private fun Search(store: Store, apps: List<App>, columns: Int, bottom: Dp, scene: AnimatedVisibilityScope, onOpen: (String, String) -> Unit) {
    val field = rememberTextFieldState()
    val focus = remember { FocusRequester() }
    var asked by rememberSaveable { mutableStateOf(false) }
    // The keyboard comes up on arrival, not again on the way back from an app.
    LaunchedEffect(Unit) {
        if (!asked) focus.requestFocus()
        asked = true
    }
    val query = field.text.trim().toString()
    val found = remember(apps, query) {
        val words = query.lowercase().split(' ').filter { it.isNotEmpty() }
        apps.filter { app -> "${app.name} ${app.tagline} ${categoryName(app.category)}".lowercase().let { text -> words.all { it in text } } }
            .sortedWith(compareByDescending<App> { it.forAndroid }.thenByDescending { it.name.startsWith(query, ignoreCase = true) })
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        TextField(
            field, Modifier.padding(16.dp, WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 16.dp, 16.dp, 0.dp).fillMaxWidth().widthIn(max = 1040.dp)
                .sharedSurface("search", CircleShape, scene).focusRequester(focus),
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = if (field.text.isEmpty()) null else ({ IconButton({ field.clearText() }, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Close, stringResource(R.string.search_clear)) } }),
            lineLimits = TextFieldLineLimits.SingleLine, shape = CircleShape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            ),
        )
        if (found.isEmpty() && query.isNotEmpty()) {
            Hint(Icons.Rounded.Search, stringResource(R.string.search_none, query))
        } else {
            LazyVerticalGrid(
                GridCells.Fixed(columns), Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, bottom),
                verticalArrangement = Arrangement.spacedBy(if (columns == 1) 3.dp else 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) { rows(store, found, FOUND, columns, onOpen) }
        }
    }
}

@Composable
private fun Library(store: Store, mine: List<App>, updates: List<App>, columns: Int, bottom: Dp, onBrowse: () -> Unit, onOpen: (String, String) -> Unit) {
    val jobs by store.jobs.collectAsStateWithLifecycle()
    val installed by store.installed.collectAsStateWithLifecycle()
    val channels by store.channels.collectAsStateWithLifecycle()
    val catalog by store.catalog.collectAsStateWithLifecycle()
    val install = LocalInstall.current
    // A first installation belongs here as well while it runs.
    val coming = catalog.filter { it.id in jobs && it.id !in installed }
    val rest = mine - updates.toSet()
    Page(store, columns, bottom) {
        full("title") { Text(stringResource(R.string.tab_library), Modifier.padding(4.dp, 12.dp, 4.dp, 16.dp).semantics { heading() }, style = MaterialTheme.typography.displaySmall) }
        if (mine.isEmpty() && coming.isEmpty()) {
            full("empty") { Hint(Icons.Rounded.Widgets, stringResource(R.string.library_empty), stringResource(R.string.library_browse), onBrowse) }
            return@Page
        }
        full("state") {
            val open = updates.filter { it.id !in jobs }
            val busy = jobs.values.filter { it.active }
            Surface(Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
                Column(Modifier.padding(20.dp), Arrangement.spacedBy(16.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(56.dp).background(MaterialTheme.colorScheme.primary, MaterialShapes.Cookie9Sided.toShape()), Alignment.Center) {
                            Icon(if (updates.isEmpty() && busy.isEmpty()) Icons.Rounded.Check else Icons.Rounded.Download, null, tint = MaterialTheme.colorScheme.onPrimary)
                        }
                        Text(
                            when {
                                busy.isNotEmpty() -> stringResource(R.string.downloading)
                                updates.isEmpty() -> stringResource(R.string.library_fresh)
                                else -> pluralStringResource(R.plurals.updates_ready, updates.size, updates.size)
                            },
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                    if (busy.isNotEmpty()) {
                        val done by animateFloatAsState(busy.map { it.done }.average().toFloat(), MaterialTheme.motionScheme.slowEffectsSpec(), label = "all")
                        LinearWavyProgressIndicator({ done }, Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.primary.copy(alpha = .24f))
                    }
                    if (open.isNotEmpty()) {
                        val height = ButtonDefaults.MediumContainerHeight
                        Button({ open.forEach { install(Store.view(it, installed[it.id], channels[it.id])) } }, modifier = Modifier.fillMaxWidth().heightIn(min = height), shapes = ButtonDefaults.shapesFor(height)) {
                            Text(stringResource(if (open.size == 1) R.string.update else R.string.update_all), style = ButtonDefaults.textStyleFor(height))
                        }
                    }
                }
            }
        }
        if (coming.isNotEmpty() || updates.isNotEmpty()) {
            full("updates") { Title(stringResource(R.string.channel_updates)) }
            rows(store, coming + updates, MINE, columns, onOpen)
        }
        if (rest.isNotEmpty()) {
            full("installed") { Title(stringResource(R.string.installed)) }
            rows(store, rest, MINE, columns, onOpen)
        }
    }
}
