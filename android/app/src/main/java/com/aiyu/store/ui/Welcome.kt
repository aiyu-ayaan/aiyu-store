package com.aiyu.store.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aiyu.store.R
import com.aiyu.store.data.App
import com.aiyu.store.data.Store
import kotlinx.coroutines.delay

/** Where a shape floats: centre and width in parts of the field, and which way it turns. */
private class Spot(val shape: RoundedPolygon, val at: Offset, val width: Float, val turn: Float)

private val spots = listOf(
    Spot(MaterialShapes.Cookie9Sided, Offset(.30f, .28f), .46f, 1f),
    Spot(MaterialShapes.Clover4Leaf, Offset(.76f, .24f), .36f, -1f),
    Spot(MaterialShapes.SoftBurst, Offset(.68f, .66f), .44f, 1f),
    Spot(MaterialShapes.Pentagon, Offset(.20f, .72f), .33f, -1f),
    Spot(MaterialShapes.Sunny, Offset(.44f, .92f), .24f, 1f),
    Spot(MaterialShapes.Gem, Offset(.94f, .48f), .18f, -1f),
)

/** The first screen of all: the real apps, floating in the shapes of Material. They move on into the list. */
@Composable
fun WelcomeScreen(store: Store, onEnter: () -> Unit) {
    val apps by store.catalog.collectAsStateWithLifecycle()
    val shown = remember(apps) { inOrder(apps).filter { it.forAndroid }.take(spots.size) }
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding()) {
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(32.dp), Alignment.CenterVertically) {
                Field(shown, Modifier.fillMaxHeight().weight(1f))
                Words(onEnter, Modifier.weight(1f))
            }
        } else {
            Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Field(shown, Modifier.fillMaxWidth().weight(1f))
                Words(onEnter, Modifier.padding(top = 24.dp))
            }
        }
    }
}

@Composable
private fun Words(onEnter: () -> Unit, modifier: Modifier) {
    val height = ButtonDefaults.MediumContainerHeight
    Column(modifier.widthIn(max = 520.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.welcome_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.displayMedium)
        Text(stringResource(R.string.welcome_lead), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onEnter, modifier = Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(min = height), shapes = ButtonDefaults.shapesFor(height)) {
            Text(stringResource(R.string.welcome_open), style = ButtonDefaults.textStyleFor(height))
        }
    }
}

@Composable
private fun Field(apps: List<App>, modifier: Modifier) {
    val still = rememberStillness()
    val turning = if (still) null else rememberInfiniteTransition(label = "turning").animateFloat(0f, 360f, infiniteRepeatable(tween(48_000, easing = LinearEasing)), label = "turn")
    BoxWithConstraints(modifier) {
        val side = minOf(maxWidth, maxHeight)
        Box(Modifier.size(side).align(Alignment.Center)) {
            spots.forEachIndexed { i, spot ->
                val app = apps.getOrNull(i)
                val seen = rememberSaveable { mutableStateOf(still) }
                val born = remember { Animatable(if (seen.value) 1f else 0f) }
                LaunchedEffect(Unit) {
                    if (seen.value) return@LaunchedEffect
                    delay(i * 70L)
                    born.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow))
                    seen.value = true
                }
                val width = side * spot.width
                Box(
                    Modifier.offset(side * spot.at.x - width / 2, side * spot.at.y - width / 2).size(width).graphicsLayer { scaleX = born.value; scaleY = born.value },
                    Alignment.Center,
                ) {
                    AppTheme(app?.color) {
                        Box(
                            Modifier.fillMaxSize().graphicsLayer { rotationZ = (turning?.value ?: 0f) * spot.turn + (1 - born.value) * -90f }
                                .background(MaterialTheme.colorScheme.primaryContainer, spot.shape.toShape()),
                        )
                        if (app != null) AppIcon(app, width * .46f, Modifier.sharedThing("icon/$HOME/${app.id}"))
                    }
                }
            }
        }
    }
}
