package com.aiyu.store.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.aiyu.store.R
import kotlin.math.abs

/** Shared geometry for [FloatingNavBar] expanded and scrolled-compact states (excluding system nav-bar inset). */
internal object FloatingNavBarSpec {
    val ExpandedBottomMargin = 12.dp
    val ExpandedContainerPadding = 4.dp
    val ExpandedItemHeight = 48.dp
    val ExpandedItemHorizontalPadding = 12.dp // 12 + 24 + 12 = 48.dp
    val ExpandedIconSize = 24.dp
    val ExpandedElevation = 6.dp

    // ~92% of the expanded size (44.dp tabs stay close to the 48.dp touch target); sits 4.dp from the bottom.
    val CompactBottomMargin = 4.dp
    val CompactContainerPadding = 4.dp
    val CompactItemHeight = 44.dp
    val CompactItemHorizontalPadding = 11.dp      // 11 + 22 + 11 = 44.dp circular highlight
    val CompactIconSize = 22.dp
    val CompactElevation = 4.dp

    val ExpandedTotalHeight = ExpandedBottomMargin + ExpandedContainerPadding * 2 + ExpandedItemHeight // 68.dp
}

/** One destination. [count] is shown on the icon when there is something to do. */
data class NavTab(val label: Int, val icon: ImageVector, val selectedIcon: ImageVector, val count: Int = 0)

/**
 * Floating pill (same design and collapse logic as RideLink). At rest the selected tab shows icon + label and the others
 * stay icon-only. When [collapsed] (content scrolled down) the label hides, the pill and icons scale down into a
 * compact bar with a circular active highlight, and the bar shifts closer to the bottom edge.
 */
@Composable
fun FloatingNavBar(tabs: List<NavTab>, selected: Int, collapsed: Boolean, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val reduced = rememberStillness()
    val progressSpec: FiniteAnimationSpec<Float> = if (reduced) snap() else MaterialTheme.motionScheme.defaultSpatialSpec()
    val progress by animateFloatAsState(if (collapsed) 1f else 0f, progressSpec, label = "navCollapse")

    val bottomMargin = lerp(FloatingNavBarSpec.ExpandedBottomMargin, FloatingNavBarSpec.CompactBottomMargin, progress).coerceAtLeast(0.dp)
    val containerPadding = lerp(FloatingNavBarSpec.ExpandedContainerPadding, FloatingNavBarSpec.CompactContainerPadding, progress).coerceAtLeast(0.dp)
    val itemHeight = lerp(FloatingNavBarSpec.ExpandedItemHeight, FloatingNavBarSpec.CompactItemHeight, progress).coerceAtLeast(1.dp)
    val itemHorizontalPadding = lerp(FloatingNavBarSpec.ExpandedItemHorizontalPadding, FloatingNavBarSpec.CompactItemHorizontalPadding, progress).coerceAtLeast(0.dp)
    val iconSize = lerp(FloatingNavBarSpec.ExpandedIconSize, FloatingNavBarSpec.CompactIconSize, progress).coerceAtLeast(1.dp)
    val elevation = lerp(FloatingNavBarSpec.ExpandedElevation, FloatingNavBarSpec.CompactElevation, progress).coerceAtLeast(0.dp)

    val spatialSize = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val labelEnter = if (reduced) EnterTransition.None else expandHorizontally(spatialSize, expandFrom = Alignment.Start) + fadeIn(effects)
    val labelExit = if (reduced) ExitTransition.None else shrinkHorizontally(spatialSize, shrinkTowards = Alignment.Start) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec())

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 8.dp, end = 8.dp, bottom = bottomMargin),
        contentAlignment = Alignment.Center,
    ) {
        // Below this the selected label would squeeze the last tab off the pill, so all stay icon-only.
        val labelFits = maxWidth >= MinLabelWidth
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = elevation) {
            Row(Modifier.padding(containerPadding).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                tabs.forEachIndexed { i, t ->
                    val isSelected = i == selected
                    // The selected tab is measured last, so a long label ellipsizes instead of shrinking other tabs.
                    Box(Modifier.then(if (isSelected) Modifier.weight(1f, fill = false) else Modifier).padding(horizontal = 1.dp)) {
                        PillItem(
                            t = t,
                            selected = isSelected,
                            showLabel = isSelected && !collapsed && labelFits,
                            itemHeight = itemHeight,
                            horizontalPadding = itemHorizontalPadding,
                            iconSize = iconSize,
                            labelEnter = labelEnter,
                            labelExit = labelExit,
                            onClick = { onSelect(i) },
                        )
                    }
                }
            }
        }
    }
}

/** Narrowest content width that shows the label. */
private val MinLabelWidth = 336.dp

/** The same pill standing upright at the start edge for wide windows. */
@Composable
fun FloatingNavRail(tabs: List<NavTab>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxHeight()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
            .padding(start = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 6.dp) {
            Column(Modifier.padding(6.dp).selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                tabs.forEachIndexed { i, t ->
                    PillItem(
                        t = t,
                        selected = i == selected,
                        showLabel = false,
                        itemHeight = 48.dp,
                        horizontalPadding = 16.dp,
                        iconSize = 24.dp,
                        labelEnter = EnterTransition.None,
                        labelExit = ExitTransition.None,
                        onClick = { onSelect(i) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PillItem(
    t: NavTab,
    selected: Boolean,
    showLabel: Boolean,
    itemHeight: Dp,
    horizontalPadding: Dp,
    iconSize: Dp,
    labelEnter: EnterTransition,
    labelExit: ExitTransition,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()
    val bg by animateColorAsState(if (selected) c.primaryContainer else Color.Transparent, effects, label = "pillBg")
    val fg by animateColorAsState(if (selected) c.onPrimaryContainer else c.onSurfaceVariant, effects, label = "pillFg")
    val label = stringResource(t.label)
    val spoken = if (t.count == 0) label else "$label, ${pluralStringResource(R.plurals.updates_ready, t.count, t.count)}"
    Row(
        Modifier
            .clip(CircleShape)
            .background(bg)
            .selectable(selected, onClick = onClick, role = Role.Tab)
            .semantics(mergeDescendants = true) { contentDescription = spoken }
            .heightIn(min = itemHeight)
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BadgedBox({ if (t.count > 0) Badge(Modifier.clearAndSetSemantics {}) { Text("${t.count}") } }) { NavIcon(t, selected, fg, iconSize) }
        AnimatedVisibility(visible = showLabel, enter = labelEnter, exit = labelExit) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(8.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = fg,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 96.dp),
                )
            }
        }
    }
}

/** Tab icon that pops in with a small bouncy twist when its tab gets selected (not on first show, not with animations off). */
@Composable
private fun NavIcon(t: NavTab, selected: Boolean, tint: Color, size: Dp) {
    val reduced = rememberStillness()
    val pop = remember { Animatable(1f) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(selected) {
        if (selected && shown && !reduced) {
            pop.snapTo(0.6f)
            // shortcut: a spring by design (the bounce is the point); motionScheme has no high-bounce spec.
            pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioHighBouncy, stiffness = Spring.StiffnessMediumLow))
        } else {
            pop.snapTo(1f) // a fast tab switch cancels the pop mid-way; never leave the icon shrunk
        }
        shown = true
    }
    Icon(
        if (selected) t.selectedIcon else t.icon,
        contentDescription = null,
        tint = tint,
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
                rotationZ = (1f - pop.value) * -40f
            },
    )
}

/** Says whether the content was scrolled down, so that the bar makes itself small. Scrolling back up restores it. */
class ScrolledAway(private val threshold: Float) : NestedScrollConnection {
    var away by mutableStateOf(false)
    private var sum = 0f

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        val dy = consumed.y
        if (dy == 0f) return Offset.Zero
        // Counts only what goes against the present state, and starts over when the direction turns.
        sum = if (dy < 0f == away) 0f else if (sum * dy < 0f) dy else sum + dy
        if (abs(sum) > threshold) {
            away = !away
            sum = 0f
        }
        return Offset.Zero
    }
}
