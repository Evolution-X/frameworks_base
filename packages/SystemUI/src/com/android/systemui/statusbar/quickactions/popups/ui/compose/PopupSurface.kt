/*
 * Copyright (C) 2024-2026 Lunaris AOSP
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.statusbar.quickactions.popups.ui.compose

import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.qs.shared.style.LiquidGlassTune
import com.android.systemui.qs.shared.style.liquidGlassRim
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.POPUP_COLOR_MODE_BLUR
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.POPUP_COLOR_MODE_SOLID_BLACK
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.observeDynamicIslandPopupColorMode
import com.android.systemui.statusbar.quickactions.popups.shared.DynamicIslandFeatureSettings.readDynamicIslandPopupColorMode
import kotlin.math.roundToInt

/**
 * How much of the window blur behind island glass shows. The blur is drawn by the window, not
 * the layer, so a parent that fades or tucks a card away passes its fade on through this.
 */
internal val LocalIslandGlassAlpha = compositionLocalOf<() -> Float> { { 1f } }

@Composable
private fun Modifier.plainBlurBehind(
    shape: Shape,
    tint: Int? = null,
    radius: Dp = PopupBlurRadius,
): Modifier {
    val view = LocalView.current
    val context = LocalContext.current
    val holder = remember(view) { arrayOfNulls<BackgroundBlurDrawable>(1) }
    val glassAlpha = LocalIslandGlassAlpha.current
    // The themed tint must hide what is behind: its text follows the theme, not the app behind.
    val themedTint = MaterialTheme.colorScheme.surfaceContainerHigh.toArgb()
    val overlayColor = tint ?: remember(themedTint) { atLeastAlpha(themedTint, 0xCC) }
    val blurEnabled =
        remember(context) {
            context.getSystemService(WindowManager::class.java)?.isCrossWindowBlurEnabled == true
        }
    DisposableEffect(view) { onDispose { holder[0]?.setVisible(false, false) } }
    return drawBehind {
        val root = view.viewRootImpl
        if (!blurEnabled || root == null) {
            drawOutline(
                shape.createOutline(size, layoutDirection, this),
                // Without blur a light glass tint would leave white text on white.
                if (tint != null) GlassNoBlurFill
                else Color(overlayColor and 0x00FFFFFF or (0xCC shl 24)),
            )
            return@drawBehind
        }
        val blur =
            holder[0]
                ?: root.createBackgroundBlurDrawable().also {
                    it.setXfermode(null)
                    holder[0] = it
                }
        val corner =
            when (val outline = shape.createOutline(size, layoutDirection, this)) {
                is Outline.Rounded -> outline.roundRect.topLeftCornerRadius.x
                else -> 0f
            }
        blur.setVisible(true, false)
        blur.setMaterial(PLAIN_BLUR)
        blur.setColor(overlayColor)
        blur.alpha = (glassAlpha().coerceIn(0f, 1f) * 255).roundToInt()
        blur.setBlurRadius(radius.toPx().toInt())
        blur.setCornerRadius(corner)
        blur.setBounds(0, 0, size.width.toInt(), size.height.toInt())
        drawIntoCanvas { blur.draw(it.nativeCanvas) }
    }
}

@Composable
fun rememberPopupColorMode(): Int {
    val context = LocalContext.current
    val initial = remember(context) { context.contentResolver.readDynamicIslandPopupColorMode() }
    val flow = remember(context) { observeDynamicIslandPopupColorMode(context) }
    val mode by flow.collectAsState(initial = initial)
    return mode
}

@Composable
fun PopupSurface(
    shape: Shape,
    modifier: Modifier = Modifier,
    shadowElevation: Dp = 12.dp,
    colorMode: Int = rememberPopupColorMode(),
    applyCardPadding: Boolean = true,
    forceDark: Boolean = false,
    content: @Composable () -> Unit,
) {
    val cardPadding = if (applyCardPadding) LocalIslandCardPadding.current else 0.dp
    val body: @Composable () -> Unit =
        if (cardPadding > 0.dp) {
            { Box(Modifier.padding(cardPadding)) { content() } }
        } else content
    if (islandGlassCards() && colorMode != POPUP_COLOR_MODE_SOLID_BLACK) {
        // ColorOS glass: frosted blur of what is behind, a dark tint and the glass rim, like the
        // ColorOS 17 live cards. It follows the island's ColorOS style, not liquid glass. Content
        // is white in light and dark themes, so the tint must keep it readable over a light app
        // too. The blur background blurs harder under a darker tint.
        val heavy = colorMode == POPUP_COLOR_MODE_BLUR
        Box(
            modifier =
                modifier
                    .plainBlurBehind(
                        shape,
                        // Dark enough for white text over a white app (about 5.7:1); tune with
                        // debug.lg.island_blur (dp) and debug.lg.island_surface.
                        tint =
                            if (heavy) LiquidGlassTune.color("island_blur_surface", HeavyGlassTint)
                            else LiquidGlassTune.color("island_surface", GlassTint),
                        radius =
                            if (heavy) PopupBlurRadius
                            else LiquidGlassTune.f("island_blur", 14f).dp,
                    )
                    .liquidGlassRim(shape)
                    .clip(shape)
        ) {
            CompositionLocalProvider(LocalContentColor provides Color.White) { body() }
        }
        return
    }
    if (forceDark && colorMode != POPUP_COLOR_MODE_SOLID_BLACK) {
        // Content drawn white in both themes (Lunaris' redesigned media card): keep the blur but
        // always tint it dark, as Lunaris' RedesignedMediaPopupBackground does, so the white text
        // stays readable over a light theme and a light app.
        Box(modifier = modifier.plainBlurBehind(shape, tint = DarkPopupTint).clip(shape)) {
            CompositionLocalProvider(LocalContentColor provides Color.White) { body() }
        }
        return
    }
    when (colorMode) {
        POPUP_COLOR_MODE_BLUR -> {
            Box(modifier = modifier.plainBlurBehind(shape).clip(shape)) {
                CompositionLocalProvider(
                    LocalContentColor provides MaterialTheme.colorScheme.onSurface
                ) {
                    body()
                }
            }
        }
        POPUP_COLOR_MODE_SOLID_BLACK -> {
            Surface(
                color = Color.Black,
                contentColor = Color.White,
                shape = shape,
                shadowElevation = shadowElevation,
                modifier = modifier,
            ) { body() }
        }
        else -> {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = shape,
                // The island window clips the shadow into ghost edges.
                shadowElevation = 0.dp,
                modifier = modifier,
            ) { body() }
        }
    }
}

private const val PLAIN_BLUR = -1

private fun atLeastAlpha(color: Int, alpha: Int): Int =
    if ((color ushr 24) >= alpha) color else (color and 0x00FFFFFF) or (alpha shl 24)

private const val GlassTint = 0x99000000.toInt()
// Lunaris' redesigned media tint (0x0E0E10) at the island glass alpha that keeps white text
// readable over a white app.
private const val DarkPopupTint = 0x990E0E10.toInt()
private const val HeavyGlassTint = 0xB3000000.toInt()
private val PopupBlurRadius = 34.dp
private val GlassNoBlurFill = Color(0xE62C2C2E)
