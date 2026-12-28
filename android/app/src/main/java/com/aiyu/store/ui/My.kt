package com.aiyu.store.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aiyu.store.BuildConfig
import com.aiyu.store.R
import com.aiyu.store.data.Channel
import com.aiyu.store.data.Load
import com.aiyu.store.data.Status
import com.aiyu.store.data.Store
import com.aiyu.store.data.View
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The store itself, with its update if there is one. */
@Composable
fun rememberOwn(store: Store): View? {
    val apps by store.catalog.collectAsStateWithLifecycle()
    val channels by store.channels.collectAsStateWithLifecycle()
    return remember(apps, channels) { store.own(apps, channels) }
}

/** What a version of the store brings, as HTML. Empty without notes, null while they load. */
@Composable
private fun rememberNotes(store: Store, version: String): String? {
    var page by remember { mutableStateOf(store.kept(store.self)) }
    var asked by remember { mutableStateOf(false) }
    LaunchedEffect(version) {
        try {
            page = store.page(store.self)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) { // no network
        }
        asked = true
    }
    return page?.releases?.find { it.version == version }?.notesHtml ?: if (asked) "" else null
}

/** Offers a new version of the store once at the start, as Domus does, over the lists only. "Later" counts for that version. */
@Composable
fun OwnOffer(store: Store, here: Boolean, onUpdate: () -> Unit) {
    val load by store.load.collectAsStateWithLifecycle()
    val own = rememberOwn(store)
    val install = LocalInstall.current
    var asked by rememberSaveable { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(load) {
        if (load != Load.Ready || asked) return@LaunchedEffect
        asked = true
        open = own?.build != null && own.build.version != store.skipped
    }
    val build = own?.build
    if (!open || !here || build == null) return
    AlertDialog(
        onDismissRequest = { open = false },
        icon = { Icon(Icons.Rounded.SystemUpdate, null) },
        title = { Text(stringResource(R.string.own_ready, build.version)) },
        text = {
            // Long notes scroll inside the dialog, so its buttons stay in reach.
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.own_restart, store.version.version))
                rememberNotes(store, build.version)?.takeIf { it.isNotBlank() }?.let { Long(stringResource(R.string.whats_new, build.version), it, 8) }
            }
        },
        confirmButton = {
            Button({
                open = false
                onUpdate()
                install(own)
            }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.update)) }
        },
        dismissButton = {
            TextButton({
                store.skipped = build.version
                open = false
            }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.later)) }
        },
    )
}

/** The last tab belongs to the maker. One row leads to the update of the store. */
@Composable
fun My(store: Store, own: View?, bottom: Dp, onUpdate: () -> Unit) = Page(store, 1, bottom) {
    full("title") { Text(stringResource(R.string.tab_my), Modifier.padding(4.dp, 12.dp, 4.dp, 16.dp).semantics { heading() }, style = MaterialTheme.typography.displaySmall) }
    full("maker") { Maker() }
    full("update") {
        val build = own?.build
        Surface(onUpdate, Modifier.padding(top = 28.dp).fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = if (build != null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
            Row(Modifier.padding(20.dp, 16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Icon(Icons.Rounded.SystemUpdate, null)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.app_update), style = MaterialTheme.typography.titleMedium)
                    Text(if (build != null) stringResource(R.string.own_ready, build.version) else stringResource(R.string.own_have, store.version.version), style = MaterialTheme.typography.bodyMedium)
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
            }
        }
    }
}

/** The store itself: its version, its channel and what is new. The apps get their updates in the library. */
@Composable
fun UpdateScreen(store: Store, onBack: () -> Unit) {
    val own = rememberOwn(store)
    val channels by store.channels.collectAsStateWithLifecycle()
    val shown = own?.build?.version ?: store.version.version
    val notes = if (own == null) "" else rememberNotes(store, shown)
    Page(store, 1, WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp) {
        full("title") {
            Row(Modifier.padding(bottom = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                FilledTonalIconButton(onBack, shapes = IconButtonDefaults.shapes()) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
                Text(stringResource(R.string.app_update), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            }
        }
        full("own") { OwnCard(store, own) }
        if (own != null) {
            full("channel") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Title(stringResource(R.string.own_channel))
                    ChannelChoice(Channel.entries, store.ownChannel(channels)) { store.follow(store.self, it) }
                    Text(stringResource(R.string.channel_text), Modifier.padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (notes != null) full("notes") {
                if (notes.isBlank()) Text(stringResource(R.string.own_no_notes), Modifier.padding(4.dp, 28.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else Long(stringResource(R.string.whats_new, shown), notes, 16, Modifier.padding(4.dp, 28.dp))
            }
        }
    }
}

@Composable
private fun OwnCard(store: Store, own: View?) {
    val jobs by store.jobs.collectAsStateWithLifecycle()
    val problems by store.problems.collectAsStateWithLifecycle()
    val load by store.load.collectAsStateWithLifecycle()
    val install = LocalInstall.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    val build = own?.build
    val work = jobs[store.self]
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()), shape = MaterialTheme.shapes.extraLarge,
        color = if (build != null) colors.primaryContainer else colors.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(20.dp), Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).background(colors.primary, MaterialShapes.Cookie9Sided.toShape()), Alignment.Center) {
                    Icon(if (build != null) Icons.Rounded.SystemUpdate else Icons.Rounded.Check, null, tint = colors.onPrimary)
                }
                Column {
                    Text(
                        when {
                            build != null -> stringResource(R.string.own_ready, build.version)
                            checking || load == Load.Loading -> stringResource(R.string.own_checking)
                            load != Load.Ready -> stringResource(R.string.own_failed)
                            own == null && BuildConfig.DEBUG -> stringResource(R.string.own_development)
                            else -> stringResource(R.string.own_fresh)
                        },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(stringResource(R.string.own_have, store.version.version), style = MaterialTheme.typography.bodyMedium)
                }
            }
            problems[store.self]?.let { Text(it, color = colors.error) }
            val height = ButtonDefaults.MediumContainerHeight
            when {
                own != null && work != null -> PageAction(store, own, work)
                own != null && build != null -> Button({ install(own) }, modifier = Modifier.fillMaxWidth().heightIn(min = height), shapes = ButtonDefaults.shapesFor(height)) {
                    Text(stringResource(R.string.update), style = ButtonDefaults.textStyleFor(height))
                }
                else -> OutlinedButton(
                    {
                        scope.launch {
                            checking = true
                            store.refresh()
                            checking = false
                        }
                    },
                    enabled = !checking, modifier = Modifier.fillMaxWidth(), shapes = ButtonDefaults.shapes(),
                ) { Text(stringResource(R.string.check_now)) }
            }
        }
    }
}
