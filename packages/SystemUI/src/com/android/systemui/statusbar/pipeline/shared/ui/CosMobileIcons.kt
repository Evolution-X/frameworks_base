/*
 * Copyright (C) 2026 The PenguinOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.shared.ui

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.TypedValue

/**
 * ColorOS 17 style mobile icons: a small bold network type label ("4G", "5G++") and stepped
 * signal bars, shared by the Compose icons and the view-based status bar icon.
 */

/**
 * The ColorOS label for a RAT drawable as (base, raised suffix), from its resource name so that
 * overlays and the _updated, _default and _6rx variants all map, or null when there is no text
 * form. The top 5G tier Qualcomm reports as UWB is "5G++", as ColorOS shows it.
 */
fun cosNetworkTypeParts(context: Context, resId: Int): Pair<String, String>? {
    val name =
        try {
            context.resources.getResourceEntryName(resId)
        } catch (e: Resources.NotFoundException) {
            return null
        }
    val key =
        name.removePrefix("ic_")
            .removeSuffix("_updated")
            .removeSuffix("_default")
            .removeSuffix("_mobiledata")
            .removeSuffix("_6rx")
    return when (key) {
        "5g_uwb", "5g_plus_plus" -> "5G" to "++"
        "5g_plus" -> "5G" to "+"
        "5g_a" -> "5G" to "A"
        "5g_e" -> "5G" to "E"
        "5g" -> "5G" to ""
        "4g_lte_plus", "4g_plus" -> "4G" to "+"
        "4g_lte", "4g" -> "4G" to ""
        "lte_plus" -> "LTE" to "+"
        "lte" -> "LTE" to ""
        "3g" -> "3G" to ""
        "h_plus" -> "H" to "+"
        "h" -> "H" to ""
        "e" -> "E" to ""
        "g" -> "G" to ""
        "1x" -> "1X" to ""
        else -> null
    }
}

/** Height of the ColorOS icon band the label and bars share, centred in their views. */
const val COS_ICON_BAND_SP = 12f
const val COS_LABEL_FONT_SP = 6.5f
const val COS_SUPERSCRIPT_SCALE = 0.8f
const val COS_SUPERSCRIPT_SHIFT = 0.06f

private fun Context.sp(value: Float): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

/**
 * Network type label for the view-based status bar icon. As tall as the type view, with the
 * label at the top of the centred icon band, like ColorOS.
 */
class CosNetworkTypeDrawable(
    private val context: Context,
    private val base: String,
    private val sup: String,
    private val heightSp: Float,
) : Drawable() {
    private var tint: ColorStateList? = null
    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = context.sp(COS_LABEL_FONT_SP)
            letterSpacing = -0.02f
        }
    private val supPaint =
        Paint(paint).apply { textSize = context.sp(COS_LABEL_FONT_SP * COS_SUPERSCRIPT_SCALE) }
    private val bounds = Rect()

    override fun getIntrinsicHeight(): Int = Math.round(context.sp(heightSp))

    override fun getIntrinsicWidth(): Int =
        Math.round(
            paint.measureText(base) + (if (sup.isEmpty()) 0f else supPaint.measureText(sup)) +
                context.sp(1.5f)
        )

    override fun draw(canvas: Canvas) {
        val color = tint?.getColorForState(state, tint!!.defaultColor) ?: 0xFFFFFFFF.toInt()
        paint.color = color
        supPaint.color = color
        val box = getBounds()
        val scale = box.height() / intrinsicHeight.toFloat()
        canvas.save()
        canvas.translate(box.left.toFloat(), box.top.toFloat())
        canvas.scale(scale, scale)
        paint.getTextBounds(base, 0, base.length, bounds)
        val bandTop = (intrinsicHeight - context.sp(COS_ICON_BAND_SP)) / 2f
        val baseline = bandTop + bounds.height()
        canvas.drawText(base, 0f, baseline, paint)
        if (sup.isNotEmpty()) {
            canvas.drawText(
                sup,
                paint.measureText(base),
                baseline - paint.textSize * COS_SUPERSCRIPT_SHIFT,
                supPaint,
            )
        }
        canvas.restore()
    }

    override fun setTintList(tint: ColorStateList?) {
        this.tint = tint
        invalidateSelf()
    }

    override fun isStateful(): Boolean = tint?.isStateful == true

    override fun onStateChange(state: IntArray): Boolean {
        invalidateSelf()
        return tint?.isStateful == true
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * ColorOS stepped signal bars for the view-based status bar icon, driven by SignalDrawable's
 * packed level (level, number of levels, cut/carrier-change state).
 */
class CosSignalDrawable(private val context: Context, private val heightSp: Float) : Drawable() {
    private var tint: ColorStateList? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clear =
        Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private val rect = RectF()

    private val numLevels: Int
        get() = ((level shr 8) and 0xff).coerceAtLeast(2)

    private val bars: Int
        get() = numLevels - 1

    /** The signal level the bars show, for the binder's verbose log. */
    fun unpackLevel(): Int = level and 0xff

    override fun getIntrinsicHeight(): Int = Math.round(context.sp(heightSp))

    override fun getIntrinsicWidth(): Int =
        Math.round(context.sp(if (bars >= 5) COS_WIDTH_FIVE_SP else COS_WIDTH_FOUR_SP))

    override fun onLevelChange(level: Int): Boolean {
        invalidateSelf()
        return true
    }

    override fun draw(canvas: Canvas) {
        val color = tint?.getColorForState(state, tint!!.defaultColor) ?: 0xFFFFFFFF.toInt()
        val box = getBounds()
        val sx = box.width() / intrinsicWidth.toFloat()
        val sy = box.height() / intrinsicHeight.toFloat()
        val count = canvas.saveLayer(box.left.toFloat(), box.top.toFloat(),
            box.right.toFloat(), box.bottom.toFloat(), null)
        canvas.translate(box.left.toFloat(), box.top.toFloat())
        canvas.scale(sx, sy)
        val rtl = layoutDirection == android.util.LayoutDirection.RTL
        if (rtl) {
            canvas.scale(-1f, 1f, intrinsicWidth / 2f, 0f)
        }
        val n = bars
        val gap = context.sp(if (n >= 5) 1.25f else 1.5f)
        val width = intrinsicWidth.toFloat()
        val barWidth = (width - gap * (n - 1)) / n
        val band = context.sp(COS_ICON_BAND_SP)
        val bottom = (intrinsicHeight + band) / 2f
        val step = if (n > 1) (band - barWidth) / (n - 1) else 0f
        val level = level and 0xff
        val radius = barWidth * 0.42f
        var x = 0f
        for (bar in 1..n) {
            val h = barWidth + step * (bar - 1)
            paint.color = color
            paint.alpha = if (level >= bar) Color.alpha(color) else (Color.alpha(color) * 0.3f).toInt()
            rect.set(x, bottom - h, x + barWidth, bottom)
            canvas.drawRoundRect(rect, radius, radius, paint)
            x += barWidth + gap
        }
        val stateBits = (this.level shr 16) and 0xff
        if (stateBits == STATE_CUT) {
            // No data: punch a hole at the bottom end and draw a small exclamation mark in it.
            val dot = context.sp(1.5f)
            val markHeight = context.sp(4.5f)
            val cx = width - context.sp(1f)
            val total = markHeight + context.sp(1f) + dot
            canvas.drawCircle(cx, bottom - total / 2, context.sp(5f), clear)
            paint.color = color
            rect.set(cx - dot / 2, bottom - total, cx + dot / 2, bottom - total + markHeight)
            canvas.drawRoundRect(rect, dot / 2, dot / 2, paint)
            canvas.drawCircle(cx, bottom - dot / 2, dot / 2, paint)
        }
        canvas.restoreToCount(count)
    }

    override fun setTintList(tint: ColorStateList?) {
        this.tint = tint
        invalidateSelf()
    }

    override fun isStateful(): Boolean = tint?.isStateful == true

    override fun onStateChange(state: IntArray): Boolean {
        invalidateSelf()
        return tint?.isStateful == true
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private object Color {
        fun alpha(color: Int): Int = (color ushr 24) and 0xff
    }

    companion object {
        private const val STATE_CUT = 2
        const val COS_WIDTH_FOUR_SP = 13.8f
        const val COS_WIDTH_FIVE_SP = 15.5f
    }
}
