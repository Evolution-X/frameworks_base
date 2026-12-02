/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.compose.infinitegrid

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalView
import com.android.systemui.qs.LunarisQsMotion

/**
 * The dual shade switch the ColorOS panel bows with: its [progress] from the notifications to the
 * quick settings, below 0 while none runs, and whether it started [fromQs].
 */
internal class ColorOSSwitchArc(val progress: () -> Float, val fromQs: () -> Boolean)

/** The running dual shade switch, null where the ColorOS panel does not bow with it. */
internal val LocalColorOSSwitchArc = compositionLocalOf<ColorOSSwitchArc?> { null }

/**
 * Bows a row of the ColorOS panel with a running dual shade switch, as the notification rows bow
 * with it: the row shifts sideways by its depth on screen as a whole, so the lower rows trail the
 * switch more. The other panels are drawn in bands for it instead, which draws the glass of a
 * module once per band, while SurfaceFlinger keeps only one place for its blur region, so the glass
 * fell apart from its tile.
 */
@Composable
internal fun Modifier.colorOSSwitchArc(): Modifier {
    val arc = LocalColorOSSwitchArc.current ?: return this
    val rootView = LocalView.current.rootView
    var centerInWindow by remember { mutableFloatStateOf(0f) }
    return onPlaced { centerInWindow = it.positionInWindow().y + it.size.height / 2f }
        .graphicsLayer {
            val progress = arc.progress()
            translationX =
                if (progress < 0f) {
                    0f
                } else {
                    LunarisQsMotion.panelRowOffset(
                        progress,
                        arc.fromQs(),
                        centerInWindow / rootView.height.coerceAtLeast(1),
                        rootView.width.toFloat(),
                    )
                }
        }
}
