/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.shared.style

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import kotlin.math.roundToInt

/** Glass right over the wallpaper or an app, with its own window blur behind it. */
object LockscreenGlass {
    /** A light frost under the dark text of the light theme, as the glass itself is dark. */
    private const val LIGHT_FROST = 0xA6F2F2F2.toInt()

    /** The fill over the blur: dark enough for white content over a white wallpaper. */
    @JvmStatic
    fun surface(context: Context): Int {
        val night =
            context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        return if (night) LiquidGlass.lockscreenSurface() else LIGHT_FROST
    }

    /** The blur radius at the strength set for the lock screen, never 0 as that drops the blur. */
    @JvmStatic
    fun blurRadius(default: Int): Int =
        (default * LiquidGlassTune.lockBlur()).roundToInt().coerceAtLeast(1)
}

/** Draws the rim of the glass along a circle in the bounds. */
class GlassRimDrawable(context: Context) : Drawable() {
    private val density = context.resources.displayMetrics.density
    private val rect = RectF()
    private val radii = FloatArray(8)

    override fun draw(canvas: Canvas) {
        rect.set(bounds)
        radii.fill(minOf(rect.width(), rect.height()) / 2f)
        LiquidGlass.drawRim(canvas, rect, radii, density)
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
