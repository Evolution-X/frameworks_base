/*
 * SPDX-FileCopyrightText: 2026 Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.quickactions.popups.ui.compose

import android.graphics.Rect
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Where the collapsed island is in the status bar window, or null where there is no island. */
val LocalIslandBounds = compositionLocalOf<State<Rect>?> { null }

/** Blurs and fades out what the island covers, and brings it back once the island is clear. */
@Composable
fun Modifier.fadeUnderIsland(island: State<Rect>? = LocalIslandBounds.current): Modifier {
    if (island == null) return this
    val density = LocalDensity.current
    var bounds by remember { mutableStateOf(ComposeRect.Zero) }
    var covered by remember { mutableStateOf(false) }
    LaunchedEffect(island, density) {
        snapshotFlow { island.value to bounds }
            .collect { (islandBounds, own) ->
                // Coming back takes more room than going, so nothing flickers at the edge while
                // the island changes size.
                val margin = with(density) { (if (covered) ShowMargin else HideMargin).toPx() }
                covered =
                    !islandBounds.isEmpty &&
                        !own.isEmpty &&
                        own.bottom > islandBounds.top &&
                        own.top < islandBounds.bottom &&
                        own.right > islandBounds.left - margin &&
                        own.left < islandBounds.right + margin
            }
    }
    val fade by
        animateFloatAsState(
            targetValue = if (covered) 1f else 0f,
            animationSpec = tween(FADE_MS),
            label = "fadeUnderIsland",
        )
    return onGloballyPositioned { bounds = it.boundsInWindow() }
        .graphicsLayer {
            alpha = 1f - fade
            val radius = MaxBlur.toPx() * fade
            renderEffect =
                if (radius > 0.5f && fade < 1f) BlurEffect(radius, radius, TileMode.Clamp) else null
        }
}

/** Keeps a row that fills the start side clear of the island, so its icons fold into the dot. */
@Composable
fun Modifier.endBeforeIsland(island: State<Rect>): Modifier {
    var left by remember { mutableIntStateOf(-1) }
    return onPlaced { left = it.positionInWindow().x.roundToInt() }
        .layout { measurable, constraints ->
            val end = island.value.left - HideMargin.roundToPx()
            val limited =
                if (layoutDirection == LayoutDirection.Ltr && left >= 0 && end > left) {
                    constraints.constrainWidth(end - left).let {
                        constraints.copy(minWidth = minOf(constraints.minWidth, it), maxWidth = it)
                    }
                } else {
                    constraints
                }
            val placeable = measurable.measure(limited)
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
}

private const val FADE_MS = 240
private val HideMargin = 6.dp
private val ShowMargin = 10.dp
private val MaxBlur = 6.dp
