/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.quickactions.popups.ui.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import com.android.systemui.qs.composefragment.ColorOSEdgeSweep
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.observeDynamicIslandFeatureEnabled
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.readDynamicIslandFeatureEnabled

/**
 * Runs the light of the ColorOS media card once round the edge of the island each time [trigger]
 * changes, which is also when the island first shows. The same [ColorOSEdgeSweep] the card uses,
 * with [capsule] to follow the soft ends of the island instead of a rounded rectangle of [corner].
 * With [clipToCapsule] the light is cut at a capsule of the size of the modified box, for an
 * island that is not clipped itself, as the ColorOS one is. Nothing is drawn while the status
 * glow switch of the island is off.
 */
@Composable
internal fun Modifier.islandStatusGlow(
    trigger: Any?,
    corner: Dp,
    capsule: Boolean = false,
    clipToCapsule: Boolean = false,
    startAngle: Float = 0.25f,
): Modifier {
    if (!rememberIslandStatusGlow()) return this
    val sweep = remember { runCatching { ColorOSEdgeSweep() }.getOrNull() } ?: return this
    val progress = remember { Animatable(1f) }

    LaunchedEffect(trigger) {
        if (trigger == null) return@LaunchedEffect
        sweep.setStartAngle(startAngle)
        progress.snapTo(0f)
        progress.animateTo(1f, tween(ColorOSEdgeSweep.DURATION_MS, easing = LinearEasing))
    }

    return drawWithContent {
        drawContent()
        val p = progress.value
        if (p < 1f) {
            sweep.setProgress(p)
            val radius = minOf(corner.toPx(), size.minDimension / 2)
            val drawSweep: DrawScope.() -> Unit = {
                drawIntoCanvas {
                    sweep.draw(
                        it.nativeCanvas,
                        size.width.toInt(),
                        size.height.toInt(),
                        radius,
                        capsule,
                    )
                }
            }
            if (clipToCapsule) {
                val shape =
                    Path().apply {
                        addRoundRect(
                            RoundRect(
                                0f,
                                0f,
                                size.width,
                                size.height,
                                CornerRadius(size.minDimension / 2),
                            )
                        )
                    }
                clipPath(shape) { drawSweep() }
            } else {
                drawSweep()
            }
        }
    }
}

/** Whether the island plays the status glow; off unless the user turns it on, live. */
@Composable
private fun rememberIslandStatusGlow(): Boolean {
    val context = LocalContext.current
    val key = DynamicIslandFeatureSettings.STATUS_GLOW
    val initial =
        remember(context) { context.contentResolver.readDynamicIslandFeatureEnabled(key, false) }
    val flow = remember(context) { observeDynamicIslandFeatureEnabled(context, key, false) }
    val enabled by flow.collectAsState(initial = initial)
    return enabled
}
