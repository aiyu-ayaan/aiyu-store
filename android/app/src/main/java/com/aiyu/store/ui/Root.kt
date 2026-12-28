package com.aiyu.store.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.aiyu.store.data.Store
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Where one is. [App.from] is the list the app was opened from, so that it returns to the same icon. */
sealed interface Place {
    data object Welcome : Place
    data object Main : Place
    data object Update : Place
    data class App(val id: String, val from: String) : Place
    data class Shots(val id: String, val index: Int) : Place
    data class Video(val id: String) : Place
}

private val stackSaver = listSaver<SnapshotStateList<Place>, String>(
    save = { stack ->
        stack.map {
            when (it) {
                Place.Welcome -> "welcome"
                Place.Main -> "main"
                Place.Update -> "update"
                is Place.App -> "app ${it.id} ${it.from}"
                is Place.Shots -> "shots ${it.id} ${it.index}"
                is Place.Video -> "video ${it.id}"
            }
        }
    },
    restore = { saved ->
        saved.map { text ->
            val part = text.split(' ')
            when (part[0]) {
                "app" -> Place.App(part[1], part[2])
                "shots" -> Place.Shots(part[1], part[2].toInt())
                "video" -> Place.Video(part[1])
                "main" -> Place.Main
                "update" -> Place.Update
                else -> Place.Welcome
            }
        }.let { mutableStateListOf(*it.toTypedArray()) }
    },
)

val LocalShared = compositionLocalOf<SharedTransitionScope?> { null }
val LocalScene = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** The same thing on both screens: it travels from one place to the other. */
@Composable
fun Modifier.sharedThing(key: String, scene: AnimatedVisibilityScope? = LocalScene.current): Modifier {
    val shared = LocalShared.current ?: return this
    if (scene == null) return this
    val move = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.geometry.Rect>()
    return with(shared) { this@sharedThing.sharedElement(rememberSharedContentState(key), scene, boundsTransform = { _, _ -> move }) }
}

/** A surface that grows into the one with the same key, with other content in it. */
@Composable
fun Modifier.sharedSurface(key: String, shape: Shape, scene: AnimatedVisibilityScope? = LocalScene.current): Modifier {
    val shared = LocalShared.current ?: return this
    if (scene == null) return this
    val move = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.geometry.Rect>()
    return with(shared) {
        this@sharedSurface.sharedBounds(
            rememberSharedContentState(key), scene, boundsTransform = { _, _ -> move },
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.FillWidth, Alignment.TopCenter),
            clipInOverlayDuringTransition = OverlayClip(shape),
        )
    }
}

@Composable
fun Root(store: Store, toUpdates: Boolean, onUpdatesShown: () -> Unit) {
    val stack = rememberSaveable(saver = stackSaver) { mutableStateListOf(if (store.welcomed) Place.Main else Place.Welcome) }
    val tab = rememberSaveable { mutableIntStateOf(0) }
    val here = stack.last()
    val state = remember { SeekableTransitionState(here) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(toUpdates) {
        if (!toUpdates) return@LaunchedEffect
        tab.intValue = LIBRARY
        store.welcomed = true
        stack.clear()
        stack.add(Place.Main)
        onUpdatesShown()
    }
    LaunchedEffect(here) { state.animateTo(here) }
    // The finger moves the transition itself, so one sees where back leads.
    PredictiveBackHandler(stack.size > 1) { progress ->
        val behind = stack[stack.size - 2]
        try {
            progress.collect { state.seekTo(it.progress, behind) }
            stack.removeAt(stack.lastIndex)
        } catch (e: CancellationException) {
            scope.launch { state.animateTo(stack.last()) }
            throw e
        }
    }

    val saved = rememberSaveableStateHolder()
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val grow = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    InstallGate(store) {
        Surface { SharedTransitionLayout {
            CompositionLocalProvider(LocalShared provides this) {
                rememberTransition(state, "place").AnimatedContent(
                    transitionSpec = {
                        // Deeper comes from below, back returns from behind; Welcome lies in front of everything.
                        val deeper = depth(targetState) > depth(initialState)
                        (fadeIn(fade) + scaleIn(grow, if (deeper) 1f else 0.94f)) togetherWith
                            // What one leaves stays until the card has grown over it.
                            (fadeOut(if (deeper) tween(250, 150) else fade) + scaleOut(grow, if (deeper) 0.94f else 1f))
                    },
                ) { place ->
                    CompositionLocalProvider(LocalScene provides this) {
                        saved.SaveableStateProvider(place.toString()) {
                            when (place) {
                                Place.Welcome -> WelcomeScreen(store) {
                                    store.welcomed = true
                                    stack[0] = Place.Main
                                }
                                Place.Main -> MainScreen(store, tab, onUpdate = { stack.add(Place.Update) }) { id, from -> stack.add(Place.App(id, from)) }
                                Place.Update -> UpdateScreen(store) { stack.removeLastOrNull() }
                                is Place.App -> AppScreen(
                                    store, place, onBack = { stack.removeLastOrNull() },
                                    onShot = { stack.add(Place.Shots(place.id, it)) }, onVideo = { stack.add(Place.Video(place.id)) },
                                )
                                is Place.Shots -> ShotsScreen(store, place) { stack.removeAt(stack.lastIndex) }
                                is Place.Video -> VideoScreen(store, place) { stack.removeLastOrNull() }
                            }
                        }
                    }
                }
            }
        } }
        if (here == Place.Main) OwnOffer(store) { stack.add(Place.Update) }
    }
}

private fun depth(place: Place) = when (place) {
    Place.Welcome -> 0
    Place.Main -> 1
    Place.Update, is Place.App -> 2
    is Place.Shots, is Place.Video -> 3
}

val ScreenShape = RoundedCornerShape(32.dp)
