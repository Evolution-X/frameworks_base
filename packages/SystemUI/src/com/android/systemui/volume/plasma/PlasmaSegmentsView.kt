/*
 * Copyright (C) 2026 The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.volume.plasma

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Row of mutually exclusive options where the active pill slides smoothly between items. */
@SuppressLint("ViewConstructor")
internal class PlasmaSegmentsView(
    context: Context,
    private val names: List<String>,
    private val onChoice: (Int) -> Unit,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val clip = Path()
    private val mark = RectF()
    private val at = PlasmaGlide.fraction(::invalidate)
    private var fill = Color.WHITE
    private var roundness = 1f

    fun setLook(face: Typeface, fill: Int, roundness: Float) {
        paint.typeface = face
        this.fill = fill
        this.roundness = roundness
        invalidate()
    }

    fun select(which: Int) {
        val next = which.coerceIn(0, names.size - 1)
        if (isShown) at.springTo(next.toFloat(), SLIDE_MS) else at.set(next.toFloat())
    }

    override fun onDraw(canvas: Canvas) {
        val density = resources.displayMetrics.density
        val corner = roundness * height / 2f
        val maxSize = 1.2f * 13f * density
        paint.textSize = min(
            maxSize,
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics),
        )
        paint.color = withAlpha(Color.WHITE, 0.16f)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), corner, corner, paint)

        val each = width.toFloat() / names.size
        mark.set(each * at.value, 0f, each * (at.value + 1f), height.toFloat())
        mark.inset(INSET_DP * density, INSET_DP * density)
        val inner = max(0f, corner - INSET_DP * density)
        paint.color = fill
        canvas.drawRoundRect(mark, inner, inner, paint)

        clip.rewind()
        clip.addRoundRect(mark, inner, inner, Path.Direction.CW)
        canvas.save()
        canvas.clipOutPath(clip)
        write(canvas, each, Color.WHITE)
        canvas.restore()
        canvas.save()
        canvas.clipPath(clip)
        write(canvas, each, Color.BLACK)
        canvas.restore()
    }

    private fun write(canvas: Canvas, each: Float, color: Int) {
        paint.color = color
        val y = height / 2f - (paint.ascent() + paint.descent()) / 2f
        for (i in names.indices) {
            canvas.drawText(names[i], each * (i + 0.5f), y, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_UP) return true
        val which = (event.x * names.size / max(1, width)).toInt().coerceIn(0, names.size - 1)
        if (which == at.target.roundToInt()) return true
        performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        select(which)
        onChoice(which)
        return true
    }

    private companion object {
        const val SLIDE_MS = 320f
        const val INSET_DP = 3
    }
}
