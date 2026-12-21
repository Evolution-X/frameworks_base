/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.shade

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.MathUtils
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * The two chips of AOSP's dual shade header, drawn behind the slim header row: one behind the
 * clock and the date, the notifications side, and one behind the status icons and the battery,
 * the quick settings side. The chip of the side that is shown is the stronger one, and the two
 * trade places with the switch between the sides.
 *
 * It is the background of the header, so it draws before the views it sits behind, and reads
 * where they are on every draw.
 */
class DualShadeHeaderChips(
    private val header: ViewGroup,
    private val startViews: List<View>,
    private val endView: View,
    /** Gives the text color of the header, which the chips are a tint of. */
    private val textColor: TextView,
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val density = header.resources.displayMetrics.density

    /** Whether the chips are shown. */
    var shown = false
        private set

    /** How far the switch is, from the notifications (0) to quick settings (1). */
    var progress = 0f
        private set

    /** Shows the chips while the dual shade keeps the slim header, at [progress] of the switch. */
    fun update(shown: Boolean, progress: Float) {
        val p = MathUtils.constrain(progress, 0f, 1f)
        if (shown == this.shown && p == this.progress) return
        this.shown = shown
        this.progress = p
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        if (!shown) return
        val color = textColor.currentTextColor
        val startBounds = union(startViews, ChipPaddingDp)
        if (startBounds != null) drawChip(canvas, startBounds, color, 1f - progress)
        val endBounds = union(listOf(endView), ChipPaddingDp)
        if (endBounds != null) drawChip(canvas, endBounds, color, progress)
    }

    private fun drawChip(canvas: Canvas, bounds: RectF, color: Int, active: Float) {
        val alpha = MathUtils.lerp(InactiveAlpha, ActiveAlpha, active)
        paint.color = color
        paint.alpha = (alpha * 255).roundToInt()
        val radius = bounds.height() / 2f
        canvas.drawRoundRect(bounds, radius, radius, paint)
    }

    /** The bounds of the visible [views] in the header, outset by [paddingDp] at the sides. */
    private fun union(views: List<View>, paddingDp: Float): RectF? {
        var found = false
        for (view in views) {
            if (view.visibility != View.VISIBLE || view.width == 0) continue
            val left = offsetX(view)
            val top = offsetY(view)
            val viewRect = RectF(left, top, left + view.width, top + view.height)
            if (!found) rect.set(viewRect) else rect.union(viewRect)
            found = true
        }
        if (!found) return null
        val padding = paddingDp * density
        val height = ChipHeightDp * density
        val edge = EdgeMarginDp * density
        val center = rect.centerY()
        // Keep the chips off the screen edges and rounded corners.
        rect.set(
            maxOf(rect.left - padding, edge),
            center - height / 2f,
            minOf(rect.right + padding, header.width - edge),
            center + height / 2f,
        )
        return RectF(rect)
    }

    private fun offsetX(view: View): Float {
        var x = view.left + view.translationX
        var parent = view.parent
        while (parent is View && parent !== header) {
            x += parent.left + parent.translationX
            parent = parent.parent
        }
        return x
    }

    private fun offsetY(view: View): Float {
        var y = view.top + view.translationY
        var parent = view.parent
        while (parent is View && parent !== header) {
            y += parent.top + parent.translationY
            parent = parent.parent
        }
        return y
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val ChipHeightDp = 32f
        /** Space between a chip's edge and the views it sits behind, the same on both chips. */
        const val ChipPaddingDp = 10f
        /** The least space between a chip and the side of the screen. */
        const val EdgeMarginDp = 8f
        const val InactiveAlpha = 0.08f
        const val ActiveAlpha = 0.2f
    }
}
