/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.cos

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import com.android.systemui.qs.composefragment.ColorOSEdgeSweep

/**
 * Runs the light of ColorOS once round the edge of a card, which has corners of [cornerRadius],
 * each time [trigger] changes. What it starts with plays nothing, so a card that is just shown does
 * not flash.
 */
@Composable
internal fun Modifier.cosStatusGlow(trigger: Any?, cornerRadius: Dp): Modifier {
    if (!rememberCosFeature(CosFeature.MediaLights)) return this
    val glow = remember { runCatching { ColorOSEdgeSweep() }.getOrNull() } ?: return this
    val progress = remember { Animatable(1f) }

    val seen = remember { arrayOf(trigger) }
    LaunchedEffect(trigger) {
        if (trigger == seen[0]) return@LaunchedEffect
        seen[0] = trigger
        if (trigger == null) return@LaunchedEffect
        glow.setStartAngle(0.25f)
        progress.snapTo(0f)
        progress.animateTo(1f, tween(ColorOSEdgeSweep.DURATION_MS, easing = LinearEasing))
    }

    return drawWithContent {
        drawContent()
        val p = progress.value
        if (p < 1f) {
            glow.setProgress(p)
            drawIntoCanvas {
                glow.draw(
                    it.nativeCanvas,
                    size.width.toInt(),
                    size.height.toInt(),
                    minOf(cornerRadius.toPx(), size.minDimension / 2),
                    false,
                )
            }
        }
    }
}
