/*
 * Copyright (C) 2025-2026 AxionOS Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file
 * except in compliance with the License. You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */

package com.android.systemui.battery

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.android.systemui.statusbar.pipeline.battery.shared.ui.BatteryColors
import com.android.systemui.statusbar.pipeline.battery.shared.ui.BatteryGlyph
import com.android.systemui.statusbar.pipeline.battery.ui.composable.BatteryMeasurePolicy
import kotlin.math.min

@Composable
fun ThemedBatteryBody(
    levelProvider: () -> Int?,
    colorsProvider: () -> BatteryColors,
    showLevelProvider: () -> Boolean = { false },
    attr: BatteryGlyph? = null,
    contentDescription: String = "",
) {
    val context = LocalContext.current
    // The overlay manager bumps the configuration when the style changes
    val configuration = LocalConfiguration.current
    val drawable = remember(context, configuration) { ThemedBatteryDrawable(context, 0) }
    val tw = drawable.intrinsicWidth.toFloat().coerceAtLeast(1f)
    val th = drawable.intrinsicHeight.toFloat().coerceAtLeast(1f)
    val modifier = Modifier.layoutId(BatteryMeasurePolicy.LayoutId.FrameThemed(tw, th))

    val isCharging = attr is BatteryGlyph.Bolt

    Canvas(
        modifier = modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
        contentDescription = contentDescription,
    ) {
        val level = levelProvider()
        val colors = colorsProvider()
        val showLevel = showLevelProvider()

        drawable.setBatteryLevel(level ?: 0)
        drawable.charging = isCharging
        drawable.powerSaveEnabled = attr is BatteryGlyph.Plus
        drawable.showPercent = showLevel
        val bgColor = if (showLevel) colors.backgroundWithGlyph else colors.backgroundOnly
        drawable.setColors(colors.fill.toArgb(), bgColor.toArgb(), colors.fill.toArgb())
        drawable.setGlyphColor(colors.glyph.toArgb())

        val iw = drawable.intrinsicWidth.toFloat()
        val ih = drawable.intrinsicHeight.toFloat()
        val dw: Int
        val dh: Int
        val left: Float
        val top: Float
        if (iw > 0 && ih > 0) {
            val s = min(size.width / iw, size.height / ih)
            dw = (iw * s).toInt()
            dh = (ih * s).toInt()
            left = (size.width - dw) / 2f
            top = (size.height - dh) / 2f
        } else {
            dw = size.width.toInt()
            dh = size.height.toInt()
            left = 0f
            top = 0f
        }
        drawable.setBounds(0, 0, dw, dh)

        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val save = native.save()
            native.translate(left, top)
            drawable.draw(native)
            native.restoreToCount(save)
        }
    }
}
