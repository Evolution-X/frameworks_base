/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.axion.volume.ui.composable

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.unit.Dp
import com.android.compose.modifiers.thenIf
import com.android.compose.theme.LocalAndroidColorScheme
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.qs.shared.style.LocalGlassBlurAlpha
import com.android.systemui.qs.shared.style.LockscreenGlass
import com.android.systemui.qs.shared.style.liquidGlassEnabled
import com.android.systemui.qs.shared.style.liquidGlassRim
import com.android.systemui.res.R

/** Whether the volume panel can blur what is behind it. */
val LocalVolumeBlur = compositionLocalOf { false }

/**
 * A card of the volume panel: over the blurred app, as Liquid Glass while that is on, or opaque
 * when nothing can be blurred.
 */
@Composable
internal fun VolumeSurface(
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    val blur = LocalVolumeBlur.current
    val liquidGlass = liquidGlassEnabled()
    val glass = blur && liquidGlass
    val shape = RoundedCornerShape(cornerRadius)
    val color =
        when {
            glass -> Color(LockscreenGlass.surface(LocalContext.current))
            blur -> LocalAndroidColorScheme.current.surfaceEffect1
            else -> MaterialTheme.colorScheme.surfaceContainer
        }
    Box(
        modifier =
            modifier
                .windowBlur(blur, cornerRadius)
                .thenIf(glass) { Modifier.liquidGlassRim(shape) }
                .clip(shape)
                .background(color),
        contentAlignment = contentAlignment,
        content = content,
    )
}

/** Blurs the app behind the window, faded by [LocalGlassBlurAlpha] as it ignores layer alpha. */
@Composable
private fun Modifier.windowBlur(enabled: Boolean, cornerRadius: Dp): Modifier {
    val view = LocalView.current
    val drawable = remember(view) { arrayOfNulls<BackgroundBlurDrawable>(1) }
    DisposableEffect(view) { onDispose { drawable[0]?.setVisible(false, false) } }
    val radius = dimensionResource(R.dimen.volume_dialog_background_surface_blur_radius)
    val fade = LocalGlassBlurAlpha.current
    return drawBehind {
        val alpha = fade().coerceIn(0f, 1f)
        if (!enabled || alpha == 0f) {
            drawable[0]?.setVisible(false, false)
            return@drawBehind
        }
        val root = view.viewRootImpl ?: return@drawBehind
        val blur =
            drawable[0]
                ?: root.createBackgroundBlurDrawable().also {
                    // The default mode punches a hole through what the window draws.
                    it.setXfermode(null)
                    drawable[0] = it
                }
        blur.setVisible(true, false)
        blur.setColor(0)
        blur.setBlurRadius(radius.roundToPx())
        blur.setCornerRadius(minOf(cornerRadius.toPx(), size.minDimension / 2f))
        blur.setAlpha((alpha * 255).toInt())
        blur.setBounds(0, 0, size.width.toInt(), size.height.toInt())
        drawIntoCanvas { blur.draw(it.nativeCanvas) }
    }
}
