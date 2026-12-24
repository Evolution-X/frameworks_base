/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.shared.style

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.ViewGroup
import android.view.Window
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import com.android.systemui.animation.GhostedViewTransitionAnimatorController

/**
 * Liquid Glass for the stock SystemUI dialogs (Internet, Bluetooth, torch level, cast...): the
 * card becomes the blurred, tinted glass with a rim like the Quick Settings panels, its text uses
 * the dark theme like the glass shade and its opaque surface cards become glass tiles.
 */
object GlassDialogs {
    private const val DEFAULT_CORNER_DP = 28f

    /** [context], or its dark-theme copy while Liquid Glass is on. */
    @JvmStatic fun context(context: Context): Context = LiquidGlass.whiteShadeContext(context)

    /** Puts the glass behind [dialog] when [view] holds its standard rounded card background. */
    @JvmStatic
    fun apply(dialog: Dialog, view: View) {
        val window = dialog.window ?: return
        if (!LiquidGlass.isEnabled(dialog.context)) return
        val old = view.background ?: return
        if (findLayers(old)?.getDrawable(0) is GlassBlur) return
        val card = GhostedViewTransitionAnimatorController.findGradientDrawable(old) ?: return
        val density = view.resources.displayMetrics.density
        val radius = card.cornerRadius.takeIf { it > 0f } ?: (DEFAULT_CORNER_DP * density)
        val insets = Rect()
        old.getPadding(insets)
        val tint =
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radius
                setColor(LiquidGlass.viewSurface())
            }
        val layers = LayerDrawable(arrayOf(GlassBlur(window, radius), tint, GlassRim(radius, density)))
        view.background = InsetDrawable(layers, insets.left, insets.top, insets.right, insets.bottom)
        val decor = window.decorView
        restyle(decor)
        decor.viewTreeObserver.addOnGlobalLayoutListener { restyle(decor) }
    }

    private fun findLayers(drawable: Drawable): LayerDrawable? =
        when (drawable) {
            is LayerDrawable -> drawable
            is DrawableWrapper -> drawable.drawable?.let { findLayers(it) }
            else -> null
        }

    /** Turns the opaque dark surface backgrounds inside the dialog into glass tiles. */
    private fun restyle(view: View) {
        val background = view.background
        if (background != null && hasDarkSurface(background)) {
            recolor(background.mutate(), LiquidGlassTune.color("surface", 0x3AFFFFFF))
            view.invalidate()
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) restyle(view.getChildAt(i))
        }
    }

    private fun hasDarkSurface(drawable: Drawable): Boolean =
        when (drawable) {
            is ColorDrawable -> isDarkSurface(drawable.color)
            is GradientDrawable -> drawable.color?.defaultColor?.let(::isDarkSurface) == true
            is LayerDrawable ->
                (0 until drawable.numberOfLayers).any { hasDarkSurface(drawable.getDrawable(it)) }
            is DrawableWrapper -> drawable.drawable?.let(::hasDarkSurface) == true
            else -> false
        }

    private fun recolor(drawable: Drawable, surface: Int) {
        when (drawable) {
            is ColorDrawable -> if (isDarkSurface(drawable.color)) drawable.color = surface
            is GradientDrawable ->
                if (drawable.color?.defaultColor?.let(::isDarkSurface) == true) {
                    drawable.setColor(surface)
                }
            is LayerDrawable ->
                for (i in 0 until drawable.numberOfLayers) recolor(drawable.getDrawable(i), surface)
            is DrawableWrapper -> drawable.drawable?.let { recolor(it, surface) }
        }
    }

    /** An opaque, nearly neutral dark color: the dark theme's surface containers. */
    private fun isDarkSurface(color: Int): Boolean {
        if (color ushr 24 != 0xFF) return false
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        val max = maxOf(r, g, b)
        return max < 0x60 && max - minOf(r, g, b) < 0x28
    }

    /** The compositor blur behind the card, at the Quick Settings panel blur. */
    private class GlassBlur(private val window: Window, private val radius: Float) : Drawable() {
        private var blur: BackgroundBlurDrawable? = null

        override fun draw(canvas: Canvas) {
            val blurRadius = LiquidGlassTune.f("cos_panel_blur", 62.0f).toInt()
            if (blurRadius <= 0) return
            val root = window.peekDecorView()?.viewRootImpl ?: return
            val drawable = blur ?: root.createBackgroundBlurDrawable().also { blur = it }
            drawable.setColor(0)
            drawable.setBlurRadius(blurRadius)
            drawable.setCornerRadius(radius)
            drawable.bounds = bounds
            drawable.draw(canvas)
        }

        override fun setAlpha(alpha: Int) {}

        override fun setColorFilter(colorFilter: ColorFilter?) {}

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private class GlassRim(private val radius: Float, private val density: Float) : Drawable() {
        private val rect = RectF()
        private val radii = FloatArray(8)

        override fun draw(canvas: Canvas) {
            rect.set(bounds)
            radii.fill(radius)
            LiquidGlass.drawRim(canvas, rect, radii, density)
        }

        override fun setAlpha(alpha: Int) {}

        override fun setColorFilter(colorFilter: ColorFilter?) {}

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
